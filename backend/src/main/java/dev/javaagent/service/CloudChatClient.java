package dev.javaagent.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.AppConfig;
import dev.javaagent.model.ChatMessage;
import org.springframework.beans.factory.annotation.Autowired;

import javax.annotation.PostConstruct;
import javax.net.ssl.SSLException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class CloudChatClient implements ChatModel {
    private static final int MAX_ANSWER_LENGTH = 512 * 1024;
    private static final int MAX_OUTPUT_TOKENS = 4096;

    @Autowired
    private AppConfig config;

    private String provider;
    private String label;
    private URI endpoint;
    private String model;
    private String apiKey;
    private int readTimeoutMillis;

    @PostConstruct
    void initialize() {
        provider = config.modelProvider();
        label = "openai".equals(provider) ? "OpenAI" : "deepseek".equals(provider) ? "DeepSeek" : "兼容接口";
        endpoint = chatEndpoint(config.cloudProperty("base-url"));
        model = config.model();
        apiKey = config.cloudProperty("api-key");
        readTimeoutMillis = config.cloudTimeoutSeconds() * 1000;
    }

    @Override
    public boolean isReady() {
        return endpoint != null && !model.isEmpty() && !apiKey.isEmpty()
            && apiKey.chars().allMatch(character -> character > 32 && character < 127);
    }

    @Override
    public String chat(List<ChatMessage> messages, Consumer<String> delta, Generation generation) throws IOException {
        if (!isReady()) {
            String prefix = provider.toUpperCase(Locale.ROOT);
            throw new IOException(label + " 配置不完整。请检查 " + prefix + "_BASE_URL、" + prefix + "_MODEL 和 " + prefix + "_API_KEY。");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("stream", true);
        if ("openai".equals(provider)) {
            body.put("max_completion_tokens", MAX_OUTPUT_TOKENS);
        } else if ("deepseek".equals(provider)) {
            body.put("max_tokens", MAX_OUTPUT_TOKENS);
            body.put("thinking", Collections.singletonMap("type", "disabled"));
        }
        byte[] request = JsonSupport.GSON.toJson(body).getBytes(StandardCharsets.UTF_8);

        HttpURLConnection connection = (HttpURLConnection) endpoint.toURL().openConnection();
        try {
            generation.attach(connection);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(readTimeoutMillis);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "text/event-stream");
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request);
            }
            int status = connection.getResponseCode();
            if (status != 200) throw responseError(status);
            String contentType = connection.getContentType();
            if (contentType == null || !"text/event-stream".equalsIgnoreCase(contentType.split(";", 2)[0].trim())) {
                throw new IOException(label + " 返回了非 SSE 响应。请检查 API 地址和模型是否支持流式对话。");
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                return readStream(reader, delta);
            }
        } catch (SocketTimeoutException error) {
            throw new IOException(label + " 响应超时。请检查网络，或调整 CLOUD_MODEL_TIMEOUT_SECONDS。", error);
        } catch (ConnectException | UnknownHostException | SSLException error) {
            throw new IOException("无法连接到 " + label + "。请检查后端网络和 HTTPS 配置。", error);
        } catch (JsonParseException error) {
            throw new IOException(label + " 返回了无法解析的流式数据。", error);
        } finally {
            connection.disconnect();
        }
    }

    private String readStream(BufferedReader reader, Consumer<String> delta) throws IOException {
        StringBuilder answer = new StringBuilder();
        StringBuilder event = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith("data:")) {
                if (event.length() + line.length() > MAX_ANSWER_LENGTH) {
                    throw new IOException(label + " 返回的单段流式数据过长。");
                }
                if (event.length() > 0) event.append('\n');
                event.append(line.substring(5));
            } else if (line.isEmpty() && event.length() > 0) {
                String data = event.toString().trim();
                event.setLength(0);
                if ("[DONE]".equals(data)) {
                    if (answer.toString().trim().isEmpty()) throw new IOException(label + " 返回了空回答。");
                    return answer.toString();
                }
                if (data.isEmpty()) continue;
                String piece = answerDelta(JsonSupport.GSON.fromJson(data, JsonObject.class));
                if (answer.length() + piece.length() > MAX_ANSWER_LENGTH) {
                    throw new IOException(label + " 回答超过长度限制。");
                }
                if (!piece.isEmpty()) {
                    answer.append(piece);
                    delta.accept(piece);
                }
            }
        }
        throw new IOException(label + " 连接在回答生成完成前关闭。");
    }

    private String answerDelta(JsonObject chunk) throws IOException {
        if (chunk == null) throw new IOException(label + " 返回了空的流式数据。");
        JsonElement error = chunk.get("error");
        if (error != null && !error.isJsonNull()) throw new IOException(label + " 在生成期间返回错误。");
        JsonElement choices = chunk.get("choices");
        if (choices == null || !choices.isJsonArray()) return "";
        JsonArray list = choices.getAsJsonArray();
        if (list.size() == 0 || !list.get(0).isJsonObject()) return "";
        JsonElement delta = list.get(0).getAsJsonObject().get("delta");
        if (delta == null || !delta.isJsonObject()) return "";
        JsonElement content = delta.getAsJsonObject().get("content");
        return content != null && content.isJsonPrimitive() && content.getAsJsonPrimitive().isString() ? content.getAsString() : "";
    }

    private IOException responseError(int status) {
        String hint;
        switch (status) {
            case 400: hint = "请检查模型是否支持 Chat Completions 流式调用。"; break;
            case 401:
            case 403: hint = "请检查 API Key 和模型访问权限。"; break;
            case 402: hint = "请检查 API 账户余额。"; break;
            case 404: hint = "请检查 API 地址和模型名称。"; break;
            case 429: hint = "请检查 API 调用频率和账户额度。"; break;
            default: hint = "请检查服务状态和 API 配置。";
        }
        return new IOException(label + " 请求失败（HTTP " + status + "）。" + hint);
    }

    private static URI chatEndpoint(String baseUrl) {
        try {
            URI base = URI.create(baseUrl);
            if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getRawUserInfo() != null
                    || base.getRawQuery() != null || base.getRawFragment() != null) return null;
            return URI.create(base.toString().replaceAll("/+$", "") + "/chat/completions");
        } catch (IllegalArgumentException error) {
            return null;
        }
    }
}
