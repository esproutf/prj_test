package ru.sut.malldocs.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Конфигурация серверного приложения ТРЦ.
 * Приоритет параметров: аргументы запуска -> переменные окружения -> application.properties -> значения по умолчанию.
 */
public final class ServerConfig {
    private static final String DEFAULT_DB_URL =
            "jdbc:mysql://127.0.0.1:3306/mall_docs_db?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=LOCAL&characterEncoding=UTF-8";

    private final String host;
    private final int port;
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final Path storageDir;
    private final Path frontendDir;
    private final int threadPoolSize;
    private final long maxUploadBytes;
    private final int sessionTtlHours;
    private final int maintenancePeriodMinutes;
    private final AppConfig.LoadError loadError;

    private ServerConfig(
            String host,
            int port,
            String dbUrl,
            String dbUser,
            String dbPassword,
            Path storageDir,
            Path frontendDir,
            int threadPoolSize,
            long maxUploadBytes,
            int sessionTtlHours,
            int maintenancePeriodMinutes,
            AppConfig.LoadError loadError
    ) {
        this.host = host;
        this.port = port;
        this.dbUrl = dbUrl;
        this.dbUser = dbUser;
        this.dbPassword = dbPassword;
        this.storageDir = storageDir;
        this.frontendDir = frontendDir;
        this.threadPoolSize = threadPoolSize;
        this.maxUploadBytes = maxUploadBytes;
        this.sessionTtlHours = sessionTtlHours;
        this.maintenancePeriodMinutes = maintenancePeriodMinutes;
        this.loadError = loadError;
    }

    public static ServerConfig fromEnvironment(String[] args) {
        return load("application.properties", args);
    }

    public static ServerConfig load(String propertiesFile, String[] args) {
        AppConfig props = AppConfig.load(propertiesFile);

        String host = getEnvOrDefault("SERVER_HOST", props.getNonBlank("server.host", "0.0.0.0"));
        int port = parseIntOrDefault(
                getEnvOrDefault("SERVER_PORT", props.getNonBlank("server.port", "5555")),
                5555
        );
        if (args != null && args.length > 0) {
            port = parseIntOrDefault(args[0], port);
        }

        String dbUrl = getEnvOrDefault("DB_URL", props.getNonBlank("db.url", DEFAULT_DB_URL));
        String dbUser = getEnvOrDefault("DB_USER", props.getNonBlank("db.user", "root"));
        String dbPassword = getEnvOrDefault("DB_PASSWORD", props.get("db.password", ""));

        Path storageDir = Paths.get(getEnvOrDefault("STORAGE_DIR", props.getNonBlank("storage.dir", "./storage")));
        Path frontendDir = resolveFrontendDir(props);

        int threadPoolSize = Math.max(1, parseIntOrDefault(
                getEnvOrDefault("THREAD_POOL_SIZE", props.getNonBlank("server.thread-pool-size", "24")),
                24
        ));
        long maxUploadBytes = Math.max(1024L, parseLongOrDefault(
                getEnvOrDefault("MAX_UPLOAD_BYTES", props.getNonBlank("storage.max-upload-bytes", String.valueOf(25L * 1024L * 1024L))),
                25L * 1024L * 1024L
        ));
        int sessionTtlHours = Math.max(1, props.getInt("session.ttl.hours", 12));
        int maintenancePeriodMinutes = Math.max(1, props.getInt("maintenance.period.min", 15));

        return new ServerConfig(
                host, port, dbUrl, dbUser, dbPassword, storageDir, frontendDir,
                threadPoolSize, maxUploadBytes, sessionTtlHours, maintenancePeriodMinutes, props.getLoadError()
        );
    }

    private static Path resolveFrontendDir(AppConfig props) {
        String envDir = System.getenv("FRONTEND_DIR");
        if (envDir != null && !envDir.isBlank()) {
            return Paths.get(envDir.trim()).toAbsolutePath().normalize();
        }
        String propDir = props.get("frontend.dir", "");
        if (!propDir.isBlank()) {
            return Paths.get(propDir).toAbsolutePath().normalize();
        }
        List<String> candidates = List.of("../client", "./client", "../frontend", "./frontend", "./web", "./public", ".");
        for (String c : candidates) {
            Path p = Paths.get(c).toAbsolutePath().normalize();
            if (Files.isRegularFile(p.resolve("index.html"))) {
                return p;
            }
        }
        return Paths.get("../client").toAbsolutePath().normalize();
    }

    private static String getEnvOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private static int parseIntOrDefault(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static long parseLongOrDefault(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getDbUrl() { return dbUrl; }
    public String getDbUser() { return dbUser; }
    public String getDbPassword() { return dbPassword; }
    public Path getStorageDir() { return storageDir; }
    public Path getFrontendDir() { return frontendDir; }
    public int getThreadPoolSize() { return threadPoolSize; }
    public long getMaxUploadBytes() { return maxUploadBytes; }
    public int getSessionTtlHours() { return sessionTtlHours; }
    public int getMaintenancePeriodMinutes() { return maintenancePeriodMinutes; }
    public AppConfig.LoadError getLoadError() { return loadError; }
}