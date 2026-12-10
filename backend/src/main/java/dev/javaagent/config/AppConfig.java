package dev.javaagent.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.net.URI;
import java.util.Locale;

@Component
public class AppConfig {
    @Autowired
    private Environment environment;

    private URI publicOrigin;
    private URI frontendOrigin;
    private String modelProvider;

    @PostConstruct
    void validate() {
        publicOrigin = origin("agent.web.public-origin", true);
        frontendOrigin = origin("agent.web.frontend-origin", false);
        String host = environment.getProperty("server.address", "127.0.0.1");
        if (publicOrigin == null && !"127.0.0.1".equals(host) && !"localhost".equals(host)) {
            throw new IllegalArgumentException("监听非本机地址时需要设置 HTTPS 访问源 APP_ORIGIN。");
        }
        if (environment.getProperty("spring.datasource.password", "").isEmpty()) {
            throw new IllegalArgumentException("请设置 MYSQL_PASSWORD 或 spring.datasource.password。");
        }
        if (sessionHours() < 1 || sessionHours() > 720) {
            throw new IllegalArgumentException("agent.auth.session-hours 需要在 1 到 720 之间。");
        }
        modelProvider = environment.getProperty("agent.model.provider", "ollama").trim().toLowerCase(Locale.ROOT);
        switch (modelProvider) {
            case "ollama":
            case "openai":
            case "deepseek":
            case "compatible":
                break;
            default:
                throw new IllegalArgumentException("MODEL_PROVIDER 支持 ollama、openai、deepseek、compatible。");
        }
        String timeoutKey = "ollama".equals(modelProvider) ? "agent.ollama.timeout-seconds" : "agent.cloud.timeout-seconds";
        int timeout = environment.getRequiredProperty(timeoutKey, Integer.class);
        if (timeout < 1 || timeout > 3600) {
            throw new IllegalArgumentException(timeoutKey + " 需要在 1 到 3600 之间。");
        }
    }

    public URI publicOrigin() {
        return publicOrigin;
    }

    public URI frontendOrigin() {
        return frontendOrigin;
    }

    public boolean initializeDatabase() {
        return environment.getRequiredProperty("agent.database.initialize", Boolean.class);
    }

    public int sessionHours() {
        return environment.getRequiredProperty("agent.auth.session-hours", Integer.class);
    }

    public boolean registrationEnabled() {
        return environment.getRequiredProperty("agent.auth.registration-enabled", Boolean.class);
    }

    public URI ollamaUrl() {
        return URI.create(environment.getRequiredProperty("agent.ollama.url"));
    }

    public String model() {
        return "ollama".equals(modelProvider) ? environment.getRequiredProperty("agent.ollama.model") : cloudProperty("model");
    }

    public String modelProvider() {
        return modelProvider;
    }

    public String cloudProperty(String name) {
        return environment.getRequiredProperty("agent.cloud." + modelProvider + "." + name).trim();
    }

    public int cloudTimeoutSeconds() {
        return environment.getRequiredProperty("agent.cloud.timeout-seconds", Integer.class);
    }

    public int ollamaTimeoutSeconds() {
        return environment.getRequiredProperty("agent.ollama.timeout-seconds", Integer.class);
    }

    public boolean ollamaCpuOnly() {
        return environment.getRequiredProperty("agent.ollama.cpu-only", Boolean.class);
    }

    private URI origin(String key, boolean requireHttps) {
        String address = environment.getProperty(key, "").trim();
        if (address.isEmpty()) return null;
        URI origin = URI.create(address);
        boolean scheme = "https".equals(origin.getScheme()) || (!requireHttps && "http".equals(origin.getScheme()));
        if (!scheme || origin.getHost() == null || !origin.getRawPath().isEmpty() || origin.getUserInfo() != null
                || origin.getQuery() != null || origin.getFragment() != null) {
            throw new IllegalArgumentException(key + " 需要是只有协议、主机和可选端口的访问地址。");
        }
        return origin;
    }
}
