package ru.sut.malldocs.util;

/**
 * Бизнес-исключение уровня контроллеров и сервисов с HTTP-кодом ответа.
 */
public class ApiException extends RuntimeException {
    private final int statusCode;

    public ApiException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public int getStatusCode() {
        return statusCode;
    }
}
