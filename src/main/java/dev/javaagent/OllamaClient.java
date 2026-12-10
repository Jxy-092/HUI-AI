package dev.javaagent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.InputStream;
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

final class OllamaClient {
    private final String baseUrl;
    private final String model;
    private final int chatTimeoutMillis;
    private volatile boolean cpuOnly;

    OllamaClient(URI baseUrl, String model, int timeoutSeconds, boolean cpuOnly) {
        if (baseUrl.getHost() == null || baseUrl.getRawQuery() != null || baseUrl.getFragment() != null
                || baseUrl.getUserInfo() != null || !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))) {
            throw new IllegalArgumentException("OLLAMA_URL 必须是有效的 HTTP(S) 服务地址。");
        }
        if (timeoutSeconds <= 0 || timeoutSeconds > Integer.MAX_VALUE / 1000) {
            throw new IllegalArgumentException("OLLAMA_TIMEOUT_SECONDS 超出有效范围。");
        }
        this.baseUrl = baseUrl.toString().replaceAll("/+$", "");
        this.model = model;
        this.chatTimeoutMillis = timeoutSeconds * 1000;
        this.cpuOnly = cpuOnly;
    }

    boolean isReady() {
        try {
            JsonObject result = request("/api/tags", null, 1500);
            if (!result.has("models") || !result.get("models").isJsonArray()) {
                return false;
            }
            String expected = model.substring(model.lastIndexOf('/') + 1).contains(":") ? model : model + ":latest";
            for (JsonElement item : result.getAsJsonArray("models")) {
                if (item.isJsonObject() && expected.equals(JavaAssistant.string(item.getAsJsonObject(), "name"))) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    String chat(List<JavaAssistant.Message> messages) throws IOException {
        boolean useCpu = cpuOnly;
        try {
            return generate(messages, useCpu);
        } catch (OllamaHttpException error) {
            if (useCpu || error.status != 500
                    || !error.getMessage().toLowerCase(Locale.ROOT).contains("device kernel image is invalid")) {
                throw error;
            }
            System.err.println("Ollama CUDA 推理失败，正在尝试用 CPU 生成回答。");
            String answer = generate(messages, true);
            cpuOnly = true;
            return answer;
        }
    }

    private String generate(List<JavaAssistant.Message> messages, boolean useCpu) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", false);
        body.put("messages", messages);
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0.2);
        options.put("num_predict", 900);
        if (useCpu) {
            options.put("num_gpu", 0);
        }
        body.put("options", options);

        JsonObject result = request("/api/chat", Main.GSON.toJson(body), chatTimeoutMillis);
        JsonElement message = result.get("message");
        String content = message != null && message.isJsonObject()
                ? JavaAssistant.string(message.getAsJsonObject(), "content").trim() : "";
        if (content.isEmpty()) {
            throw new IOException("Ollama 返回了空回答。");
        }
        return content;
    }

    private JsonObject request(String path, String body, int timeout) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl + path).toURL().openConnection();
        try {
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(timeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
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
            if (status != 200) {
                throw new OllamaHttpException(status, errorDetail(connection));
            }
            try (InputStream input = connection.getInputStream()) {
                String json = new String(Main.readBytes(input, 1024 * 1024), StandardCharsets.UTF_8);
                JsonElement result = Main.GSON.fromJson(json, JsonElement.class);
                if (result == null || !result.isJsonObject()) {
                    throw new IOException("Ollama 返回了无法识别的响应。");
                }
                return result.getAsJsonObject();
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

    private String errorDetail(HttpURLConnection connection) {
        try (InputStream input = connection.getErrorStream()) {
            if (input == null) {
                return "";
            }
            byte[] bytes = Main.readBytes(input, 16 * 1024);
            JsonElement result = Main.GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), JsonElement.class);
            if (result == null || !result.isJsonObject()) {
                return "";
            }
            String message = JavaAssistant.string(result.getAsJsonObject(), "error").replaceAll("\\s+", " ").trim();
            return message.isEmpty() ? "" : "，" + message.substring(0, Math.min(message.length(), 360));
        } catch (IOException | JsonParseException ignored) {
            return "";
        }
    }

    private static final class OllamaHttpException extends IOException {
        private static final long serialVersionUID = 1L;
        final int status;

        OllamaHttpException(int status, String detail) {
            super("Ollama 返回 HTTP " + status + detail);
            this.status = status;
        }
    }
}
