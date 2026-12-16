package ru.sut.malldocs.util;

/**
 * Исключение оптимистической блокировки при конфликте версий записи (HTTP 409).
 */
public class OptimisticLockException extends RuntimeException {
    private final String entityType;
    private final long entityId;

    public OptimisticLockException(String entityType, long entityId) {
        super("Конфликт версий: запись " + entityType + " #" + entityId + " была изменена другим пользователем. Обновите данные и повторите попытку.");
        this.entityType = entityType;
        this.entityId = entityId;
    }

    public String getEntityType() {
        return entityType;
    }

    public long getEntityId() {
        return entityId;
    }
}
