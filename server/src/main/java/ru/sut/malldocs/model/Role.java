package ru.sut.malldocs.model;

/**
 * Роли пользователей информационной системы ТРЦ.
 */
public enum Role {
    ADMIN,
    STAFF,
    TENANT;

    public static Role fromString(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Роль не указана");
        }
        return Role.valueOf(value.trim().toUpperCase());
    }
}
