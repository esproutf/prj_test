package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.Tenant;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с арендаторами ТРЦ.
 */
public class TenantDao {
    private final DatabaseManager db;

    public TenantDao(DatabaseManager db) {
        this.db = db;
    }

    public List<Tenant> findAll(String search, String category, String status) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT id, organization_name, inn, kpp, contact_person, phone, email, business_category, status, version, created_at " +
                "FROM tenants WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            sql.append(" AND (organization_name LIKE ? OR inn LIKE ? OR contact_person LIKE ? OR email LIKE ?)");
            String like = "%" + search.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category)) {
            sql.append(" AND business_category = ?");
            params.add(category.trim());
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND status = ?");
            params.add(status.trim().toUpperCase());
        }
        sql.append(" ORDER BY id DESC");

        List<Tenant> list = new ArrayList<>();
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

    public Optional<Tenant> findById(long id) throws SQLException {
        String sql = "SELECT id, organization_name, inn, kpp, contact_person, phone, email, business_category, status, version, created_at " +
                     "FROM tenants WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Tenant create(Tenant t) throws SQLException {
        String sql = "INSERT INTO tenants (organization_name, inn, kpp, contact_person, phone, email, business_category, status, version) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, t.getOrganizationName());
            ps.setString(2, t.getInn());
            ps.setString(3, t.getKpp());
            ps.setString(4, t.getContactPerson());
            ps.setString(5, t.getPhone());
            ps.setString(6, t.getEmail());
            ps.setString(7, t.getBusinessCategory());
            ps.setString(8, t.getStatus() != null ? t.getStatus() : "ACTIVE");
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    t.setId(keys.getLong(1));
                    t.setVersion(1);
                }
            }
            return t;
        }
    }

    public Tenant update(Tenant t) throws SQLException {
        String sql = "UPDATE tenants SET organization_name = ?, inn = ?, kpp = ?, contact_person = ?, phone = ?, email = ?, " +
                     "business_category = ?, status = ?, version = version + 1 WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, t.getOrganizationName());
            ps.setString(2, t.getInn());
            ps.setString(3, t.getKpp());
            ps.setString(4, t.getContactPerson());
            ps.setString(5, t.getPhone());
            ps.setString(6, t.getEmail());
            ps.setString(7, t.getBusinessCategory());
            ps.setString(8, t.getStatus());
            ps.setLong(9, t.getId());
            ps.setInt(10, t.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("Tenant", t.getId());
            }
            t.setVersion(t.getVersion() + 1);
            return t;
        }
    }

    public boolean deleteById(long id) throws SQLException {
        String sql = "DELETE FROM tenants WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        }
    }

    private Tenant mapRow(ResultSet rs) throws SQLException {
        Tenant t = new Tenant();
        t.setId(rs.getLong("id"));
        t.setOrganizationName(rs.getString("organization_name"));
        t.setInn(rs.getString("inn"));
        t.setKpp(rs.getString("kpp"));
        t.setContactPerson(rs.getString("contact_person"));
        t.setPhone(rs.getString("phone"));
        t.setEmail(rs.getString("email"));
        t.setBusinessCategory(rs.getString("business_category"));
        t.setStatus(rs.getString("status"));
        t.setVersion(rs.getInt("version"));
        Timestamp ts = rs.getTimestamp("created_at");
        t.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
        return t;
    }
}
