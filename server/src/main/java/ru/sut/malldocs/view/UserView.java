package ru.sut.malldocs.view;

import ru.sut.malldocs.model.User;

/**
 * Безопасное представление пользователя для слоя View (без passwordHash).
 */
public record UserView(
        long id,
        String login,
        String fullName,
        String role,
        Long tenantId,
        boolean blocked,
        int version,
        String createdAt
) {
    public static UserView fromModel(User u) {
        return new UserView(
                u.getId(),
                u.getLogin(),
                u.getFullName(),
                u.getRole().name(),
                u.getTenantId(),
                u.isBlocked(),
                u.getVersion(),
                u.getCreatedAt()
        );
    }
}