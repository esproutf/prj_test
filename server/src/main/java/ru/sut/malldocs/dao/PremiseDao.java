package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.Premise;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DAO-класс для работы с реестром помещений ТРЦ.
 */
public class PremiseDao {
    private final DatabaseManager db;

    public PremiseDao(DatabaseManager db) {
        this.db = db;
    }

    public List<Premise> findAll(Integer floor, String status) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT id, room_number, floor, area_sqm, purpose, base_rate_per_sqm, monthly_rate, status, version " +
                "FROM premises WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (floor != null && floor > 0) {
            sql.append(" AND floor = ?");
            params.add(floor);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND status = ?");
            params.add(status.trim().toUpperCase());
        }
        sql.append(" ORDER BY floor ASC, room_number ASC");

        List<Premise> list = new ArrayList<>();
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

    public Optional<Premise> findById(long id) throws SQLException {
        String sql = "SELECT id, room_number, floor, area_sqm, purpose, base_rate_per_sqm, monthly_rate, status, version " +
                     "FROM premises WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Premise create(Premise p) throws SQLException {
        String sql = "INSERT INTO premises (room_number, floor, area_sqm, purpose, base_rate_per_sqm, monthly_rate, status, version) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, p.getRoomNumber());
            ps.setInt(2, p.getFloor());
            ps.setDouble(3, p.getAreaSqm());
            ps.setString(4, p.getPurpose());
            ps.setDouble(5, p.getBaseRatePerSqm());
            ps.setDouble(6, p.getMonthlyRate());
            ps.setString(7, p.getStatus() != null ? p.getStatus() : "FREE");
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    p.setId(keys.getLong(1));
                    p.setVersion(1);
                }
            }
            return p;
        }
    }

    public Premise update(Premise p) throws SQLException {
        String sql = "UPDATE premises SET room_number = ?, floor = ?, area_sqm = ?, purpose = ?, base_rate_per_sqm = ?, " +
                     "monthly_rate = ?, status = ?, version = version + 1 WHERE id = ? AND version = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, p.getRoomNumber());
            ps.setInt(2, p.getFloor());
            ps.setDouble(3, p.getAreaSqm());
            ps.setString(4, p.getPurpose());
            ps.setDouble(5, p.getBaseRatePerSqm());
            ps.setDouble(6, p.getMonthlyRate());
            ps.setString(7, p.getStatus());
            ps.setLong(8, p.getId());
            ps.setInt(9, p.getVersion());
            if (ps.executeUpdate() == 0) {
                throw new OptimisticLockException("Premise", p.getId());
            }
            p.setVersion(p.getVersion() + 1);
            return p;
        }
    }

    public void updateStatus(long id, String status) throws SQLException {
        String sql = "UPDATE premises SET status = ?, version = version + 1 WHERE id = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }

    private Premise mapRow(ResultSet rs) throws SQLException {
        Premise p = new Premise();
        p.setId(rs.getLong("id"));
        p.setRoomNumber(rs.getString("room_number"));
        p.setFloor(rs.getInt("floor"));
        p.setAreaSqm(rs.getDouble("area_sqm"));
        p.setPurpose(rs.getString("purpose"));
        p.setBaseRatePerSqm(rs.getDouble("base_rate_per_sqm"));
        p.setMonthlyRate(rs.getDouble("monthly_rate"));
        p.setStatus(rs.getString("status"));
        p.setVersion(rs.getInt("version"));
        return p;
    }
}
