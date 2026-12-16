package ru.sut.malldocs.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Конфигурация серверного приложения ТРЦ.
 * Поддерживает переопределение параметров через переменные окружения или аргументы запуска.
 */
public final class ServerConfig {
    private final String host;
    private final int port;
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final Path storageDir;
    private final Path frontendDir;
    private final int threadPoolSize;
    private final long maxUploadBytes;

    private ServerConfig(
            String host,
            int port,
            String dbUrl,
            String dbUser,
            String dbPassword,
            Path storageDir,
            Path frontendDir,
            int threadPoolSize,
            long maxUploadBytes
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
    }

    public static ServerConfig fromEnvironment(String[] args) {
        String host = getEnvOrDefault("SERVER_HOST", "0.0.0.0");
        int port = Integer.parseInt(getEnvOrDefault("SERVER_PORT", "5555"));
        if (args != null && args.length > 0) {
            port = Integer.parseInt(args[0]);
        }
        String dbUrl = getEnvOrDefault(
                "DB_URL",
                "jdbc:mysql://127.0.0.1:3306/mall_docs_db?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=LOCAL&characterEncoding=UTF-8"
        );
        String dbUser = getEnvOrDefault("DB_USER", "root");
        String dbPassword = getEnvOrDefault("DB_PASSWORD", "");
        Path storageDir = Paths.get(getEnvOrDefault("STORAGE_DIR", "./storage"));
        Path frontendDir = resolveFrontendDir();
        int threadPoolSize = Integer.parseInt(getEnvOrDefault("THREAD_POOL_SIZE", "24"));
        long maxUploadBytes = Long.parseLong(getEnvOrDefault("MAX_UPLOAD_BYTES", String.valueOf(25L * 1024L * 1024L)));

        return new ServerConfig(host, port, dbUrl, dbUser, dbPassword, storageDir, frontendDir, threadPoolSize, maxUploadBytes);
    }

    private static Path resolveFrontendDir() {
        String envDir = System.getenv("FRONTEND_DIR");
        if (envDir != null && !envDir.isBlank()) {
            return Paths.get(envDir.trim()).toAbsolutePath().normalize();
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

    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getDbUrl() { return dbUrl; }
    public String getDbUser() { return dbUser; }
    public String getDbPassword() { return dbPassword; }
    public Path getStorageDir() { return storageDir; }
    public Path getFrontendDir() { return frontendDir; }
    public int getThreadPoolSize() { return threadPoolSize; }
    public long getMaxUploadBytes() { return maxUploadBytes; }
}