package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.Ticket;
import ru.sut.malldocs.model.TicketComment;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с обращениями арендаторов и комментариями.
 */
public class TicketDao {
    private final DatabaseManager db;

    public TicketDao(DatabaseManager db) {
        this.db = db;
    }

    public long countAll() throws SQLException {
        String sql = "SELECT COUNT(*) FROM tickets";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public List<Ticket> findAll(Long tenantId, String status, String priority) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT tk.id, tk.tenant_id, t.organization_name AS tenant_name, tk.created_by_user_id, " +
                "tk.assigned_staff_id, s.full_name AS assigned_staff_name, tk.subject, tk.description, " +
                "tk.priority, tk.status, tk.version, tk.created_at, tk.updated_at " +
                "FROM tickets tk " +
                "JOIN tenants t ON t.id = tk.tenant_id " +
                "LEFT JOIN users s ON s.id = tk.assigned_staff_id WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (tenantId != null) {
            sql.append(" AND tk.tenant_id = ?");
            params.add(tenantId);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND tk.status = ?");
            params.add(status.trim().toUpperCase());
        }
        if (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority)) {
            sql.append(" AND tk.priority = ?");
            params.add(priority.trim().toUpperCase());
        }
        sql.append(" ORDER BY tk.updated_at DESC, tk.id DESC");

        List<Ticket> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            for (Ticket tk : list) {
                tk.setComments(findComments(conn, tk.getId()));
            }
        }
        return list;
    }

    public Optional<Ticket> findById(long id) throws SQLException {
        String sql = "SELECT tk.id, tk.tenant_id, t.organization_name AS tenant_name, tk.created_by_user_id, " +
                     "tk.assigned_staff_id, s.full_name AS assigned_staff_name, tk.subject, tk.description, " +
                     "tk.priority, tk.status, tk.version, tk.created_at, tk.updated_at " +
                     "FROM tickets tk " +
                     "JOIN tenants t ON t.id = tk.tenant_id " +
                     "LEFT JOIN users s ON s.id = tk.assigned_staff_id WHERE tk.id = ?";
        Optional<Ticket> ticketOpt = Optional.empty();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ticketOpt = Optional.of(mapRow(rs));
                }
            }
            if (ticketOpt.isPresent()) {
                ticketOpt.get().setComments(findComments(conn, id));
            }
        }
        return ticketOpt;
    }

    public Ticket create(Ticket tk) throws SQLException {
        String sql = "INSERT INTO tickets (tenant_id, created_by_user_id, assigned_staff_id, subject, description, priority, status, version) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, tk.getTenantId());
            ps.setLong(2, tk.getCreatedByUserId());
            if (tk.getAssignedStaffId() != null) {
                ps.setLong(3, tk.getAssignedStaffId());
            } else {
                ps.setNull(3, Types.BIGINT);
            }
            ps.setString(4, tk.getSubject());
            ps.setString(5, tk.getDescription());
            ps.setString(6, tk.getPriority());
            ps.setString(7, tk.getStatus());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    tk.setId(keys.getLong(1));
                    tk.setVersion(1);
                }
            }
            return findById(tk.getId()).orElse(tk);
        }
    }

    public Ticket updateStatus(Ticket tk) throws SQLException {
        String sql = "UPDATE tickets SET status = ?, assigned_staff_id = ?, priority = ?, version = version + 1 WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tk.getStatus());
            if (tk.getAssignedStaffId() != null) {
                ps.setLong(2, tk.getAssignedStaffId());
            } else {
                ps.setNull(2, Types.BIGINT);
            }
            ps.setString(3, tk.getPriority());
            ps.setLong(4, tk.getId());
            ps.setInt(5, tk.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("Ticket", tk.getId());
            }
            return findById(tk.getId()).orElse(tk);
        }
    }

    public TicketComment addComment(TicketComment comment) throws SQLException {
        String insertSql = "INSERT INTO ticket_comments (ticket_id, author_user_id, author_name, author_role, message) VALUES (?, ?, ?, ?, ?)";
        String touchTicketSql = "UPDATE tickets SET updated_at = CURRENT_TIMESTAMP WHERE id = ?";
        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, comment.getTicketId());
                    ps.setLong(2, comment.getAuthorUserId());
                    ps.setString(3, comment.getAuthorName());
                    ps.setString(4, comment.getAuthorRole());
                    ps.setString(5, comment.getMessage());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            comment.setId(keys.getLong(1));
                        }
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(touchTicketSql)) {
                    ps.setLong(1, comment.getTicketId());
                    ps.executeUpdate();
                }
                conn.commit();
                return comment;
            } catch (SQLException | RuntimeException ex) {
                try { conn.rollback(); } catch (SQLException ignored) {}
                throw ex;
            } finally {
                try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
            }
        }
    }

    private List<TicketComment> findComments(Connection conn, long ticketId) throws SQLException {
        String sql = "SELECT id, ticket_id, author_user_id, author_name, author_role, message, created_at " +
                     "FROM ticket_comments WHERE ticket_id = ? ORDER BY id ASC";
        List<TicketComment> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, ticketId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    TicketComment c = new TicketComment();
                    c.setId(rs.getLong("id"));
                    c.setTicketId(rs.getLong("ticket_id"));
                    c.setAuthorUserId(rs.getLong("author_user_id"));
                    c.setAuthorName(rs.getString("author_name"));
                    c.setAuthorRole(rs.getString("author_role"));
                    c.setMessage(rs.getString("message"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    c.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
                    list.add(c);
                }
            }
        }
        return list;
    }

    public boolean deleteById(long id) throws SQLException {
        String sql = "DELETE FROM tickets WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        }
    }

    public Optional<TicketComment> findCommentById(long commentId) throws SQLException {
        String sql = "SELECT id, ticket_id, author_user_id, author_name, author_role, message, created_at " +
                     "FROM ticket_comments WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, commentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    TicketComment c = new TicketComment();
                    c.setId(rs.getLong("id"));
                    c.setTicketId(rs.getLong("ticket_id"));
                    c.setAuthorUserId(rs.getLong("author_user_id"));
                    c.setAuthorName(rs.getString("author_name"));
                    c.setAuthorRole(rs.getString("author_role"));
                    c.setMessage(rs.getString("message"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    c.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
                    return Optional.of(c);
                }
                return Optional.empty();
            }
        }
    }

    public boolean deleteCommentById(long commentId, long ticketId) throws SQLException {
        String deleteSql = "DELETE FROM ticket_comments WHERE id = ?";
        String touchSql = "UPDATE tickets SET updated_at = CURRENT_TIMESTAMP WHERE id = ?";
        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int affected;
                try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                    ps.setLong(1, commentId);
                    affected = ps.executeUpdate();
                }
                if (affected > 0) {
                    try (PreparedStatement ps = conn.prepareStatement(touchSql)) {
                        ps.setLong(1, ticketId);
                        ps.executeUpdate();
                    }
                }
                conn.commit();
                return affected > 0;
            } catch (SQLException | RuntimeException ex) {
                try { conn.rollback(); } catch (SQLException ignored) {}
                throw ex;
            } finally {
                try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
            }
        }
    }

    private Ticket mapRow(ResultSet rs) throws SQLException {
        Ticket tk = new Ticket();
        tk.setId(rs.getLong("id"));
        tk.setTenantId(rs.getLong("tenant_id"));
        tk.setTenantName(rs.getString("tenant_name"));
        tk.setCreatedByUserId(rs.getLong("created_by_user_id"));
        long staffId = rs.getLong("assigned_staff_id");
        tk.setAssignedStaffId(rs.wasNull() ? null : staffId);
        tk.setAssignedStaffName(rs.getString("assigned_staff_name"));
        tk.setSubject(rs.getString("subject"));
        tk.setDescription(rs.getString("description"));
        tk.setPriority(rs.getString("priority"));
        tk.setStatus(rs.getString("status"));
        tk.setVersion(rs.getInt("version"));
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        tk.setCreatedAt(created != null ? created.toInstant().toString() : null);
        tk.setUpdatedAt(updated != null ? updated.toInstant().toString() : null);
        return tk;
    }
}