package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.NotificationItem;
import ru.sut.malldocs.model.Role;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/**
 * DAO-класс для работы с уведомлениями пользователей.
 */
public class NotificationDao {
    private final DatabaseManager db;

    public NotificationDao(DatabaseManager db) {
        this.db = db;
    }

    public NotificationItem create(NotificationItem item) throws SQLException {
        String sql = "INSERT INTO notifications (user_id, target_role, tenant_id, notif_type, title, message, is_read) " +
                     "VALUES (?, ?, ?, ?, ?, ?, FALSE)";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (item.getUserId() != null) {
                ps.setLong(1, item.getUserId());
            } else {
                ps.setNull(1, Types.BIGINT);
            }
            ps.setString(2, item.getTargetRole());
            if (item.getTenantId() != null) {
                ps.setLong(3, item.getTenantId());
            } else {
                ps.setNull(3, Types.BIGINT);
            }
            ps.setString(4, item.getNotifType());
            ps.setString(5, item.getTitle());
            ps.setString(6, item.getMessage());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    item.setId(keys.getLong(1));
                }
            }
            return item;
        }
    }

    public boolean existsByTypeAndTitle(String notifType, String title, String targetRole) throws SQLException {
        String sql = "SELECT COUNT(*) FROM notifications WHERE notif_type = ? AND title = ? AND target_role = ?";
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, notifType);
            ps.setString(2, title);
            ps.setString(3, targetRole);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        }
    }

    public List<NotificationItem> findForUser(long userId, Role role, Long tenantId) throws SQLException {
        String sql;
        if (role == Role.TENANT) {
            sql = (tenantId != null)
                    ? "SELECT id, user_id, target_role, tenant_id, notif_type, title, message, is_read, created_at " +
                      "FROM notifications " +
                      "WHERE (user_id = ?) OR (user_id IS NULL AND target_role = 'TENANT' AND (tenant_id IS NULL OR tenant_id = ?)) " +
                      "ORDER BY id DESC LIMIT 50"
                    : "SELECT id, user_id, target_role, tenant_id, notif_type, title, message, is_read, created_at " +
                      "FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 50";
        } else if (role == Role.ADMIN) {
            sql = "SELECT id, user_id, target_role, tenant_id, notif_type, title, message, is_read, created_at " +
                  "FROM notifications " +
                  "WHERE (user_id = ?) OR (user_id IS NULL AND target_role IN ('ADMIN', 'STAFF')) " +
                  "ORDER BY id DESC LIMIT 50";
        } else {
            sql = "SELECT id, user_id, target_role, tenant_id, notif_type, title, message, is_read, created_at " +
                  "FROM notifications " +
                  "WHERE (user_id = ?) OR (user_id IS NULL AND target_role = ?) " +
                  "ORDER BY id DESC LIMIT 50";
        }

        List<NotificationItem> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            if (role == Role.TENANT) {
                if (tenantId != null) {
                    ps.setLong(2, tenantId);
                }
            } else if (role != Role.ADMIN) {
                ps.setString(2, role.name());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NotificationItem n = new NotificationItem();
                    n.setId(rs.getLong("id"));
                    long uid = rs.getLong("user_id");
                    n.setUserId(rs.wasNull() ? null : uid);
                    n.setTargetRole(rs.getString("target_role"));
                    long tid = rs.getLong("tenant_id");
                    n.setTenantId(rs.wasNull() ? null : tid);
                    n.setNotifType(rs.getString("notif_type"));
                    n.setTitle(rs.getString("title"));
                    n.setMessage(rs.getString("message"));
                    n.setRead(rs.getBoolean("is_read"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    n.setCreatedAt(ts != null ? ts.toInstant().toString() : null);
                    list.add(n);
                }
            }
        }
        return list;
    }

    public boolean markRead(long notificationId, long userId, Role role, Long tenantId) throws SQLException {
        String sql;
        if (role == Role.TENANT) {
            sql = (tenantId != null)
                    ? "UPDATE notifications SET is_read = TRUE WHERE id = ? " +
                      "AND ((user_id = ?) OR (user_id IS NULL AND target_role = 'TENANT' AND (tenant_id IS NULL OR tenant_id = ?)))"
                    : "UPDATE notifications SET is_read = TRUE WHERE id = ? AND user_id = ?";
        } else if (role == Role.ADMIN) {
            sql = "UPDATE notifications SET is_read = TRUE WHERE id = ? " +
                  "AND ((user_id = ?) OR (user_id IS NULL AND target_role IN ('ADMIN', 'STAFF')))";
        } else {
            sql = "UPDATE notifications SET is_read = TRUE WHERE id = ? " +
                  "AND ((user_id = ?) OR (user_id IS NULL AND target_role = ?))";
        }

        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, notificationId);
            ps.setLong(2, userId);
            if (role == Role.TENANT) {
                if (tenantId != null) {
                    ps.setLong(3, tenantId);
                }
            } else if (role != Role.ADMIN) {
                ps.setString(3, role.name());
            }
            return ps.executeUpdate() > 0;
        }
    }

    public int markAllRead(long userId, Role role, Long tenantId) throws SQLException {
        String sql;
        if (role == Role.TENANT) {
            sql = (tenantId != null)
                    ? "UPDATE notifications SET is_read = TRUE WHERE is_read = FALSE " +
                      "AND ((user_id = ?) OR (user_id IS NULL AND target_role = 'TENANT' AND (tenant_id IS NULL OR tenant_id = ?)))"
                    : "UPDATE notifications SET is_read = TRUE WHERE is_read = FALSE AND user_id = ?";
        } else if (role == Role.ADMIN) {
            sql = "UPDATE notifications SET is_read = TRUE WHERE is_read = FALSE " +
                  "AND ((user_id = ?) OR (user_id IS NULL AND target_role IN ('ADMIN', 'STAFF')))";
        } else {
            sql = "UPDATE notifications SET is_read = TRUE WHERE is_read = FALSE " +
                  "AND ((user_id = ?) OR (user_id IS NULL AND target_role = ?))";
        }

        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            if (role == Role.TENANT) {
                if (tenantId != null) {
                    ps.setLong(2, tenantId);
                }
            } else if (role != Role.ADMIN) {
                ps.setString(2, role.name());
            }
            return ps.executeUpdate();
        }
    }
}
