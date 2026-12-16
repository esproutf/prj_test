package ru.sut.malldocs.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Потокобезопасный логгер серверных событий, сетевых запросов и ошибок.
 */
public final class ServerLogger {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private ServerLogger() {
    }

    public static void info(String component, String message) {
        log("INFO", component, message);
    }

    public static void warn(String component, String message) {
        log("WARN", component, message);
    }

    public static void error(String component, String message, Throwable throwable) {
        log("ERROR", component, message + (throwable != null ? " | " + throwable.getMessage() : ""));
    }

    private static synchronized void log(String level, String component, String message) {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        System.out.printf("[%s] [%-5s] [%-18s] %s%n", timestamp, level, component, message);
    }
}
