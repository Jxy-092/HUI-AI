package dev.javaagent.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.javaagent.common.ApiException;
import dev.javaagent.common.JsonSupport;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class ApiBodies {
    static final int STANDARD_LIMIT = 128 * 1024;
    static final int IMPORT_LIMIT = 4 * 1024 * 1024;

    private ApiBodies() {
    }

    static JsonObject read(HttpServletRequest request, int limit) throws IOException {
        String type = request.getContentType();
        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            throw new ApiException(415, "请使用 application/json。");
        }
        String body = new String(JsonSupport.readBytes(request.getInputStream(), limit), StandardCharsets.UTF_8);
        JsonElement value = JsonSupport.GSON.fromJson(body, JsonElement.class);
        if (value == null || !value.isJsonObject()) throw new ApiException(400, "请提交 JSON 对象。");
        return value.getAsJsonObject();
    }
}
