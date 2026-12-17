package ru.sut.malldocs.view;

import ru.sut.malldocs.config.AppConfig;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Консольное представление событий сервера (слой View в MVC, аналог ServerConsoleView в lab7).
 * Единственный класс серверного приложения, выполняющий вывод в консоль.
 */
public class ServerConsoleView {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public void logInfo(String component, String message) {
        log("INFO", component, message);
    }

    public void logWarn(String component, String message) {
        log("WARN", component, message);
    }

    public void logError(String component, String message, Throwable throwable) {
        String detail = message + (throwable != null && throwable.getMessage() != null
                ? " | " + throwable.getMessage()
                : "");
        logErr("ERROR", component, detail);
    }

    public void logConfigError(AppConfig.LoadError err) {
        String detail = (err.detail() == null || err.detail().isBlank()) ? "неизвестная ошибка" : err.detail();
        logErr("ERROR", "AppConfig", "Ошибка загрузки конфигурации (" + err.fileName() + "): " + detail);
    }

    public void logDbNotReadyWarning() {
        logWarn("ServerApplication",
                "Предупреждение: БД ещё не доступна. Убедитесь, что MySQL/MariaDB (XAMPP) запущена и выполнена схема sql/schema.sql.");
    }

    private static synchronized void log(String level, String component, String message) {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        System.out.printf("[%s] [%-5s] [%-18s] %s%n", timestamp, level, component, message);
    }

    private static synchronized void logErr(String level, String component, String message) {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        System.err.printf("[%s] [%-5s] [%-18s] %s%n", timestamp, level, component, message);
    }
}