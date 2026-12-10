package dev.javaagent.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class JsonSupport {
    public static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();

    private JsonSupport() {
    }

    public static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    public static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new BodyTooLarge();
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    public static final class BodyTooLarge extends IOException {
        private static final long serialVersionUID = 1L;
    }
}
