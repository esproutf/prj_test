package ru.sut.malldocs.model;

/**
 * Уведомление пользователя о событиях в системе.
 */
public class NotificationItem {
    private long id;
    private Long userId;
    private String targetRole;
    private Long tenantId;
    private String notifType;
    private String title;
    private String message;
    private boolean read;
    private String createdAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getTargetRole() { return targetRole; }
    public void setTargetRole(String targetRole) { this.targetRole = targetRole; }

    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

    public String getNotifType() { return notifType; }
    public void setNotifType(String notifType) { this.notifType = notifType; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
