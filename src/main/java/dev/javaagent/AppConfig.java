package dev.javaagent;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

final class AppConfig {
    private final Map<String, String> values = new HashMap<>();

    final String profile;
    final String host;
    final int port;
    final URI origin;
    final String databaseUrl;
    final String databaseUsername;
    final String databasePassword;
    final boolean initializeDatabase;
    final int sessionHours;
    final boolean registrationEnabled;
    final URI ollamaUrl;
    final String model;
    final int ollamaTimeoutSeconds;
    final boolean ollamaCpuOnly;

    AppConfig() throws IOException {
        profile = System.getenv().getOrDefault("APP_PROFILE", "").trim();
        if (!profile.isEmpty() && !"dev".equals(profile)) {
            throw new IllegalArgumentException("APP_PROFILE 支持空值或 dev。");
        }
        Path directory = Paths.get(System.getenv().getOrDefault("APP_CONFIG_DIR", "config"));
        load("application.yml", directory);
        if (!profile.isEmpty()) load("application-" + profile + ".yml", directory);

        host = value("server.host", "APP_HOST");
        port = number("server.port", "PORT", 0, 65535);
        String address = value("server.origin", "APP_ORIGIN");
        origin = address.isEmpty() ? null : URI.create(address);
        if (origin != null && (!"https".equals(origin.getScheme()) || origin.getHost() == null
                || !origin.getRawPath().isEmpty() || origin.getUserInfo() != null
                || origin.getQuery() != null || origin.getFragment() != null)) {
            throw new IllegalArgumentException("server.origin 需要是完整的 HTTPS 源地址，例如 https://assistant.example.com。");
        }
        if (origin == null && !"127.0.0.1".equals(host) && !"localhost".equals(host)) {
            throw new IllegalArgumentException("监听非本机地址时需要配置 HTTPS 的 server.origin。");
        }
        databaseUrl = value("database.url", "MYSQL_URL");
        if (!databaseUrl.startsWith("jdbc:mysql://")) throw new IllegalArgumentException("database.url 需要是 MySQL JDBC 地址。");
        databaseUsername = value("database.username", "MYSQL_USER");
        databasePassword = value("database.password", "MYSQL_PASSWORD");
        if (databasePassword.isEmpty()) throw new IllegalArgumentException("请设置 MYSQL_PASSWORD 或配置 database.password。");
        initializeDatabase = flag("database.initialize", "MYSQL_INITIALIZE");
        sessionHours = number("auth.session-hours", "APP_SESSION_HOURS", 1, 720);
        registrationEnabled = flag("auth.registration-enabled", "APP_REGISTRATION_ENABLED");
        ollamaUrl = URI.create(value("ollama.url", "OLLAMA_URL"));
        model = value("ollama.model", "OLLAMA_MODEL");
        ollamaTimeoutSeconds = number("ollama.timeout-seconds", "OLLAMA_TIMEOUT_SECONDS", 1, 3600);
        ollamaCpuOnly = flag("ollama.cpu-only", "OLLAMA_CPU_ONLY");
    }

    private void load(String filename, Path directory) throws IOException {
        try (InputStream input = AppConfig.class.getResourceAsStream("/" + filename)) {
            read(input);
        }
        Path file = directory.resolve(filename);
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                read(input);
            }
        }
    }

    private void read(InputStream input) {
        if (input == null) return;
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Object yaml = new Yaml(new SafeConstructor(options)).load(input);
        if (yaml == null) return;
        if (!(yaml instanceof Map)) throw new IllegalArgumentException("YAML 配置需要使用键值结构。");
        flatten("", (Map<?, ?>) yaml);
    }

    private void flatten(String prefix, Map<?, ?> fields) {
        for (Map.Entry<?, ?> field : fields.entrySet()) {
            String name = prefix + field.getKey();
            Object value = field.getValue();
            if (value instanceof Map) {
                flatten(name + ".", (Map<?, ?>) value);
            } else {
                values.put(name, value == null ? "" : String.valueOf(value));
            }
        }
    }

    private String value(String name, String env) {
        String value = System.getenv(env);
        return value == null ? values.getOrDefault(name, "") : value;
    }

    private int number(String name, String env, int min, int max) {
        int number;
        try {
            number = Integer.parseInt(value(name, env).trim());
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(name + " 需要是整数。");
        }
        if (number < min || number > max) throw new IllegalArgumentException(name + " 超出有效范围。");
        return number;
    }

    private boolean flag(String name, String env) {
        String value = value(name, env).trim();
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new IllegalArgumentException(name + " 需要设置为 true 或 false。");
        }
        return Boolean.parseBoolean(value);
    }
}
