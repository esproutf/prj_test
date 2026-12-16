package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с начислениями и платежами арендаторов.
 */
public class ChargePaymentDao {
    private final DatabaseManager db;

    public ChargePaymentDao(DatabaseManager db) {
        this.db = db;
    }

    public List<ChargePayment> findAll(Long tenantId, String status, boolean onlyDebtors) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT cp.id, cp.contract_id, c.contract_number, cp.tenant_id, t.organization_name AS tenant_name, " +
                "cp.period, cp.charge_amount, cp.paid_amount, cp.debt_amount, cp.due_date, cp.paid_date, " +
                "cp.status, cp.notes, cp.version, cp.created_at " +
                "FROM charges_payments cp " +
                "JOIN lease_contracts c ON c.id = cp.contract_id " +
                "JOIN tenants t ON t.id = cp.tenant_id WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (tenantId != null) {
            sql.append(" AND cp.tenant_id = ?");
            params.add(tenantId);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND cp.status = ?");
            params.add(status.trim().toUpperCase());
        }
        if (onlyDebtors) {
            sql.append(" AND cp.debt_amount > 0");
        }
        sql.append(" ORDER BY cp.period DESC, cp.id DESC");

        List<ChargePayment> list = new ArrayList<>();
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
        }
        return list;
    }

    public Optional<ChargePayment> findById(long id) throws SQLException {
        String sql = "SELECT cp.id, cp.contract_id, c.contract_number, cp.tenant_id, t.organization_name AS tenant_name, " +
                     "cp.period, cp.charge_amount, cp.paid_amount, cp.debt_amount, cp.due_date, cp.paid_date, " +
                     "cp.status, cp.notes, cp.version, cp.created_at " +
                     "FROM charges_payments cp " +
                     "JOIN lease_contracts c ON c.id = cp.contract_id " +
                     "JOIN tenants t ON t.id = cp.tenant_id WHERE cp.id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public boolean existsByContractAndPeriod(long contractId, String period) throws SQLException {
        String sql = "SELECT COUNT(*) FROM charges_payments WHERE contract_id = ? AND period = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, contractId);
            ps.setString(2, period);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        }
    }

    public int markOverdueCharges() throws SQLException {
        String sql = "UPDATE charges_payments SET status = 'OVERDUE', version = version + 1 " +
                     "WHERE status IN ('UNPAID', 'PARTIAL') AND debt_amount > 0 AND due_date < CURDATE()";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }

    public ChargePayment create(ChargePayment cp) throws SQLException {
        String sql = "INSERT INTO charges_payments (contract_id, tenant_id, period, charge_amount, paid_amount, debt_amount, due_date, paid_date, status, notes, version) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, cp.getContractId());
            ps.setLong(2, cp.getTenantId());
            ps.setString(3, cp.getPeriod());
            ps.setDouble(4, cp.getChargeAmount());
            ps.setDouble(5, cp.getPaidAmount());
            ps.setDouble(6, cp.getDebtAmount());
            ps.setDate(7, Date.valueOf(cp.getDueDate()));
            if (cp.getPaidDate() != null && !cp.getPaidDate().isBlank()) {
                ps.setDate(8, Date.valueOf(cp.getPaidDate()));
            } else {
                ps.setNull(8, Types.DATE);
            }
            ps.setString(9, cp.getStatus());
            ps.setString(10, cp.getNotes());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    cp.setId(keys.getLong(1));
                }
            }
            return findById(cp.getId()).orElse(cp);
        }
    }

    public ChargePayment updatePayment(ChargePayment cp) throws SQLException {
        String sql = "UPDATE charges_payments SET paid_amount = ?, debt_amount = ?, paid_date = ?, status = ?, notes = ?, version = version + 1 " +
                     "WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDouble(1, cp.getPaidAmount());
            ps.setDouble(2, cp.getDebtAmount());
            if (cp.getPaidDate() != null && !cp.getPaidDate().isBlank()) {
                ps.setDate(3, Date.valueOf(cp.getPaidDate()));
            } else {
                ps.setNull(3, Types.DATE);
            }
            ps.setString(4, cp.getStatus());
            ps.setString(5, cp.getNotes());
            ps.setLong(6, cp.getId());
            ps.setInt(7, cp.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("ChargePayment", cp.getId());
            }
            return findById(cp.getId()).orElse(cp);
        }
    }

    private ChargePayment mapRow(ResultSet rs) throws SQLException {
        ChargePayment cp = new ChargePayment();
        cp.setId(rs.getLong("id"));
        cp.setContractId(rs.getLong("contract_id"));
        cp.setContractNumber(rs.getString("contract_number"));
        cp.setTenantId(rs.getLong("tenant_id"));
        cp.setTenantName(rs.getString("tenant_name"));
        cp.setPeriod(rs.getString("period"));
        cp.setChargeAmount(rs.getDouble("charge_amount"));
        cp.setPaidAmount(rs.getDouble("paid_amount"));
        cp.setDebtAmount(rs.getDouble("debt_amount"));
        cp.setDueDate(rs.getDate("due_date").toString());
        Date paidDate = rs.getDate("paid_date");
        cp.setPaidDate(paidDate != null ? paidDate.toString() : null);
        cp.setStatus(rs.getString("status"));
        cp.setNotes(rs.getString("notes"));
        cp.setVersion(rs.getInt("version"));
        Timestamp ts = rs.getTimestamp("created_at");
        cp.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
        return cp;
    }
}
