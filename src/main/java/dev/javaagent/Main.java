package dev.javaagent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Main {
    static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final int MAX_REQUEST_BYTES = 128 * 1024;

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(environment("PORT", "8080"));
        String model = environment("OLLAMA_MODEL", "qwen2.5:3b");
        int timeoutSeconds = Integer.parseInt(environment("OLLAMA_TIMEOUT_SECONDS", "180"));
        boolean cpuOnly = Boolean.parseBoolean(environment("OLLAMA_CPU_ONLY", "false"));
        OllamaClient ollama = new OllamaClient(
            URI.create(environment("OLLAMA_URL", "http://127.0.0.1:11434")), model, timeoutSeconds, cpuOnly);
        JavaAssistant assistant = new JavaAssistant(KnowledgeBase.load(), ollama);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        server.setExecutor(executor);

        server.createContext("/api/config", exchange -> {
            try {
                if (!"/api/config".equals(exchange.getRequestURI().getPath())) {
                    sendError(exchange, 404, "页面不存在。");
                    return;
                }
                if (!requireMethod(exchange, "GET")) {
                    return;
                }
                Map<String, Object> config = new LinkedHashMap<>();
                config.put("model", model);
                config.put("modelReady", ollama.isReady());
                sendJson(exchange, 200, config);
            } finally {
                exchange.close();
            }
        });

        server.createContext("/api/chat", exchange -> {
            try {
                if (!"/api/chat".equals(exchange.getRequestURI().getPath())) {
                    sendError(exchange, 404, "页面不存在。");
                    return;
                }
                if (!requireMethod(exchange, "POST")) {
                    return;
                }
                String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                if (contentType == null || !"application/json".equalsIgnoreCase(contentType.split(";", 2)[0].trim())) {
                    sendError(exchange, 415, "请使用 application/json。");
                    return;
                }
                String body = new String(readBytes(exchange.getRequestBody(), MAX_REQUEST_BYTES), StandardCharsets.UTF_8);
                JsonElement request = GSON.fromJson(body, JsonElement.class);
                sendJson(exchange, 200, assistant.answer(request));
            } catch (BodyTooLarge error) {
                sendError(exchange, 413, "请求内容过长。");
            } catch (JsonParseException error) {
                sendError(exchange, 400, "请求体不是有效的 JSON。");
            } catch (IllegalArgumentException error) {
                sendError(exchange, 400, error.getMessage());
            } finally {
                exchange.close();
            }
        });

        Map<String, String> assets = new LinkedHashMap<>();
        assets.put("/", "index.html");
        assets.put("/styles.css", "styles.css");
        assets.put("/conversation-store.js", "conversation-store.js");
        assets.put("/app.js", "app.js");
        server.createContext("/", exchange -> {
            try {
                String path = exchange.getRequestURI().getPath();
                String file = assets.get(path);
                if (file == null) {
                    sendError(exchange, 404, "页面不存在。");
                    return;
                }
                if (!requireMethod(exchange, "GET")) {
                    return;
                }
                String type = path.endsWith(".css") ? "text/css" : path.endsWith(".js") ? "text/javascript" : "text/html";
                try (InputStream stream = Main.class.getResourceAsStream("/web/" + file)) {
                    if (stream == null) {
                        sendError(exchange, 500, "页面资源缺失。");
                        return;
                    }
                    exchange.getResponseHeaders().set("Content-Security-Policy",
                        "default-src 'self'; script-src 'self'; style-src 'self'; frame-ancestors 'none'; base-uri 'none'");
                    send(exchange, 200, type + "; charset=utf-8", readBytes(stream, 512 * 1024));
                }
            } finally {
                exchange.close();
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(1);
            executor.shutdownNow();
        }));
        server.start();
        System.out.println("Java 知识助手  http://127.0.0.1:" + server.getAddress().getPort() + "  模型 " + model);
    }

    private static boolean requireMethod(HttpExchange exchange, String method) throws IOException {
        if (method.equals(exchange.getRequestMethod())) {
            return true;
        }
        exchange.getResponseHeaders().set("Allow", method);
        sendError(exchange, 405, "该接口不支持这个请求方法。");
        return false;
    }

    private static void sendError(HttpExchange exchange, int code, String error) throws IOException {
        sendJson(exchange, code, Collections.singletonMap("error", error));
    }

    private static void sendJson(HttpExchange exchange, int code, Object value) throws IOException {
        send(exchange, code, "application/json; charset=utf-8", GSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int code, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) {
                throw new BodyTooLarge();
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static final class BodyTooLarge extends IOException {
        private static final long serialVersionUID = 1L;
    }
}
