package ru.sut.malldocs.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Загрузчик параметров из файла application.properties.
 * Сначала проверяет внешний файл в рабочем каталоге, затем ресурс внутри classpath/JAR.
 */
public class AppConfig {
    public record LoadError(String fileName, String detail) {
    }

    private final Properties props = new Properties();
    private LoadError loadError;

    public static AppConfig load(String fileName) {
        AppConfig cfg = new AppConfig();
        Path external = Path.of(fileName);
        try {
            if (Files.exists(external)) {
                try (Reader r = Files.newBufferedReader(external, StandardCharsets.UTF_8)) {
                    cfg.props.load(r);
                }
            } else {
                try (InputStream in = AppConfig.class.getClassLoader().getResourceAsStream(fileName)) {
                    if (in != null) {
                        cfg.props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                    }
                }
            }
        } catch (IOException e) {
            cfg.loadError = new LoadError(fileName, e.getMessage());
        }
        return cfg;
    }

    public LoadError getLoadError() {
        return loadError;
    }

    public String get(String key, String def) {
        String value = props.getProperty(key);
        return value == null ? def : value.trim();
    }

    public String getNonBlank(String key, String def) {
        String value = props.getProperty(key);
        return (value == null || value.isBlank()) ? def : value.trim();
    }

    public int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public long getLong(String key, long def) {
        try {
            return Long.parseLong(get(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}