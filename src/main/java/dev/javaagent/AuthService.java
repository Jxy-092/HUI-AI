package dev.javaagent;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

final class AuthService {
    private static final String COOKIE = "java_agent_session";
    private static final String TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";
    private static final int HASH_ITERATIONS = 600000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final Database database;
    private final boolean registrationEnabled;
    private final long sessionSeconds;
    private final boolean secureCookie;

    AuthService(Database database, AppConfig config) {
        this.database = database;
        this.registrationEnabled = config.registrationEnabled;
        this.sessionSeconds = TimeUnit.HOURS.toSeconds(config.sessionHours);
        this.secureCookie = config.origin != null;
    }

    User register(HttpExchange exchange, JsonObject body) throws SQLException {
        if (!registrationEnabled) throw new ApiException(403, "当前未开放注册。");
        String username = username(body);
        String password = JavaAssistant.string(body, "password");
        if (password.length() < 12 || password.length() > 128) {
            throw new ApiException(400, "密码长度需要在 12 到 128 个字符之间。");
        }
        byte[] salt = randomBytes(16);
        String hash = HASH_ITERATIONS + "$" + ENCODER.encodeToString(salt) + "$"
            + ENCODER.encodeToString(derive(password, salt, HASH_ITERATIONS));
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO agent_user(username,password_hash,created_at) VALUES(?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, username);
                statement.setString(2, hash);
                statement.setLong(3, System.currentTimeMillis());
                try {
                    statement.executeUpdate();
                } catch (SQLException error) {
                    if (error.getErrorCode() == 1062 || "23505".equals(error.getSQLState())) {
                        throw new ApiException(409, "该用户名已存在。");
                    }
                    throw error;
                }
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Missing generated user id");
                    User user = new User(keys.getLong(1), username);
                    String token = issueSession(connection, user.id, token(exchange));
                    connection.commit();
                    setCookie(exchange, token, sessionSeconds);
                    return user;
                }
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    User login(HttpExchange exchange, JsonObject body) throws SQLException {
        String username = username(body);
        String password = JavaAssistant.string(body, "password");
        if (password.isEmpty() || password.length() > 128) throw new ApiException(401, "用户名或密码错误。");
        User found = null;
        String hash = null;
        try (Connection connection = database.connect(); PreparedStatement statement = connection.prepareStatement(
            "SELECT id,username,password_hash FROM agent_user WHERE username=?")) {
            statement.setString(1, username);
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    found = new User(row.getLong("id"), row.getString("username"));
                    hash = row.getString("password_hash");
                }
            }
        }
        if (!matches(password, hash)) throw new ApiException(401, "用户名或密码错误。");
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                String token = issueSession(connection, found.id, token(exchange));
                connection.commit();
                setCookie(exchange, token, sessionSeconds);
                return found;
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    User current(HttpExchange exchange) throws SQLException {
        String token = token(exchange);
        if (token == null) throw new ApiException(401, "请先登录。");
        try (Connection connection = database.connect(); PreparedStatement statement = connection.prepareStatement(
            "SELECT u.id,u.username FROM agent_session s JOIN agent_user u ON u.id=s.user_id "
                + "WHERE s.token_hash=? AND s.expires_at>?")) {
            statement.setString(1, tokenHash(token));
            statement.setLong(2, System.currentTimeMillis());
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    String username = row.getString("username");
                    String expected = exchange.getRequestHeaders().getFirst("X-Assistant-Account");
                    if (expected != null && !username.equals(expected)) {
                        throw new ApiException(401, "当前登录账号已变更，请重新打开会话。");
                    }
                    return new User(row.getLong("id"), username);
                }
            }
        }
        throw new ApiException(401, "登录已过期，请重新登录。");
    }

    void logout(HttpExchange exchange) throws SQLException {
        String token = token(exchange);
        if (token != null) {
            try (Connection connection = database.connect()) {
                deleteToken(connection, token);
            }
        }
        setCookie(exchange, "", 0);
    }

    private String issueSession(Connection connection, long userId, String previous) throws SQLException {
        String token = ENCODER.encodeToString(randomBytes(32));
        long now = System.currentTimeMillis();
        if (previous != null) deleteToken(connection, previous);
        try (PreparedStatement expired = connection.prepareStatement(
                "DELETE FROM agent_session WHERE user_id=? AND expires_at<=?");
             PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO agent_session(token_hash,user_id,expires_at) VALUES(?,?,?)")) {
            expired.setLong(1, userId);
            expired.setLong(2, now);
            expired.executeUpdate();
            insert.setString(1, tokenHash(token));
            insert.setLong(2, userId);
            insert.setLong(3, now + TimeUnit.SECONDS.toMillis(sessionSeconds));
            insert.executeUpdate();
        }
        return token;
    }

    private void deleteToken(Connection connection, String token) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM agent_session WHERE token_hash=?")) {
            statement.setString(1, tokenHash(token));
            statement.executeUpdate();
        }
    }

    private void setCookie(HttpExchange exchange, String token, long maxAge) {
        exchange.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + maxAge
            + (secureCookie ? "; Secure" : ""));
    }

    private static String token(HttpExchange exchange) {
        String cookies = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookies == null) return null;
        String prefix = COOKIE + "=";
        for (String cookie : cookies.split(";")) {
            String field = cookie.trim();
            if (field.startsWith(prefix)) {
                String value = field.substring(prefix.length());
                return value.matches(TOKEN_PATTERN) ? value : null;
            }
        }
        return null;
    }

    private static String username(JsonObject body) {
        String username = JavaAssistant.string(body, "username").trim().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_]{3,32}")) {
            throw new ApiException(400, "用户名需要 3 到 32 个字母、数字或下划线。");
        }
        return username;
    }

    private static boolean matches(String password, String hash) {
        if (hash == null) {
            derive(password, new byte[16], HASH_ITERATIONS);
            return false;
        }
        String[] fields = hash.split("\\$", -1);
        byte[] expected = Base64.getUrlDecoder().decode(fields[2]);
        byte[] actual = derive(password, Base64.getUrlDecoder().decode(fields[1]), Integer.parseInt(fields[0]));
        return MessageDigest.isEqual(expected, actual);
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("无法初始化密码散列算法。", error);
        } finally {
            spec.clearPassword();
        }
    }

    private static String tokenHash(String token) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                hex.append(Character.forDigit((value >>> 4) & 15, 16)).append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static final class User {
        final transient long id;
        final String username;

        User(long id, String username) {
            this.id = id;
            this.username = username;
        }
    }
}
