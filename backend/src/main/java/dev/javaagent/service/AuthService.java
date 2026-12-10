package dev.javaagent.service;

import com.google.gson.JsonObject;
import dev.javaagent.common.ApiException;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.AppConfig;
import dev.javaagent.mapper.AuthMapper;
import dev.javaagent.model.UserAccount;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@Service
public class AuthService {
    private static final int HASH_ITERATIONS = 600000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    @Autowired
    private AuthMapper mapper;

    @Autowired
    private AppConfig config;

    @Transactional(rollbackFor = Exception.class)
    public Login register(String previous, JsonObject body) {
        if (!config.registrationEnabled()) throw new ApiException(403, "当前未开放注册。");
        String username = username(body);
        String password = JsonSupport.string(body, "password");
        if (password.length() < 12 || password.length() > 128) {
            throw new ApiException(400, "密码长度需要在 12 到 128 个字符之间。");
        }
        byte[] salt = randomBytes(16);
        UserAccount account = new UserAccount();
        account.username = username;
        account.passwordHash = HASH_ITERATIONS + "$" + ENCODER.encodeToString(salt) + "$"
            + ENCODER.encodeToString(derive(password, salt, HASH_ITERATIONS));
        try {
            mapper.insertUser(account, System.currentTimeMillis());
        } catch (DuplicateKeyException error) {
            throw new ApiException(409, "该用户名已存在。");
        }
        return issueSession(account, previous);
    }

    @Transactional(rollbackFor = Exception.class)
    public Login login(String previous, JsonObject body) {
        String username = username(body);
        String password = JsonSupport.string(body, "password");
        if (password.isEmpty() || password.length() > 128) throw new ApiException(401, "用户名或密码错误。");
        UserAccount found = mapper.findUser(username);
        if (!matches(password, found == null ? null : found.passwordHash)) {
            throw new ApiException(401, "用户名或密码错误。");
        }
        return issueSession(found, previous);
    }

    public UserAccount current(String token, String expected) {
        if (token == null) throw new ApiException(401, "请先登录。");
        UserAccount account = mapper.findBySession(tokenHash(token), System.currentTimeMillis());
        if (account == null) throw new ApiException(401, "登录已过期，请重新登录。");
        if (expected != null && !account.username.equals(expected)) {
            throw new ApiException(401, "当前登录账号已变更，请重新打开会话。");
        }
        return account;
    }

    public void logout(String token) {
        if (token != null) mapper.deleteSession(tokenHash(token));
    }

    private Login issueSession(UserAccount account, String previous) {
        Login login = new Login();
        login.account = account;
        login.token = ENCODER.encodeToString(randomBytes(32));
        login.maxAge = TimeUnit.HOURS.toSeconds(config.sessionHours());
        long now = System.currentTimeMillis();
        if (previous != null) mapper.deleteSession(tokenHash(previous));
        mapper.deleteExpiredSessions(account.id, now);
        mapper.insertSession(tokenHash(login.token), account.id, now + TimeUnit.SECONDS.toMillis(login.maxAge));
        return login;
    }

    private static String username(JsonObject body) {
        String username = JsonSupport.string(body, "username").trim().toLowerCase(Locale.ROOT);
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

    public static final class Login {
        public UserAccount account;
        public String token;
        public long maxAge;
    }
}
