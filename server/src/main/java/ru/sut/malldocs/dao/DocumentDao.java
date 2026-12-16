package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.DocumentRecord;
import ru.sut.malldocs.model.DocumentVersion;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с метаданными документов и историей их версий.
 */
public class DocumentDao {
    private final DatabaseManager db;

    public DocumentDao(DatabaseManager db) {
        this.db = db;
    }

    public List<DocumentRecord> findAll(
            Long tenantId,
            String docType,
            String contractNumber,
            String dateFrom,
            String dateTo,
            String search
    ) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT d.id, d.doc_type, d.title, d.tenant_id, t.organization_name AS tenant_name, " +
                "d.contract_id, c.contract_number, d.current_version, d.file_name, d.file_size, " +
                "d.mime_type, d.uploaded_by, u.full_name AS author_name, d.uploaded_at, d.version " +
                "FROM documents d " +
                "JOIN tenants t ON t.id = d.tenant_id " +
                "LEFT JOIN lease_contracts c ON c.id = d.contract_id " +
                "JOIN users u ON u.id = d.uploaded_by WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (tenantId != null) {
            sql.append(" AND d.tenant_id = ?");
            params.add(tenantId);
        }
        if (docType != null && !docType.isBlank() && !"ALL".equalsIgnoreCase(docType)) {
            sql.append(" AND d.doc_type = ?");
            params.add(docType.trim());
        }
        if (contractNumber != null && !contractNumber.isBlank()) {
            sql.append(" AND c.contract_number LIKE ?");
            params.add("%" + contractNumber.trim() + "%");
        }
        if (dateFrom != null && !dateFrom.isBlank()) {
            sql.append(" AND DATE(d.uploaded_at) >= ?");
            params.add(parseSqlDate(dateFrom, "dateFrom"));
        }
        if (dateTo != null && !dateTo.isBlank()) {
            sql.append(" AND DATE(d.uploaded_at) <= ?");
            params.add(parseSqlDate(dateTo, "dateTo"));
        }
        if (search != null && !search.isBlank()) {
            sql.append(" AND (d.title LIKE ? OR d.file_name LIKE ?)");
            String like = "%" + search.trim() + "%";
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY d.uploaded_at DESC, d.id DESC");

        List<DocumentRecord> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapDocument(rs));
                }
            }
        }
        return list;
    }

    public Optional<DocumentRecord> findById(long id) throws SQLException {
        String sql = "SELECT d.id, d.doc_type, d.title, d.tenant_id, t.organization_name AS tenant_name, " +
                     "d.contract_id, c.contract_number, d.current_version, d.file_name, d.file_size, " +
                     "d.mime_type, d.uploaded_by, u.full_name AS author_name, d.uploaded_at, d.version " +
                     "FROM documents d " +
                     "JOIN tenants t ON t.id = d.tenant_id " +
                     "LEFT JOIN lease_contracts c ON c.id = d.contract_id " +
                     "JOIN users u ON u.id = d.uploaded_by WHERE d.id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapDocument(rs)) : Optional.empty();
            }
        }
    }

    public DocumentRecord createDocumentWithInitialVersion(DocumentRecord doc, DocumentVersion ver) throws SQLException {
        String insertDoc = "INSERT INTO documents (doc_type, title, tenant_id, contract_id, current_version, file_name, file_size, mime_type, uploaded_by, version) " +
                           "VALUES (?, ?, ?, ?, 1, ?, ?, ?, ?, 1)";
        String insertVer = "INSERT INTO document_versions (document_id, version_number, file_name, file_size, storage_path, sha256_hash, uploaded_by, comment) " +
                           "VALUES (?, 1, ?, ?, ?, ?, ?, ?)";
        long docId;
        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(insertDoc, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, doc.getDocType());
                    ps.setString(2, doc.getTitle());
                    ps.setLong(3, doc.getTenantId());
                    if (doc.getContractId() != null) {
                        ps.setLong(4, doc.getContractId());
                    } else {
                        ps.setNull(4, Types.BIGINT);
                    }
                    ps.setString(5, doc.getFileName());
                    ps.setLong(6, doc.getFileSize());
                    ps.setString(7, doc.getMimeType());
                    ps.setLong(8, doc.getUploadedBy());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Не удалось получить ID документа");
                        }
                        docId = keys.getLong(1);
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(insertVer)) {
                    ps.setLong(1, docId);
                    ps.setString(2, ver.getFileName());
                    ps.setLong(3, ver.getFileSize());
                    ps.setString(4, ver.getStoragePath());
                    ps.setString(5, ver.getSha256Hash());
                    ps.setLong(6, ver.getUploadedBy());
                    ps.setString(7, ver.getComment());
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            } finally {
                restoreAutoCommitQuietly(conn);
            }
        }
        return findById(docId).orElseThrow();
    }

    public DocumentRecord addNewVersion(DocumentRecord doc, DocumentVersion ver) throws SQLException {
        String updateDoc = "UPDATE documents SET current_version = ?, file_name = ?, file_size = ?, mime_type = ?, " +
                           "uploaded_by = ?, uploaded_at = CURRENT_TIMESTAMP, version = version + 1 " +
                           "WHERE id = ? AND version = ?";
        String insertVer = "INSERT INTO document_versions (document_id, version_number, file_name, file_size, storage_path, sha256_hash, uploaded_by, comment) " +
                           "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(updateDoc)) {
                    ps.setInt(1, ver.getVersionNumber());
                    ps.setString(2, ver.getFileName());
                    ps.setLong(3, ver.getFileSize());
                    ps.setString(4, doc.getMimeType());
                    ps.setLong(5, ver.getUploadedBy());
                    ps.setLong(6, doc.getId());
                    ps.setInt(7, doc.getVersion());
                    if (ps.executeUpdate() == 0) {
                        throw new OptimisticLockException("DocumentRecord", doc.getId());
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(insertVer)) {
                    ps.setLong(1, doc.getId());
                    ps.setInt(2, ver.getVersionNumber());
                    ps.setString(3, ver.getFileName());
                    ps.setLong(4, ver.getFileSize());
                    ps.setString(5, ver.getStoragePath());
                    ps.setString(6, ver.getSha256Hash());
                    ps.setLong(7, ver.getUploadedBy());
                    ps.setString(8, ver.getComment());
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollbackQuietly(conn);
                throw ex;
            } finally {
                restoreAutoCommitQuietly(conn);
            }
        }
        return findById(doc.getId()).orElseThrow();
    }

    public List<DocumentVersion> findAllVersions() throws SQLException {
        String sql = "SELECT v.id, v.document_id, v.version_number, v.file_name, v.file_size, v.storage_path, " +
                     "v.sha256_hash, v.uploaded_by, u.full_name AS author_name, v.comment, v.uploaded_at " +
                     "FROM document_versions v JOIN users u ON u.id = v.uploaded_by ORDER BY v.id ASC";
        List<DocumentVersion> versions = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                versions.add(mapVersion(rs));
            }
        }
        return versions;
    }

    public List<DocumentVersion> findVersions(long documentId) throws SQLException {
        String sql = "SELECT v.id, v.document_id, v.version_number, v.file_name, v.file_size, v.storage_path, " +
                     "v.sha256_hash, v.uploaded_by, u.full_name AS author_name, v.comment, v.uploaded_at " +
                     "FROM document_versions v JOIN users u ON u.id = v.uploaded_by " +
                     "WHERE v.document_id = ? ORDER BY v.version_number DESC";
        List<DocumentVersion> versions = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    versions.add(mapVersion(rs));
                }
            }
        }
        return versions;
    }

    public Optional<DocumentVersion> findVersion(long documentId, int versionNumber) throws SQLException {
        String sql = "SELECT v.id, v.document_id, v.version_number, v.file_name, v.file_size, v.storage_path, " +
                     "v.sha256_hash, v.uploaded_by, u.full_name AS author_name, v.comment, v.uploaded_at " +
                     "FROM document_versions v JOIN users u ON u.id = v.uploaded_by " +
                     "WHERE v.document_id = ? AND v.version_number = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, documentId);
            ps.setInt(2, versionNumber);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapVersion(rs)) : Optional.empty();
            }
        }
    }

    private Date parseSqlDate(String value, String field) {
        try {
            return Date.valueOf(LocalDate.parse(value.trim()));
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "Неверный формат даты в параметре " + field + " (ожидается ГГГГ-ММ-ДД)");
        }
    }

    private void rollbackQuietly(Connection conn) {
        try { conn.rollback(); } catch (SQLException ignored) {}
    }

    private void restoreAutoCommitQuietly(Connection conn) {
        try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
    }

    public DocumentRecord updateMetadata(DocumentRecord doc) throws SQLException {
        String sql = "UPDATE documents SET doc_type = ?, title = ?, contract_id = ?, version = version + 1 " +
                     "WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, doc.getDocType());
            ps.setString(2, doc.getTitle());
            if (doc.getContractId() != null) {
                ps.setLong(3, doc.getContractId());
            } else {
                ps.setNull(3, Types.BIGINT);
            }
            ps.setLong(4, doc.getId());
            ps.setInt(5, doc.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("DocumentRecord", doc.getId());
            }
        }
        return findById(doc.getId()).orElseThrow();
    }

    private DocumentRecord mapDocument(ResultSet rs) throws SQLException {
        DocumentRecord d = new DocumentRecord();
        d.setId(rs.getLong("id"));
        d.setDocType(rs.getString("doc_type"));
        d.setTitle(rs.getString("title"));
        d.setTenantId(rs.getLong("tenant_id"));
        d.setTenantName(rs.getString("tenant_name"));
        long cId = rs.getLong("contract_id");
        d.setContractId(rs.wasNull() ? null : cId);
        d.setContractNumber(rs.getString("contract_number"));
        d.setCurrentVersion(rs.getInt("current_version"));
        d.setFileName(rs.getString("file_name"));
        d.setFileSize(rs.getLong("file_size"));
        d.setMimeType(rs.getString("mime_type"));
        d.setUploadedBy(rs.getLong("uploaded_by"));
        d.setAuthorName(rs.getString("author_name"));
        Timestamp ts = rs.getTimestamp("uploaded_at");
        d.setUploadedAt(ts != null ? ts.toInstant().toString() : null);
        d.setVersion(rs.getInt("version"));
        return d;
    }

    private DocumentVersion mapVersion(ResultSet rs) throws SQLException {
        DocumentVersion v = new DocumentVersion();
        v.setId(rs.getLong("id"));
        v.setDocumentId(rs.getLong("document_id"));
        v.setVersionNumber(rs.getInt("version_number"));
        v.setFileName(rs.getString("file_name"));
        v.setFileSize(rs.getLong("file_size"));
        v.setStoragePath(rs.getString("storage_path"));
        v.setSha256Hash(rs.getString("sha256_hash"));
        v.setUploadedBy(rs.getLong("uploaded_by"));
        v.setAuthorName(rs.getString("author_name"));
        v.setComment(rs.getString("comment"));
        Timestamp ts = rs.getTimestamp("uploaded_at");
        v.setUploadedAt(ts != null ? ts.toInstant().toString() : null);
        return v;
    }
}
