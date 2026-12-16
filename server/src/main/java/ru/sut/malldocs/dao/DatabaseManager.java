package ru.sut.malldocs.dao;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.util.ServerLogger;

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

    public DatabaseManager(ServerConfig config) {
        this.dbUrl = config.getDbUrl();
        this.dbUser = config.getDbUser();
        this.dbPassword = config.getDbPassword();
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
            ServerLogger.info("DatabaseManager", "Подключение к БД успешно проверено: " + dbUrl);
            return valid;
        } catch (SQLException ex) {
            ServerLogger.error("DatabaseManager", "Ошибка подключения к БД", ex);
            return false;
        }
    }
}