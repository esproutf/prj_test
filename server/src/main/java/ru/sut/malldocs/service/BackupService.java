package ru.sut.malldocs.service;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.view.JsonView;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Сервис резервного копирования и восстановления данных системы.
 */
public class BackupService {
    private final DatabaseManager db;
    private final DirectoryDao directoryDao;
    private final TenantDao tenantDao;
    private final UserDao userDao;
    private final PremiseDao premiseDao;
    private final ContractDao contractDao;
    private final DocumentDao documentDao;
    private final ChargePaymentDao chargePaymentDao;
    private final TicketDao ticketDao;
    private final Path backupDir;

    public BackupService(
            ServerConfig config,
            DatabaseManager db,
            DirectoryDao directoryDao,
            TenantDao tenantDao,
            UserDao userDao,
            PremiseDao premiseDao,
            ContractDao contractDao,
            DocumentDao documentDao,
            ChargePaymentDao chargePaymentDao,
            TicketDao ticketDao
    ) {
        this.db = db;
        this.directoryDao = directoryDao;
        this.tenantDao = tenantDao;
        this.userDao = userDao;
        this.premiseDao = premiseDao;
        this.contractDao = contractDao;
        this.documentDao = documentDao;
        this.chargePaymentDao = chargePaymentDao;
        this.ticketDao = ticketDao;
        this.backupDir = config.getStorageDir().resolve("backups");
        try {
            Files.createDirectories(backupDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось создать папку резервных копий", ex);
        }
    }

    public Map<String, Object> createBackup() throws SQLException, IOException {
        List<Ticket> tickets = ticketDao.findAll(null, null, null);
        List<TicketComment> ticketComments = new ArrayList<>();
        for (Ticket tk : tickets) {
            if (tk.getComments() != null) {
                ticketComments.addAll(tk.getComments());
            }
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("createdAt", Instant.now().toString());
        snapshot.put("directories", directoryDao.findByType(null));
        snapshot.put("tenants", tenantDao.findAll(null, null, null));
        snapshot.put("users", userDao.findAll());
        snapshot.put("premises", premiseDao.findAll(null, null));
        snapshot.put("contracts", contractDao.findAll(null, null));
        snapshot.put("documents", documentDao.findAll(null, null, null, null, null, null));
        snapshot.put("documentVersions", documentDao.findAllVersions());
        snapshot.put("charges", chargePaymentDao.findAll(null, null, false));
        snapshot.put("tickets", tickets);
        snapshot.put("ticketComments", ticketComments);
        snapshot.put("paymentTransactions", chargePaymentDao.findAllTransactions());

        String json = JsonView.toPrettyJson(snapshot);
        String fileName = "backup_" + System.currentTimeMillis() + ".json";
        Path file = backupDir.resolve(fileName);
        Files.writeString(file, json, StandardCharsets.UTF_8);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fileName", fileName);
        result.put("backupJson", json);
        result.put("createdAt", snapshot.get("createdAt"));
        return result;
    }

    public Map<String, Object> restoreBackup(String backupJson) throws SQLException {
        if (backupJson == null || backupJson.isBlank()) {
            throw new ApiException(400, "Данные резервной копии пусты");
        }
        Gson gson = JsonView.gson();
        JsonObject root;
        try {
            root = gson.fromJson(backupJson, JsonObject.class);
        } catch (JsonSyntaxException | IllegalStateException ex) {
            throw new ApiException(400, "Некорректный формат JSON резервной копии: " + ex.getMessage());
        }
        if (root == null || !root.has("tenants") || !root.get("tenants").isJsonArray()
                || !root.has("premises") || !root.get("premises").isJsonArray()) {
            throw new ApiException(400, "Некорректная структура резервной копии JSON");
        }

        int restoredDirectories = 0;
        int restoredTenants = 0;
        int restoredUsers = 0;
        int restoredPremises = 0;
        int restoredContracts = 0;
        int restoredDocuments = 0;
        int restoredCharges = 0;
        int restoredTickets = 0;

        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (root.has("directories") && root.get("directories").isJsonArray()) {
                    String sql = "INSERT INTO directories (id, dir_type, code, name, description, is_active, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "dir_type=VALUES(dir_type), code=VALUES(code), name=VALUES(name), " +
                            "description=VALUES(description), is_active=VALUES(is_active), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        for (JsonElement el : root.getAsJsonArray("directories")) {
                            DirectoryItem d = gson.fromJson(el, DirectoryItem.class);
                            ps.setLong(1, d.getId());
                            ps.setString(2, d.getDirType());
                            ps.setString(3, d.getCode());
                            ps.setString(4, d.getName());
                            ps.setString(5, d.getDescription());
                            ps.setBoolean(6, d.isActive());
                            ps.executeUpdate();
                            restoredDirectories++;
                        }
                    }
                }

                String upsertTenant = "INSERT INTO tenants (id, organization_name, inn, kpp, contact_person, phone, email, business_category, status, version) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                        "organization_name=VALUES(organization_name), inn=VALUES(inn), kpp=VALUES(kpp), " +
                        "contact_person=VALUES(contact_person), phone=VALUES(phone), email=VALUES(email), " +
                        "business_category=VALUES(business_category), status=VALUES(status), version=version+1";
                try (PreparedStatement ps = conn.prepareStatement(upsertTenant)) {
                    for (JsonElement el : root.getAsJsonArray("tenants")) {
                        Tenant t = gson.fromJson(el, Tenant.class);
                        ps.setLong(1, t.getId());
                        ps.setString(2, t.getOrganizationName());
                        ps.setString(3, t.getInn());
                        if (t.getKpp() != null) ps.setString(4, t.getKpp()); else ps.setNull(4, Types.VARCHAR);
                        ps.setString(5, t.getContactPerson());
                        ps.setString(6, t.getPhone());
                        ps.setString(7, t.getEmail());
                        ps.setString(8, t.getBusinessCategory());
                        ps.setString(9, t.getStatus());
                        ps.executeUpdate();
                        restoredTenants++;
                    }
                }

                if (root.has("users") && root.get("users").isJsonArray()) {
                    String upsertUser = "INSERT INTO users (id, login, password_hash, full_name, role, tenant_id, blocked, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "login=VALUES(login), password_hash=VALUES(password_hash), full_name=VALUES(full_name), " +
                            "role=VALUES(role), tenant_id=VALUES(tenant_id), blocked=VALUES(blocked), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertUser)) {
                        for (JsonElement el : root.getAsJsonArray("users")) {
                            User u = gson.fromJson(el, User.class);
                            ps.setLong(1, u.getId());
                            ps.setString(2, u.getLogin());
                            ps.setString(3, u.getPasswordHash());
                            ps.setString(4, u.getFullName());
                            ps.setString(5, u.getRole().name());
                            if (u.getTenantId() != null) ps.setLong(6, u.getTenantId()); else ps.setNull(6, Types.BIGINT);
                            ps.setBoolean(7, u.isBlocked());
                            ps.executeUpdate();
                            restoredUsers++;
                        }
                    }
                }

                String upsertPremise = "INSERT INTO premises (id, room_number, floor, area_sqm, purpose, base_rate_per_sqm, monthly_rate, status, version) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                        "room_number=VALUES(room_number), floor=VALUES(floor), area_sqm=VALUES(area_sqm), purpose=VALUES(purpose), " +
                        "base_rate_per_sqm=VALUES(base_rate_per_sqm), monthly_rate=VALUES(monthly_rate), status=VALUES(status), version=version+1";
                try (PreparedStatement ps = conn.prepareStatement(upsertPremise)) {
                    for (JsonElement el : root.getAsJsonArray("premises")) {
                        Premise p = gson.fromJson(el, Premise.class);
                        ps.setLong(1, p.getId());
                        ps.setString(2, p.getRoomNumber());
                        ps.setInt(3, p.getFloor());
                        ps.setDouble(4, p.getAreaSqm());
                        ps.setString(5, p.getPurpose());
                        ps.setDouble(6, p.getBaseRatePerSqm());
                        ps.setDouble(7, p.getMonthlyRate());
                        ps.setString(8, p.getStatus());
                        ps.executeUpdate();
                        restoredPremises++;
                    }
                }

                if (root.has("contracts") && root.get("contracts").isJsonArray()) {
                    String upsertContract = "INSERT INTO lease_contracts (id, contract_number, tenant_id, premise_id, start_date, end_date, monthly_rent, payment_terms, status, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "contract_number=VALUES(contract_number), tenant_id=VALUES(tenant_id), premise_id=VALUES(premise_id), " +
                            "start_date=VALUES(start_date), end_date=VALUES(end_date), monthly_rent=VALUES(monthly_rent), " +
                            "payment_terms=VALUES(payment_terms), status=VALUES(status), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertContract)) {
                        for (JsonElement el : root.getAsJsonArray("contracts")) {
                            LeaseContract c = gson.fromJson(el, LeaseContract.class);
                            ps.setLong(1, c.getId());
                            ps.setString(2, c.getContractNumber());
                            ps.setLong(3, c.getTenantId());
                            ps.setLong(4, c.getPremiseId());
                            ps.setDate(5, Date.valueOf(c.getStartDate()));
                            ps.setDate(6, Date.valueOf(c.getEndDate()));
                            ps.setDouble(7, c.getMonthlyRent());
                            ps.setString(8, c.getPaymentTerms());
                            ps.setString(9, c.getStatus());
                            ps.executeUpdate();
                            restoredContracts++;
                        }
                    }
                }

                if (root.has("documents") && root.get("documents").isJsonArray()) {
                    String upsertDoc = "INSERT INTO documents (id, doc_type, title, tenant_id, contract_id, current_version, file_name, file_size, mime_type, uploaded_by, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "doc_type=VALUES(doc_type), title=VALUES(title), tenant_id=VALUES(tenant_id), contract_id=VALUES(contract_id), " +
                            "current_version=VALUES(current_version), file_name=VALUES(file_name), file_size=VALUES(file_size), " +
                            "mime_type=VALUES(mime_type), uploaded_by=VALUES(uploaded_by), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertDoc)) {
                        for (JsonElement el : root.getAsJsonArray("documents")) {
                            DocumentRecord d = gson.fromJson(el, DocumentRecord.class);
                            ps.setLong(1, d.getId());
                            ps.setString(2, d.getDocType());
                            ps.setString(3, d.getTitle());
                            ps.setLong(4, d.getTenantId());
                            if (d.getContractId() != null) ps.setLong(5, d.getContractId()); else ps.setNull(5, Types.BIGINT);
                            ps.setInt(6, d.getCurrentVersion());
                            ps.setString(7, d.getFileName());
                            ps.setLong(8, d.getFileSize());
                            ps.setString(9, d.getMimeType());
                            ps.setLong(10, d.getUploadedBy());
                            ps.executeUpdate();
                            restoredDocuments++;
                        }
                    }
                }

                if (root.has("documentVersions") && root.get("documentVersions").isJsonArray()) {
                    String upsertVer = "INSERT INTO document_versions (id, document_id, version_number, file_name, file_size, storage_path, sha256_hash, uploaded_by, comment) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE " +
                            "file_name=VALUES(file_name), file_size=VALUES(file_size), storage_path=VALUES(storage_path), " +
                            "sha256_hash=VALUES(sha256_hash), uploaded_by=VALUES(uploaded_by), comment=VALUES(comment)";
                    try (PreparedStatement ps = conn.prepareStatement(upsertVer)) {
                        for (JsonElement el : root.getAsJsonArray("documentVersions")) {
                            DocumentVersion v = gson.fromJson(el, DocumentVersion.class);
                            ps.setLong(1, v.getId());
                            ps.setLong(2, v.getDocumentId());
                            ps.setInt(3, v.getVersionNumber());
                            ps.setString(4, v.getFileName());
                            ps.setLong(5, v.getFileSize());
                            ps.setString(6, v.getStoragePath());
                            ps.setString(7, v.getSha256Hash());
                            ps.setLong(8, v.getUploadedBy());
                            if (v.getComment() != null) ps.setString(9, v.getComment()); else ps.setNull(9, Types.VARCHAR);
                            ps.executeUpdate();
                        }
                    }
                }

                if (root.has("charges") && root.get("charges").isJsonArray()) {
                    String upsertCharge = "INSERT INTO charges_payments (id, contract_id, tenant_id, period, charge_amount, paid_amount, debt_amount, due_date, paid_date, status, notes, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "contract_id=VALUES(contract_id), tenant_id=VALUES(tenant_id), period=VALUES(period), " +
                            "charge_amount=VALUES(charge_amount), paid_amount=VALUES(paid_amount), debt_amount=VALUES(debt_amount), " +
                            "due_date=VALUES(due_date), paid_date=VALUES(paid_date), status=VALUES(status), notes=VALUES(notes), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertCharge)) {
                        for (JsonElement el : root.getAsJsonArray("charges")) {
                            ChargePayment cp = gson.fromJson(el, ChargePayment.class);
                            ps.setLong(1, cp.getId());
                            ps.setLong(2, cp.getContractId());
                            ps.setLong(3, cp.getTenantId());
                            ps.setString(4, cp.getPeriod());
                            ps.setDouble(5, cp.getChargeAmount());
                            ps.setDouble(6, cp.getPaidAmount());
                            ps.setDouble(7, cp.getDebtAmount());
                            ps.setDate(8, Date.valueOf(cp.getDueDate()));
                            if (cp.getPaidDate() != null && !cp.getPaidDate().isBlank()) {
                                ps.setDate(9, Date.valueOf(cp.getPaidDate()));
                            } else {
                                ps.setNull(9, Types.DATE);
                            }
                            ps.setString(10, cp.getStatus());
                            if (cp.getNotes() != null) ps.setString(11, cp.getNotes()); else ps.setNull(11, Types.VARCHAR);
                            ps.executeUpdate();
                            restoredCharges++;
                        }
                    }
                }

                if (root.has("paymentTransactions") && root.get("paymentTransactions").isJsonArray()) {
                    String upsertTx = "INSERT INTO payment_transactions (id, charge_id, amount, paid_date, notes, recorded_by, recorded_by_name) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE " +
                            "amount=VALUES(amount), paid_date=VALUES(paid_date), notes=VALUES(notes), " +
                            "recorded_by=VALUES(recorded_by), recorded_by_name=VALUES(recorded_by_name)";
                    try (PreparedStatement ps = conn.prepareStatement(upsertTx)) {
                        for (JsonElement el : root.getAsJsonArray("paymentTransactions")) {
                            PaymentTransaction tx = gson.fromJson(el, PaymentTransaction.class);
                            ps.setLong(1, tx.getId());
                            ps.setLong(2, tx.getChargeId());
                            ps.setDouble(3, tx.getAmount());
                            ps.setDate(4, Date.valueOf(tx.getPaidDate()));
                            if (tx.getNotes() != null) ps.setString(5, tx.getNotes()); else ps.setNull(5, Types.VARCHAR);
                            if (tx.getRecordedBy() != null) ps.setLong(6, tx.getRecordedBy()); else ps.setNull(6, Types.BIGINT);
                            if (tx.getRecordedByName() != null) ps.setString(7, tx.getRecordedByName()); else ps.setNull(7, Types.VARCHAR);
                            ps.executeUpdate();
                        }
                    }
                }

                if (root.has("tickets") && root.get("tickets").isJsonArray()) {
                    String upsertTicket = "INSERT INTO tickets (id, tenant_id, created_by_user_id, assigned_staff_id, subject, description, priority, status, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "tenant_id=VALUES(tenant_id), assigned_staff_id=VALUES(assigned_staff_id), subject=VALUES(subject), " +
                            "description=VALUES(description), priority=VALUES(priority), status=VALUES(status), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertTicket)) {
                        for (JsonElement el : root.getAsJsonArray("tickets")) {
                            Ticket tk = gson.fromJson(el, Ticket.class);
                            ps.setLong(1, tk.getId());
                            ps.setLong(2, tk.getTenantId());
                            ps.setLong(3, tk.getCreatedByUserId());
                            if (tk.getAssignedStaffId() != null) ps.setLong(4, tk.getAssignedStaffId()); else ps.setNull(4, Types.BIGINT);
                            ps.setString(5, tk.getSubject());
                            ps.setString(6, tk.getDescription());
                            ps.setString(7, tk.getPriority());
                            ps.setString(8, tk.getStatus());
                            ps.executeUpdate();
                            restoredTickets++;
                        }
                    }
                }

                if (root.has("ticketComments") && root.get("ticketComments").isJsonArray()) {
                    String upsertComment = "INSERT INTO ticket_comments (id, ticket_id, author_user_id, author_name, author_role, message) " +
                            "VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE " +
                            "author_name=VALUES(author_name), author_role=VALUES(author_role), message=VALUES(message)";
                    try (PreparedStatement ps = conn.prepareStatement(upsertComment)) {
                        for (JsonElement el : root.getAsJsonArray("ticketComments")) {
                            TicketComment c = gson.fromJson(el, TicketComment.class);
                            ps.setLong(1, c.getId());
                            ps.setLong(2, c.getTicketId());
                            ps.setLong(3, c.getAuthorUserId());
                            ps.setString(4, c.getAuthorName());
                            ps.setString(5, c.getAuthorRole());
                            ps.setString(6, c.getMessage());
                            ps.executeUpdate();
                        }
                    }
                }

                conn.commit();
            } catch (Exception ex) {
                try { conn.rollback(); } catch (SQLException ignored) {}
                if (ex instanceof ApiException apiEx) throw apiEx;
                if (ex instanceof SQLException sqlEx) throw sqlEx;
                throw new ApiException(400, "Ошибка разбора данных резервной копии: " + ex.getMessage());
            } finally {
                try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("restoredDirectories", restoredDirectories);
        summary.put("restoredTenants", restoredTenants);
        summary.put("restoredUsers", restoredUsers);
        summary.put("restoredPremises", restoredPremises);
        summary.put("restoredContracts", restoredContracts);
        summary.put("restoredDocuments", restoredDocuments);
        summary.put("restoredCharges", restoredCharges);
        summary.put("restoredTickets", restoredTickets);
        summary.put("restoredAt", Instant.now().toString());
        return summary;
    }

    public List<Map<String, Object>> listBackups() throws IOException {
        if (!Files.isDirectory(backupDir)) {
            return List.of();
        }
        List<Path> files;
        try (var stream = Files.list(backupDir)) {
            files = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".json"))
                    .sorted((a, b) -> {
                        try {
                            return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                        } catch (IOException ex) {
                            return b.getFileName().toString().compareTo(a.getFileName().toString());
                        }
                    })
                    .toList();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Path p : files) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fileName", p.getFileName().toString());
            item.put("sizeBytes", Files.size(p));
            item.put("modifiedAt", Files.getLastModifiedTime(p).toInstant().toString());
            result.add(item);
        }
        return result;
    }

    public Map<String, Object> readBackupFile(String fileName) throws IOException {
        if (fileName == null || fileName.isBlank()) {
            throw new ApiException(400, "Имя файла резервной копии обязательно");
        }
        String clean = Path.of(fileName.trim()).getFileName().toString();
        if (!clean.equals(fileName.trim()) || !clean.toLowerCase().endsWith(".json") || clean.contains("..")) {
            throw new ApiException(400, "Некорректное имя файла резервной копии");
        }
        Path target = backupDir.resolve(clean).normalize();
        if (!target.startsWith(backupDir) || !Files.isRegularFile(target)) {
            throw new ApiException(404, "Резервная копия на сервере не найдена: " + clean);
        }
        String json = Files.readString(target, StandardCharsets.UTF_8);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fileName", clean);
        result.put("backupJson", json);
        return result;
    }
}
