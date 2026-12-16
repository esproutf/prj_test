package ru.sut.malldocs.model;

import java.time.Instant;

/**
 * Активная сессия авторизованного клиента.
 */
public class SessionInfo {
    private final String token;
    private final long userId;
    private final String login;
    private final String fullName;
    private final Role role;
    private final Long tenantId;
    private final Instant expiresAt;

    public SessionInfo(
            String token,
            long userId,
            String login,
            String fullName,
            Role role,
            Long tenantId,
            Instant expiresAt
    ) {
        this.token = token;
        this.userId = userId;
        this.login = login;
        this.fullName = fullName;
        this.role = role;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
    }

    public String getToken() { return token; }
    public long getUserId() { return userId; }
    public String getLogin() { return login; }
    public String getFullName() { return fullName; }
    public Role getRole() { return role; }
    public Long getTenantId() { return tenantId; }
    public Instant getExpiresAt() { return expiresAt; }

    public boolean isExpired() {
        return Instant.now().isAfter(expiresAt);
    }
}
