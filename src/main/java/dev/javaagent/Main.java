package dev.javaagent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Main {
    static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final int JSON_LIMIT = 128 * 1024;
    private static final int IMPORT_LIMIT = 4 * 1024 * 1024;

    private final AppConfig config;
    private final AuthService auth;
    private final ConversationStore conversations;
    private final OllamaClient ollama;
    private final JavaAssistant assistant;

    private Main(AppConfig config, Database database) throws IOException {
        this.config = config;
        auth = new AuthService(database, config);
        conversations = new ConversationStore(database);
        ollama = new OllamaClient(config.ollamaUrl, config.model, config.ollamaTimeoutSeconds, config.ollamaCpuOnly);
        assistant = new JavaAssistant(KnowledgeBase.load(), ollama);
    }

    public static void main(String[] args) throws IOException {
        AppConfig config = new AppConfig();
        Database database;
        try {
            database = new Database(config);
        } catch (SQLException error) {
            throw new IllegalStateException("无法连接或初始化 MySQL。请检查 database.url、账号权限和数据库是否已创建。"
                + " SQLState=" + error.getSQLState() + "，错误码=" + error.getErrorCode(), error);
        }
        new Main(config, database).start();
    }

    private void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(config.host, config.port), 0);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        server.setExecutor(executor);
        server.createContext("/api/", this::api);
        server.createContext("/", this::asset);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(1);
            executor.shutdownNow();
        }));
        server.start();
        System.out.println("Java 知识助手  http://" + config.host + ":" + server.getAddress().getPort()
            + "  模型 " + config.model + "  配置 " + (config.profile.isEmpty() ? "default" : config.profile));
    }

    private void api(HttpExchange exchange) throws IOException {
        try {
            verifyOrigin(exchange);
            String path = exchange.getRequestURI().getPath();
            switch (path) {
                case "/api/config":
                    requireMethod(exchange, "GET");
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("model", config.model);
                    details.put("modelReady", ollama.isReady());
                    details.put("registrationEnabled", config.registrationEnabled);
                    sendJson(exchange, 200, details);
                    break;
                case "/api/auth/me":
                    requireMethod(exchange, "GET");
                    sendJson(exchange, 200, auth.current(exchange));
                    break;
                case "/api/auth/register":
                    requireMethod(exchange, "POST");
                    sendJson(exchange, 201, auth.register(exchange, readJson(exchange, JSON_LIMIT)));
                    break;
                case "/api/auth/login":
                    requireMethod(exchange, "POST");
                    sendJson(exchange, 200, auth.login(exchange, readJson(exchange, JSON_LIMIT)));
                    break;
                case "/api/auth/logout":
                    requireMethod(exchange, "POST");
                    readJson(exchange, JSON_LIMIT);
                    if (exchange.getRequestHeaders().getFirst("X-Assistant-Account") != null) auth.current(exchange);
                    auth.logout(exchange);
                    sendJson(exchange, 200, Collections.emptyMap());
                    break;
                case "/api/conversations":
                    requireMethod(exchange, "GET");
                    sendJson(exchange, 200, conversations.list(auth.current(exchange).id));
                    break;
                case "/api/conversations/import":
                    requireMethod(exchange, "POST");
                    sendJson(exchange, 200, conversations.importLegacy(auth.current(exchange).id, readJson(exchange, IMPORT_LIMIT)));
                    break;
                case "/api/chat":
                    requireMethod(exchange, "POST");
                    long userId = auth.current(exchange).id;
                    chat(exchange, conversations.begin(userId, readJson(exchange, JSON_LIMIT)));
                    break;
                default:
                    if (path.matches("/api/conversations/[0-9a-f-]{36}")) {
                        requireMethod(exchange, "GET");
                        long ownerId = auth.current(exchange).id;
                        String id = ConversationStore.id(path.substring("/api/conversations/".length()));
                        sendJson(exchange, 200, conversations.detail(ownerId, id));
                    } else {
                        throw new ApiException(404, "接口不存在。");
                    }
                    break;
            }
        } catch (ApiException error) {
            sendError(exchange, error.status, error.getMessage());
        } catch (BodyTooLarge error) {
            sendError(exchange, 413, "请求内容过长。");
        } catch (JsonParseException | NumberFormatException error) {
            sendError(exchange, 400, "JSON 请求数据无效。");
        } catch (SQLException error) {
            logDatabaseError(error);
            sendError(exchange, 503, "MySQL 暂时无法处理请求，请查看启动窗口。");
        } finally {
            exchange.close();
        }
    }

    private void chat(HttpExchange exchange, ConversationStore.Started started) throws IOException {
        headers(exchange, "application/x-ndjson; charset=utf-8");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
        exchange.sendResponseHeaders(200, 0);
        StreamWriter stream = new StreamWriter(exchange.getResponseBody());
        stream.write("start", "conversation", started.conversation, "turn", started.turn);
        if (!started.created) {
            stream.write("done", "turn", started.turn, null, null);
            return;
        }

        JavaAssistant.Answer answer = assistant.answer(started.turn.question, started.conversation.type, started.context,
            content -> stream.write("delta", "content", content, null, null));
        try {
            stream.write("done", "turn", conversations.complete(started, answer), null, null);
        } catch (SQLException error) {
            logDatabaseError(error);
            stream.write("error", "message", "回答已生成，但写入 MySQL 失败。", "answer", answer);
        }
    }

    private void asset(HttpExchange exchange) throws IOException {
        try {
            verifyOrigin(exchange);
            requireMethod(exchange, "GET");
            String path = exchange.getRequestURI().getPath();
            String file;
            switch (path) {
                case "/":
                    file = "index.html";
                    break;
                case "/styles.css":
                case "/app.js":
                case "/conversation-store.js":
                    file = path.substring(1);
                    break;
                default:
                    throw new ApiException(404, "页面不存在。");
            }
            String type = path.endsWith(".css") ? "text/css" : path.endsWith(".js") ? "text/javascript" : "text/html";
            try (InputStream input = Main.class.getResourceAsStream("/web/" + file)) {
                if (input == null) throw new ApiException(500, "页面资源缺失。");
                exchange.getResponseHeaders().set("Content-Security-Policy",
                    "default-src 'self'; script-src 'self'; style-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
                send(exchange, 200, type + "; charset=utf-8", readBytes(input, 512 * 1024));
            }
        } catch (ApiException error) {
            sendError(exchange, error.status, error.getMessage());
        } finally {
            exchange.close();
        }
    }

    private void verifyOrigin(HttpExchange exchange) {
        String host = exchange.getRequestHeaders().getFirst("Host");
        int port = exchange.getLocalAddress().getPort();
        String suffix = port == 80 ? "" : ":" + port;
        boolean valid = config.origin == null
            ? ("127.0.0.1" + suffix).equalsIgnoreCase(host) || ("localhost" + suffix).equalsIgnoreCase(host)
            : config.origin.getAuthority().equalsIgnoreCase(host);
        if (!valid) throw new ApiException(403, "当前访问地址不在允许列表中。");
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        String expected = config.origin == null ? "http://" + host : config.origin.toString();
        if (origin != null && !expected.equalsIgnoreCase(origin)) throw new ApiException(403, "禁止跨站访问。");
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!method.equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", method);
            throw new ApiException(405, "该接口不支持这个请求方法。");
        }
    }

    private static JsonObject readJson(HttpExchange exchange, int limit) throws IOException {
        String type = exchange.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            throw new ApiException(415, "请使用 application/json。");
        }
        String body = new String(readBytes(exchange.getRequestBody(), limit), StandardCharsets.UTF_8);
        JsonElement value = GSON.fromJson(body, JsonElement.class);
        if (value == null || !value.isJsonObject()) throw new ApiException(400, "请提交 JSON 对象。");
        return value.getAsJsonObject();
    }

    private static void logDatabaseError(SQLException error) {
        System.err.println("MySQL 请求失败，SQLState=" + error.getSQLState() + "，错误码=" + error.getErrorCode());
    }

    private static void sendError(HttpExchange exchange, int code, String error) throws IOException {
        sendJson(exchange, code, Collections.singletonMap("error", error));
    }

    private static void sendJson(HttpExchange exchange, int code, Object value) throws IOException {
        send(exchange, code, "application/json; charset=utf-8", GSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void headers(HttpExchange exchange, String type) {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
    }

    private static void send(HttpExchange exchange, int code, String type, byte[] bytes) throws IOException {
        headers(exchange, type);
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new BodyTooLarge();
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static final class BodyTooLarge extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private static final class StreamWriter {
        private final OutputStream output;
        private boolean open = true;

        StreamWriter(OutputStream output) {
            this.output = output;
        }

        void write(String event, String key, Object value, String secondKey, Object secondValue) {
            if (!open) return;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", event);
            data.put(key, value);
            if (secondKey != null) data.put(secondKey, secondValue);
            try {
                output.write((GSON.toJson(data) + "\n").getBytes(StandardCharsets.UTF_8));
                output.flush();
            } catch (IOException error) {
                // Continue saving the answer if the browser closes during generation.
                open = false;
            }
        }
    }
}
