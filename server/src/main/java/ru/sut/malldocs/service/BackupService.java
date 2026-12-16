package ru.sut.malldocs.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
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
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Сервис резервного копирования и восстановления основных данных системы.
 */
public class BackupService {
    private final DatabaseManager db;
    private final DirectoryDao directoryDao;
    private final TenantDao tenantDao;
    private final PremiseDao premiseDao;
    private final ContractDao contractDao;
    private final ChargePaymentDao chargePaymentDao;
    private final Path backupDir;

    public BackupService(
            ServerConfig config,
            DatabaseManager db,
            DirectoryDao directoryDao,
            TenantDao tenantDao,
            PremiseDao premiseDao,
            ContractDao contractDao,
            ChargePaymentDao chargePaymentDao
    ) {
        this.db = db;
        this.directoryDao = directoryDao;
        this.tenantDao = tenantDao;
        this.premiseDao = premiseDao;
        this.contractDao = contractDao;
        this.chargePaymentDao = chargePaymentDao;
        this.backupDir = config.getStorageDir().resolve("backups");
        try {
            Files.createDirectories(backupDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось создать папку резервных копий", ex);
        }
    }

    public Map<String, Object> createBackup() throws SQLException, IOException {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("createdAt", Instant.now().toString());
        snapshot.put("directories", directoryDao.findByType(null));
        snapshot.put("tenants", tenantDao.findAll(null, null, null));
        snapshot.put("premises", premiseDao.findAll(null, null));
        snapshot.put("contracts", contractDao.findAll(null, null));
        snapshot.put("charges", chargePaymentDao.findAll(null, null, false));

        String json = JsonView.toJson(snapshot);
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
        int restoredPremises = 0;
        int restoredContracts = 0;
        int restoredCharges = 0;

        try (Connection conn = db.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (root.has("directories") && root.get("directories").isJsonArray()) {
                    JsonArray dirArr = root.getAsJsonArray("directories");
                    String upsertDir = "INSERT INTO directories (id, dir_type, code, name, description, is_active, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "name=VALUES(name), description=VALUES(description), is_active=VALUES(is_active), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertDir)) {
                        for (JsonElement el : dirArr) {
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

                JsonArray tenantsArr = root.getAsJsonArray("tenants");
                String upsertTenant = "INSERT INTO tenants (id, organization_name, inn, kpp, contact_person, phone, email, business_category, status, version) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                        "organization_name=VALUES(organization_name), kpp=VALUES(kpp), contact_person=VALUES(contact_person), phone=VALUES(phone), " +
                        "email=VALUES(email), business_category=VALUES(business_category), status=VALUES(status), version=version+1";
                try (PreparedStatement ps = conn.prepareStatement(upsertTenant)) {
                    for (JsonElement el : tenantsArr) {
                        Tenant t = gson.fromJson(el, Tenant.class);
                        ps.setLong(1, t.getId());
                        ps.setString(2, t.getOrganizationName());
                        ps.setString(3, t.getInn());
                        ps.setString(4, t.getKpp());
                        ps.setString(5, t.getContactPerson());
                        ps.setString(6, t.getPhone());
                        ps.setString(7, t.getEmail());
                        ps.setString(8, t.getBusinessCategory());
                        ps.setString(9, t.getStatus());
                        ps.executeUpdate();
                        restoredTenants++;
                    }
                }

                JsonArray premisesArr = root.getAsJsonArray("premises");
                String upsertPremise = "INSERT INTO premises (id, room_number, floor, area_sqm, purpose, base_rate_per_sqm, monthly_rate, status, version) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                        "floor=VALUES(floor), area_sqm=VALUES(area_sqm), purpose=VALUES(purpose), base_rate_per_sqm=VALUES(base_rate_per_sqm), " +
                        "monthly_rate=VALUES(monthly_rate), status=VALUES(status), version=version+1";
                try (PreparedStatement ps = conn.prepareStatement(upsertPremise)) {
                    for (JsonElement el : premisesArr) {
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
                    JsonArray contractsArr = root.getAsJsonArray("contracts");
                    String upsertContract = "INSERT INTO lease_contracts (id, contract_number, tenant_id, premise_id, start_date, end_date, monthly_rent, payment_terms, status, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "tenant_id=VALUES(tenant_id), premise_id=VALUES(premise_id), start_date=VALUES(start_date), end_date=VALUES(end_date), " +
                            "monthly_rent=VALUES(monthly_rent), payment_terms=VALUES(payment_terms), status=VALUES(status), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertContract)) {
                        for (JsonElement el : contractsArr) {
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

                if (root.has("charges") && root.get("charges").isJsonArray()) {
                    JsonArray chargesArr = root.getAsJsonArray("charges");
                    String upsertCharge = "INSERT INTO charges_payments (id, contract_id, tenant_id, period, charge_amount, paid_amount, debt_amount, due_date, paid_date, status, notes, version) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1) ON DUPLICATE KEY UPDATE " +
                            "charge_amount=VALUES(charge_amount), paid_amount=VALUES(paid_amount), debt_amount=VALUES(debt_amount), " +
                            "due_date=VALUES(due_date), paid_date=VALUES(paid_date), status=VALUES(status), notes=VALUES(notes), version=version+1";
                    try (PreparedStatement ps = conn.prepareStatement(upsertCharge)) {
                        for (JsonElement el : chargesArr) {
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
                            ps.setString(11, cp.getNotes());
                            ps.executeUpdate();
                            restoredCharges++;
                        }
                    }
                }

                conn.commit();
            } catch (Exception ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
                if (ex instanceof ApiException apiEx) {
                    throw apiEx;
                }
                if (ex instanceof SQLException sqlEx) {
                    throw sqlEx;
                }
                throw new ApiException(400, "Ошибка разбора данных резервной копии: " + ex.getMessage());
            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("restoredDirectories", restoredDirectories);
        summary.put("restoredTenants", restoredTenants);
        summary.put("restoredPremises", restoredPremises);
        summary.put("restoredContracts", restoredContracts);
        summary.put("restoredCharges", restoredCharges);
        summary.put("restoredAt", Instant.now().toString());
        return summary;
    }
}