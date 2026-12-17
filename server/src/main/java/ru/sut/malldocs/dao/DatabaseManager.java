package ru.sut.malldocs.dao;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.util.ServerEventListener;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Менеджер JDBC-подключений к реляционной БД MySQL / MariaDB (XAMPP).
 */
public class DatabaseManager {
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final ServerEventListener listener;

    public DatabaseManager(ServerConfig config) {
        this(config, ServerEventListener.NOOP);
    }

    public DatabaseManager(ServerConfig config, ServerEventListener listener) {
        this.dbUrl = config.getDbUrl();
        this.dbUser = config.getDbUser();
        this.dbPassword = config.getDbPassword();
        this.listener = listener != null ? listener : ServerEventListener.NOOP;
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("JDBC драйвер MySQL не найден", ex);
        }
    }

    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    public boolean testConnection() {
        try (Connection conn = getConnection()) {
            boolean valid = conn.isValid(3);
            listener.onInfo("DatabaseManager", "Подключение к БД успешно проверено: " + dbUrl);
            return valid;
        } catch (SQLException ex) {
            listener.onError("DatabaseManager", "Ошибка подключения к БД", ex);
            return false;
        }
    }
}