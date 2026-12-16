package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.AuditLog;
import ru.sut.malldocs.util.ApiException;

import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * DAO-класс для ведения и фильтрации журнала действий пользователей.
 */
public class AuditLogDao {
    private final DatabaseManager db;

    public AuditLogDao(DatabaseManager db) {
        this.db = db;
    }

    public void append(AuditLog log) throws SQLException {
        String sql = "INSERT INTO audit_logs (user_id, user_login, user_role, action, entity_type, entity_id, details, ip_address) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (log.getUserId() != null) {
                ps.setLong(1, log.getUserId());
            } else {
                ps.setNull(1, Types.BIGINT);
            }
            ps.setString(2, log.getUserLogin());
            ps.setString(3, log.getUserRole());
            ps.setString(4, log.getAction());
            ps.setString(5, log.getEntityType());
            if (log.getEntityId() != null) {
                ps.setLong(6, log.getEntityId());
            } else {
                ps.setNull(6, Types.BIGINT);
            }
            ps.setString(7, log.getDetails());
            ps.setString(8, log.getIpAddress());
            ps.executeUpdate();
        }
    }

    public List<AuditLog> findFiltered(String userLogin, String action, String dateFrom, String dateTo, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT id, user_id, user_login, user_role, action, entity_type, entity_id, details, ip_address, created_at " +
                "FROM audit_logs WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (userLogin != null && !userLogin.isBlank()) {
            sql.append(" AND user_login LIKE ?");
            params.add("%" + userLogin.trim() + "%");
        }
        if (action != null && !action.isBlank() && !"ALL".equalsIgnoreCase(action)) {
            sql.append(" AND action LIKE ?");
            params.add("%" + action.trim() + "%");
        }
        if (dateFrom != null && !dateFrom.isBlank()) {
            sql.append(" AND DATE(created_at) >= ?");
            params.add(parseSqlDate(dateFrom, "dateFrom"));
        }
        if (dateTo != null && !dateTo.isBlank()) {
            sql.append(" AND DATE(created_at) <= ?");
            params.add(parseSqlDate(dateTo, "dateTo"));
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        params.add(Math.min(Math.max(limit, 1), 500));

        List<AuditLog> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    AuditLog log = new AuditLog();
                    log.setId(rs.getLong("id"));
                    long uid = rs.getLong("user_id");
                    log.setUserId(rs.wasNull() ? null : uid);
                    log.setUserLogin(rs.getString("user_login"));
                    log.setUserRole(rs.getString("user_role"));
                    log.setAction(rs.getString("action"));
                    log.setEntityType(rs.getString("entity_type"));
                    long eid = rs.getLong("entity_id");
                    log.setEntityId(rs.wasNull() ? null : eid);
                    log.setDetails(rs.getString("details"));
                    log.setIpAddress(rs.getString("ip_address"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    log.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
                    list.add(log);
                }
            }
        }
        return list;
    }

    private Date parseSqlDate(String value, String field) {
        try {
            return Date.valueOf(LocalDate.parse(value.trim()));
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "Неверный формат даты в параметре " + field + " (ожидается ГГГГ-ММ-ДД)");
        }
    }
}