package dev.javaagent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class OllamaClient {
    private final String baseUrl;
    private final String model;

    OllamaClient(URI baseUrl, String model) {
        if (baseUrl.getHost() == null || baseUrl.getRawQuery() != null || baseUrl.getFragment() != null
                || baseUrl.getUserInfo() != null || !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))) {
            throw new IllegalArgumentException("OLLAMA_URL 必须是有效的 HTTP(S) 服务地址。");
        }
        this.baseUrl = baseUrl.toString().replaceAll("/+$", "");
        this.model = model;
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
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", false);
        body.put("messages", messages);
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0.2);
        options.put("num_predict", 900);
        body.put("options", options);

        JsonObject result = request("/api/chat", Main.GSON.toJson(body), 90000);
        JsonElement message = result.get("message");
        String content = message != null && message.isJsonObject()
                ? JavaAssistant.string(message.getAsJsonObject(), "content").trim() : "";
        if (content.isEmpty()) {
            throw new IOException("Empty chat response");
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
            if (connection.getResponseCode() != 200) {
                throw new IOException("Ollama HTTP " + connection.getResponseCode());
            }
            try (InputStream input = connection.getInputStream()) {
                String json = new String(Main.readBytes(input, 1024 * 1024), StandardCharsets.UTF_8);
                JsonElement result = Main.GSON.fromJson(json, JsonElement.class);
                if (result == null || !result.isJsonObject()) {
                    throw new IOException("Unexpected Ollama response");
                }
                return result.getAsJsonObject();
            }
        } catch (JsonParseException error) {
            throw new IOException("Invalid Ollama JSON", error);
        } finally {
            connection.disconnect();
        }
    }
}
