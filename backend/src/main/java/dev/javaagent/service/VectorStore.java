package dev.javaagent.service;

import com.google.gson.*;
import dev.javaagent.common.ApiException;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.AppConfig;
import dev.javaagent.model.KnowledgeItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class VectorStore {
    @Autowired
    private AppConfig config;
    @Value("${agent.rag.embedding-model}")
    private String model;
    @Value("${agent.rag.qdrant-url}")
    private String url;
    @Value("${agent.rag.qdrant-key}")
    private String key;
    @Value("${agent.rag.threshold}")
    private double threshold;

    public String model() {
        return model;
    }

    private String collection(String embeddingModel) {
        return "/collections/hui_" + UUID.nameUUIDFromBytes(embeddingModel.getBytes(StandardCharsets.UTF_8));
    }

    private JsonArray embed(List<String> texts) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("input", JsonSupport.GSON.toJsonTree(texts));
        if (config.ollamaCpuOnly()) {
            JsonObject options = new JsonObject();
            options.addProperty("num_gpu", 0);
            body.add("options", options);
        }
        JsonObject response = call(false, "POST", "/api/embed", body);
        JsonArray vectors = response.getAsJsonArray("embeddings");
        if (vectors == null || vectors.size() != texts.size()) throw new ApiException(502, "向量模型返回数量异常。");
        for (JsonElement vector : vectors) {
            if (!vector.isJsonArray() || vector.getAsJsonArray().size() == 0) throw new ApiException(502, "向量数据为空。");
        }
        return vectors;
    }

    // Complete all embedding calls before locking the document for publication.
    public JsonArray prepare(List<KnowledgeItem> chunks) {
        JsonArray points = new JsonArray();
        for (int start = 0; start < chunks.size(); start += 16) {
            List<String> batch = new ArrayList<>();
            for (KnowledgeItem chunk : chunks.subList(start, Math.min(start + 16, chunks.size()))) {
                batch.add("qa".equals(chunk.kind) ? chunk.title : chunk.content);
            }
            JsonArray vectors = embed(batch);
            for (int i = 0; i < batch.size(); i++) {
                KnowledgeItem chunk = chunks.get(start + i);
                JsonObject point = new JsonObject();
                point.addProperty("id", chunk.id);
                point.add("vector", vectors.get(i));
                point.add("payload", JsonSupport.GSON.toJsonTree(Collections.singletonMap("doc", chunk.documentId)));
                points.add(point);
            }
        }
        return points;
    }

    public void publish(JsonArray points) {
        String path = collection(model);
        if (call(true, "GET", path, null) == null) {
            JsonObject vectors = new JsonObject();
            vectors.addProperty("size", points.get(0).getAsJsonObject().getAsJsonArray("vector").size());
            vectors.addProperty("distance", "Cosine");
            JsonObject spec = new JsonObject();
            spec.add("vectors", vectors);
            call(true, "PUT", path, spec);
        }
        for (int start = 0; start < points.size(); start += 32) {
            JsonArray batch = new JsonArray();
            for (int i = start; i < Math.min(start + 32, points.size()); i++) batch.add(points.get(i));
            JsonObject data = new JsonObject();
            data.add("points", batch);
            call(true, "PUT", path + "/points?wait=true", data);
        }
    }

    public void remove(String embeddingModel, String doc) {
        if (embeddingModel == null) return;
        JsonObject body = new JsonObject();
        body.add("filter", filter(Collections.singletonList(doc)));
        call(true, "POST", collection(embeddingModel) + "/points/delete?wait=true", body);
    }

    public Map<String, Double> search(String query, List<String> documents) {
        JsonObject body = new JsonObject();
        body.add("query", embed(Collections.singletonList(query)).get(0));
        body.add("filter", filter(documents));
        body.addProperty("limit", 5);
        body.addProperty("score_threshold", threshold);
        JsonObject response = call(true, "POST", collection(model) + "/points/query", body);
        Map<String, Double> scores = new LinkedHashMap<>();
        for (JsonElement element : response.getAsJsonObject("result").getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            scores.put(point.get("id").getAsString(), point.get("score").getAsDouble());
        }
        return scores;
    }

    private JsonObject filter(List<String> documents) {
        JsonObject condition = new JsonObject();
        condition.addProperty("key", "doc");
        condition.add("match", JsonSupport.GSON.toJsonTree(Collections.singletonMap("any", documents)));
        JsonObject filter = new JsonObject();
        filter.add("must", JsonSupport.GSON.toJsonTree(Collections.singletonList(condition)));
        return filter;
    }

    private JsonObject call(boolean qdrant, String method, String path, JsonObject body) {
        String base = qdrant ? url : config.ollamaUrl().toString();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(base.replaceAll("/+$", "") + path).toURL().openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(qdrant ? 15000 : 120000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            if (qdrant && !key.isEmpty()) connection.setRequestProperty("api-key", key);
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            if (status == 404 && (method.equals("GET") || path.contains("/points/delete"))) return null;
            if (status == 409 && method.equals("PUT") && !path.contains("/points")) return null;
            if (status < 200 || status >= 300) throw new IOException();
            try (InputStream input = connection.getInputStream()) {
                String data = new String(JsonSupport.readBytes(input, 8 * 1024 * 1024), StandardCharsets.UTF_8);
                JsonObject parsed = JsonSupport.GSON.fromJson(data, JsonObject.class);
                if (parsed == null) throw new IOException();
                return parsed;
            }
        } catch (IOException | JsonParseException error) {
            throw new ApiException(502, qdrant ? "Qdrant 请求失败，请检查服务地址、版本及密钥。" :
                "无法生成向量，请检查 Ollama 和嵌入模型 " + model + "。");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
