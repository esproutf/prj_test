package ru.sut.malldocs.view;

/**
 * DTO исходящего JSON-ответа сервера (слой View в серверном MVC).
 */
public class ApiResponse {
    private final String status;
    private final int code;
    private final String message;
    private final Object data;
    private final long timestamp;

    private ApiResponse(String status, int code, String message, Object data) {
        this.status = status;
        this.code = code;
        this.message = message;
        this.data = data;
        this.timestamp = System.currentTimeMillis();
    }

    public static ApiResponse ok(Object data) {
        return new ApiResponse("OK", 200, "Успешно", data);
    }

    public static ApiResponse ok(String message, Object data) {
        return new ApiResponse("OK", 200, message, data);
    }

    public static ApiResponse error(int code, String message) {
        return new ApiResponse("ERROR", code, message, null);
    }

    public String getStatus() { return status; }
    public int getCode() { return code; }
    public String getMessage() { return message; }
    public Object getData() { return data; }
    public long getTimestamp() { return timestamp; }
}
