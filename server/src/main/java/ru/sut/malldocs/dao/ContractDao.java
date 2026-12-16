package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.LeaseContract;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с договорами аренды.
 */
public class ContractDao {
    private final DatabaseManager db;

    public ContractDao(DatabaseManager db) {
        this.db = db;
    }

    public List<LeaseContract> findAll(Long tenantId, String status) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT c.id, c.contract_number, c.tenant_id, t.organization_name AS tenant_name, " +
                "c.premise_id, p.room_number AS premise_number, p.floor AS premise_floor, " +
                "c.start_date, c.end_date, c.monthly_rent, c.payment_terms, c.status, c.version, c.created_at " +
                "FROM lease_contracts c " +
                "JOIN tenants t ON t.id = c.tenant_id " +
                "JOIN premises p ON p.id = c.premise_id WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (tenantId != null) {
            sql.append(" AND c.tenant_id = ?");
            params.add(tenantId);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND c.status = ?");
            params.add(status.trim().toUpperCase());
        }
        sql.append(" ORDER BY c.id DESC");

        List<LeaseContract> list = new ArrayList<>();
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

    public Optional<LeaseContract> findById(long id) throws SQLException {
        String sql = "SELECT c.id, c.contract_number, c.tenant_id, t.organization_name AS tenant_name, " +
                     "c.premise_id, p.room_number AS premise_number, p.floor AS premise_floor, " +
                     "c.start_date, c.end_date, c.monthly_rent, c.payment_terms, c.status, c.version, c.created_at " +
                     "FROM lease_contracts c " +
                     "JOIN tenants t ON t.id = c.tenant_id " +
                     "JOIN premises p ON p.id = c.premise_id WHERE c.id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public LeaseContract create(LeaseContract c) throws SQLException {
        String sql = "INSERT INTO lease_contracts (contract_number, tenant_id, premise_id, start_date, end_date, monthly_rent, payment_terms, status, version) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, c.getContractNumber());
            ps.setLong(2, c.getTenantId());
            ps.setLong(3, c.getPremiseId());
            ps.setDate(4, Date.valueOf(c.getStartDate()));
            ps.setDate(5, Date.valueOf(c.getEndDate()));
            ps.setDouble(6, c.getMonthlyRent());
            ps.setString(7, c.getPaymentTerms());
            ps.setString(8, c.getStatus());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    c.setId(keys.getLong(1));
                    c.setVersion(1);
                }
            }
            return findById(c.getId()).orElse(c);
        }
    }

    public LeaseContract update(LeaseContract c) throws SQLException {
        String sql = "UPDATE lease_contracts SET start_date = ?, end_date = ?, monthly_rent = ?, payment_terms = ?, status = ?, version = version + 1 " +
                     "WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(c.getStartDate()));
            ps.setDate(2, Date.valueOf(c.getEndDate()));
            ps.setDouble(3, c.getMonthlyRent());
            ps.setString(4, c.getPaymentTerms());
            ps.setString(5, c.getStatus());
            ps.setLong(6, c.getId());
            ps.setInt(7, c.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("LeaseContract", c.getId());
            }
            return findById(c.getId()).orElse(c);
        }
    }

    private LeaseContract mapRow(ResultSet rs) throws SQLException {
        LeaseContract c = new LeaseContract();
        c.setId(rs.getLong("id"));
        c.setContractNumber(rs.getString("contract_number"));
        c.setTenantId(rs.getLong("tenant_id"));
        c.setTenantName(rs.getString("tenant_name"));
        c.setPremiseId(rs.getLong("premise_id"));
        c.setPremiseNumber(rs.getString("premise_number"));
        c.setPremiseFloor(rs.getInt("premise_floor"));
        c.setStartDate(rs.getDate("start_date").toString());
        c.setEndDate(rs.getDate("end_date").toString());
        c.setMonthlyRent(rs.getDouble("monthly_rent"));
        c.setPaymentTerms(rs.getString("payment_terms"));
        c.setStatus(rs.getString("status"));
        c.setVersion(rs.getInt("version"));
        Timestamp ts = rs.getTimestamp("created_at");
        c.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
        return c;
    }
}
