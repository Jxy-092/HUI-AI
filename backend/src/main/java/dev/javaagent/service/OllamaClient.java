package dev.javaagent.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.AppConfig;
import dev.javaagent.model.ChatMessage;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import javax.annotation.PostConstruct;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class OllamaClient implements ChatModel {
    private static final int MAX_ANSWER_LENGTH = 512 * 1024;
    @Autowired
    private AppConfig config;

    private String baseUrl;
    private String model;
    private int chatTimeoutMillis;
    private volatile boolean cpuOnly;

    @PostConstruct
    void initialize() {
        URI baseUrl = config.ollamaUrl();
        if (baseUrl.getHost() == null || baseUrl.getRawQuery() != null || baseUrl.getFragment() != null
                || baseUrl.getUserInfo() != null || !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))) {
            throw new IllegalArgumentException("OLLAMA_URL 必须是有效的 HTTP(S) 服务地址。");
        }
        this.baseUrl = baseUrl.toString().replaceAll("/+$", "");
        this.model = config.model();
        this.chatTimeoutMillis = config.ollamaTimeoutSeconds() * 1000;
        this.cpuOnly = config.ollamaCpuOnly();
    }

    @Override
    public boolean isReady() {
        try {
            JsonObject result = exchange(null, "/api/tags", null, 1500, "application/json",
                input -> readObject(new String(JsonSupport.readBytes(input, 1024 * 1024), StandardCharsets.UTF_8)));
            if (!result.has("models") || !result.get("models").isJsonArray()) return false;
            String expected = model.substring(model.lastIndexOf('/') + 1).contains(":") ? model : model + ":latest";
            for (JsonElement item : result.getAsJsonArray("models")) {
                if (item.isJsonObject() && expected.equals(JsonSupport.string(item.getAsJsonObject(), "name"))) return true;
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    @Override
    public String chat(List<ChatMessage> messages, Consumer<String> delta, Generation generation) throws IOException {
        boolean useCpu = cpuOnly;
        StringBuilder text = new StringBuilder();
        try {
            generate(generation, messages, useCpu, delta, text);
        } catch (OllamaHttpException error) {
            if (useCpu || text.length() > 0 || error.status != 500
                    || !error.getMessage().toLowerCase(Locale.ROOT).contains("device kernel image is invalid")) throw error;
            LoggerFactory.getLogger("agent.model").warn("Ollama CUDA 推理失败，正在尝试用 CPU 生成回答。");
            generate(generation, messages, true, delta, text);
            cpuOnly = true;
        }
        return text.toString();
    }

    private void generate(Generation generation, List<ChatMessage> messages, boolean useCpu, Consumer<String> delta, StringBuilder text)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", true);
        body.put("messages", messages);
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0.2);
        options.put("num_predict", 900);
        if (useCpu) options.put("num_gpu", 0);
        body.put("options", options);

        exchange(generation, "/api/chat", JsonSupport.GSON.toJson(body), chatTimeoutMillis, "application/x-ndjson", input -> {
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                JsonObject json = readObject(line);
                String error = JsonSupport.string(json, "error");
                if (!error.isEmpty()) throw new OllamaHttpException(500, detail(error));
                JsonElement message = json.get("message");
                String piece = message != null && message.isJsonObject()
                    ? JsonSupport.string(message.getAsJsonObject(), "content") : "";
                if (!piece.isEmpty()) {
                    if (text.length() + piece.length() > MAX_ANSWER_LENGTH) throw new IOException("Ollama 回答超过长度限制。");
                    text.append(piece);
                    delta.accept(piece);
                }
                JsonElement done = json.get("done");
                if (done != null && done.isJsonPrimitive() && done.getAsBoolean()) {
                    if (text.toString().trim().isEmpty()) throw new IOException("Ollama 返回了空回答。");
                    return null;
                }
            }
            throw new IOException("Ollama 连接在回答生成完成前关闭。");
        });
    }

    private <T> T exchange(Generation generation, String path, String body, int timeout, String accept, ResponseReader<T> reader) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl + path).toURL().openConnection();
        try {
            if (generation != null) generation.attach(connection);
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(timeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", accept);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int status = connection.getResponseCode();
            if (status != 200) throw new OllamaHttpException(status, errorDetail(connection));
            try (InputStream input = connection.getInputStream()) {
                return reader.read(input);
            }
        } catch (ConnectException error) {
            throw new IOException("无法连接到 Ollama，请检查 Ollama 是否已启动。", error);
        } catch (SocketTimeoutException error) {
            throw new IOException("请求 Ollama 超时。首次加载较慢时，可调大 OLLAMA_TIMEOUT_SECONDS 后重试。", error);
        } catch (JsonParseException error) {
            throw new IOException("Ollama 返回的内容无法解析为 JSON。", error);
        } finally {
            connection.disconnect();
        }
    }

    private static JsonObject readObject(String json) throws IOException {
        JsonElement result = JsonSupport.GSON.fromJson(json, JsonElement.class);
        if (result == null || !result.isJsonObject()) throw new IOException("Ollama 返回了无法识别的响应。");
        return result.getAsJsonObject();
    }

    private static String errorDetail(HttpURLConnection connection) {
        try (InputStream input = connection.getErrorStream()) {
            if (input == null) return "";
            byte[] bytes = JsonSupport.readBytes(input, 16 * 1024);
            return detail(JsonSupport.string(readObject(new String(bytes, StandardCharsets.UTF_8)), "error"));
        } catch (IOException | JsonParseException ignored) {
            return "";
        }
    }

    private static String detail(String raw) {
        String message = raw.replaceAll("\\s+", " ").trim();
        return message.isEmpty() ? "" : "，" + message.substring(0, Math.min(message.length(), 360));
    }

    private interface ResponseReader<T> {
        T read(InputStream input) throws IOException;
    }

    private static final class OllamaHttpException extends IOException {
        private static final long serialVersionUID = 1L;
        final int status;

        OllamaHttpException(int status, String detail) {
            super("Ollama 返回错误 " + status + detail);
            this.status = status;
        }
    }
}
