package ua.kpi.musicplayer.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

public final class AppConfig {

    public static final String DEFAULT_SERVER_URL = "http://localhost:8080";
    public static final int DEFAULT_PORT = 8080;

    private static final String USER_CONFIG_DIR = ".musicplayer";
    private static final String CONFIG_FILE_NAME = "application.properties";

    private final Map<String, String> values;
    private final Path userConfigFile;
    private volatile String serverUrl;

    private AppConfig(Map<String, String> values, Path userConfigFile) {
        this.values = new LinkedHashMap<>(values);
        this.userConfigFile = userConfigFile;
        this.serverUrl = resolveServerUrl();
    }

    public static AppConfig load(String[] args) {
        Map<String, String> cli = parseArguments(args);
        Path userConfig = defaultUserConfigFile();
        Properties properties = new Properties();

        String explicitConfig = cli.get("config");
        if (explicitConfig != null && !explicitConfig.isBlank()) {
            loadIfExists(properties, Path.of(expand(explicitConfig)));
        } else {
            loadIfExists(properties, Path.of("application.properties"));
            loadIfExists(properties, Path.of("config", "application.properties"));
            loadIfExists(properties, userConfig);
        }

        Map<String, String> values = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            values.put(name, properties.getProperty(name));
        }
        values.putAll(cli);
        if (!cli.containsKey("server.url")
                && (cli.containsKey("port") || cli.containsKey("server.port"))) {
            String portValue = cli.getOrDefault("port", cli.get("server.port"));
            try {
                int cliPort = Integer.parseInt(portValue.trim());
                if (cliPort > 0 && cliPort <= 65535) {
                    values.put("server.url", "http://localhost:" + cliPort);
                }
            } catch (NumberFormatException ignored) {
                // Некоректний --port залишить значення server.url або типовий порт
            }
        }
        return new AppConfig(values, userConfig);
    }

    public String serverUrl() {
        return serverUrl;
    }

    public int port() {
        return intValue(values.getOrDefault("server.port", values.getOrDefault("port", "")),
                DEFAULT_PORT);
    }

    public Path mediaDir() {
        return pathValue(values.getOrDefault("media.dir", values.getOrDefault("media", "")),
                Path.of("media"));
    }

    public Path dbPath() {
        return pathValue(values.getOrDefault("db.path", values.getOrDefault("db", "")),
                Path.of(System.getProperty("user.home"), "musicplayer.db"));
    }

    public Path cacheDir() {
        return pathValue(values.get("cache.dir"),
                Path.of(System.getProperty("user.home"), "musicplayer-cache"));
    }

    public Path stateFile() {
        return pathValue(values.get("state.file"),
                Path.of(System.getProperty("user.home"), "musicplayer-state.properties"));
    }

    public Path userConfigFile() {
        return userConfigFile;
    }

    public synchronized void updateServerUrl(String value) {
        String normalized = normalizeServerUrl(value);
        Properties properties = new Properties();
        loadIfExists(properties, userConfigFile);
        properties.setProperty("server.url", normalized);
        try {
            Path parent = userConfigFile.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream output = Files.newOutputStream(userConfigFile)) {
                properties.store(output, "Music Player configuration");
            }
        } catch (IOException e) {
            System.err.println("[CONFIG] Не вдалося зберегти адресу сервера: " + e.getMessage());
        }
        values.put("server.url", normalized);
        serverUrl = normalized;
    }

    public String summary() {
        return "server.url=" + serverUrl
                + ", server.port=" + port()
                + ", media=" + mediaDir()
                + ", db=" + dbPath()
                + ", config=" + userConfigFile;
    }

    private String resolveServerUrl() {
        String configured = values.get("server.url");
        if (configured != null && !configured.isBlank()) {
            try {
                return normalizeServerUrl(configured);
            } catch (IllegalArgumentException e) {
                System.err.println("[CONFIG] Некоректний server.url: " + e.getMessage()
                        + " — використано http://localhost:" + port());
            }
        }
        return "http://localhost:" + port();
    }

    private static String normalizeServerUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Адреса сервера не може бути порожньою");
        }
        String candidate = value.trim();
        if (!candidate.endsWith("/")) {
            candidate = candidate + "/";
        }
        try {
            URI uri = new URI(candidate);
            String scheme = uri.getScheme();
            if (scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException("Очікується адреса виду http://host:port");
            }
            String result = uri.toString();
            while (result.endsWith("/")) {
                result = result.substring(0, result.length() - 1);
            }
            return result;
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Некоректна адреса сервера: " + value, e);
        }
    }

    private Path pathValue(String value, Path fallback) {
        if (value == null || value.isBlank()) {
            return fallback.toAbsolutePath().normalize();
        }
        try {
            return Path.of(expand(value)).toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            System.err.println("[CONFIG] Некоректний шлях: " + value
                    + " — використано " + fallback);
            return fallback.toAbsolutePath().normalize();
        }
    }

    private static int intValue(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 && parsed <= 65535 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String expand(String value) {
        String home = System.getProperty("user.home", "");
        return value.replace("${user.home}", home)
                .replace("~", home);
    }

    private static Map<String, String> parseArguments(String[] args) {
        Map<String, String> result = new LinkedHashMap<>();
        if (args == null) {
            return result;
        }
        for (int index = 0; index < args.length; index++) {
            String argument = args[index];
            if (argument == null || !argument.startsWith("--")) {
                continue;
            }
            String body = argument.substring(2);
            int equals = body.indexOf('=');
            if (equals >= 0) {
                result.put(body.substring(0, equals), body.substring(equals + 1));
            } else if (index + 1 < args.length && !args[index + 1].startsWith("--")) {
                result.put(body, args[++index]);
            } else {
                result.put(body, "true");
            }
        }
        return result;
    }

    private static void loadIfExists(Properties properties, Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException e) {
            System.err.println("[CONFIG] Не вдалося прочитати " + file + ": " + e.getMessage());
        }
    }

    private static Path defaultUserConfigFile() {
        return Path.of(System.getProperty("user.home"), USER_CONFIG_DIR, CONFIG_FILE_NAME)
                .toAbsolutePath()
                .normalize();
    }
}
