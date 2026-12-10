package dev.javaagent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

final class ConversationStore {
    private static final String COLUMNS = "id,assistant_type,title,created_at,updated_at";
    private final Database database;

    ConversationStore(Database database) {
        this.database = database;
    }

    List<Conversation> list(long userId) throws SQLException {
        List<Conversation> items = new ArrayList<>();
        try (Connection connection = database.connect(); PreparedStatement statement = connection.prepareStatement(
            "SELECT " + COLUMNS + " FROM agent_conversation WHERE user_id=? ORDER BY updated_at DESC,id DESC")) {
            statement.setLong(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) items.add(conversation(rows));
            }
        }
        return items;
    }

    Detail detail(long userId, String id) throws SQLException {
        try (Connection connection = database.connect()) {
            Conversation conversation = owned(connection, userId, id, false);
            List<Turn> turns = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id,question,reply,created_at FROM agent_turn WHERE conversation_id=? ORDER BY created_at,id")) {
                statement.setString(1, id);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) turns.add(turn(rows));
                }
            }
            return new Detail(conversation, turns);
        }
    }

    Started begin(long userId, JsonObject body) throws SQLException {
        String question = question(body);
        String mode = mode(body, "assistantType", "java");
        String requestedConversation = optionalId(body, "conversationId");
        String requestedTurn = optionalId(body, "requestId");
        String turnId = requestedTurn == null ? UUID.randomUUID().toString() : requestedTurn;
        String conversationId = requestedConversation == null ? turnId : requestedConversation;
        long now = System.currentTimeMillis();
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                if (requestedConversation == null) {
                    insertConversation(connection, conversationId, userId, mode, title(question), now, now, null);
                }
                Conversation item = owned(connection, userId, conversationId, true);
                if (!item.type.equals(mode)) throw new ApiException(400, "会话的助手类型与请求不一致。");
                try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id,question,reply,created_at FROM agent_turn WHERE conversation_id=? AND id=?")) {
                    statement.setString(1, conversationId);
                    statement.setString(2, turnId);
                    try (ResultSet row = statement.executeQuery()) {
                        if (row.next()) {
                            Turn existing = turn(row);
                            if (!question.equals(existing.question)) throw new ApiException(409, "该请求标识已用于其他问题。");
                            connection.commit();
                            return new Started(item, existing, Collections.emptyList(), false);
                        }
                    }
                }

                List<JavaAssistant.Message> context = context(connection, conversationId);
                Turn pending = new Turn(turnId, question, null, now);
                insertTurn(connection, conversationId, pending, false);
                touch(connection, conversationId, now);
                connection.commit();
                return new Started(item, pending, context, true);
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    Turn complete(Started started, JavaAssistant.Answer reply) throws SQLException {
        try (Connection connection = database.connect(); PreparedStatement statement = connection.prepareStatement(
            "UPDATE agent_turn SET reply=?,include_in_context=? WHERE conversation_id=? AND id=?")) {
            statement.setString(1, Main.GSON.toJson(reply));
            statement.setBoolean(2, !"unavailable".equals(reply.mode));
            statement.setString(3, started.conversation.id);
            statement.setString(4, started.turn.id);
            if (statement.executeUpdate() != 1) throw new SQLException("Conversation message no longer exists.");
        }
        return new Turn(started.turn.id, started.turn.question, reply, started.turn.time);
    }

    Conversation importLegacy(long userId, JsonObject body) throws SQLException {
        String legacyId = requiredId(body, "legacyId");
        String type = mode(body, "assistantType", "java");
        JsonElement raw = body.get("turns");
        if (raw == null || !raw.isJsonArray()) throw new ApiException(400, "旧对话需要包含消息数组。");
        JsonArray values = raw.getAsJsonArray();
        if (values.size() < 1 || values.size() > 25) throw new ApiException(400, "每批导入 1 到 25 条消息。");
        List<Turn> turns = new ArrayList<>();
        long first = Long.MAX_VALUE;
        long last = 0;
        for (JsonElement value : values) {
            if (!value.isJsonObject()) throw new ApiException(400, "旧消息格式无效。");
            JsonObject object = value.getAsJsonObject();
            long time = importedTime(object);
            turns.add(new Turn(requiredId(object, "id"), question(object), importedReply(object.get("reply")), time));
            first = Math.min(first, time);
            last = Math.max(last, time);
        }
        String name = JavaAssistant.string(body, "title").trim();
        if (name.isEmpty()) name = turns.get(0).question;
        try (Connection connection = database.connect()) {
            connection.setAutoCommit(false);
            try {
                String id = UUID.randomUUID().toString();
                insertConversation(connection, id, userId, type, title(name), first, last, legacyId);
                Conversation item;
                try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM agent_conversation WHERE user_id=? AND legacy_id=? FOR UPDATE")) {
                    statement.setLong(1, userId);
                    statement.setString(2, legacyId);
                    try (ResultSet row = statement.executeQuery()) {
                        if (!row.next()) throw new SQLException("Legacy conversation missing");
                        item = conversation(row);
                    }
                }
                if (!type.equals(item.type)) throw new ApiException(409, "该旧会话已按其他助手类型导入。");
                for (Turn turn : turns) {
                    insertTurn(connection, item.id, turn, true);
                }
                touch(connection, item.id, last);
                connection.commit();
                return item;
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    private Conversation owned(Connection connection, long userId, String id, boolean lock) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT " + COLUMNS + " FROM agent_conversation WHERE user_id=? AND id=?" + (lock ? " FOR UPDATE" : ""))) {
            statement.setLong(1, userId);
            statement.setString(2, id);
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) return conversation(row);
            }
        }
        throw new ApiException(404, "对话不存在。");
    }

    private List<JavaAssistant.Message> context(Connection connection, String id) throws SQLException {
        List<Turn> turns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT id,question,reply,created_at FROM agent_turn WHERE conversation_id=? "
                + "AND include_in_context=1 ORDER BY created_at DESC,id DESC LIMIT 4")) {
            statement.setString(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) turns.add(turn(rows));
            }
        }
        Collections.reverse(turns);
        List<JavaAssistant.Message> result = new ArrayList<>();
        for (Turn turn : turns) {
            result.add(new JavaAssistant.Message("user", turn.question));
            result.add(new JavaAssistant.Message("assistant", turn.reply.answer.substring(0, Math.min(4000, turn.reply.answer.length()))));
        }
        return result;
    }

    private void insertConversation(Connection connection, String id, long userId, String type, String title,
                                    long first, long last, String legacyId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "INSERT INTO agent_conversation(id,user_id,assistant_type,title,created_at,updated_at,legacy_id) "
                + "VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id")) {
            statement.setString(1, id);
            statement.setLong(2, userId);
            statement.setString(3, type);
            statement.setString(4, title);
            statement.setLong(5, first);
            statement.setLong(6, last);
            statement.setString(7, legacyId);
            statement.executeUpdate();
        }
    }

    private void insertTurn(Connection connection, String id, Turn turn, boolean importing) throws SQLException {
        String sql = "INSERT INTO agent_turn(conversation_id,id,question,reply,include_in_context,created_at) VALUES(?,?,?,?,?,?)";
        if (importing) {
            sql += " ON DUPLICATE KEY UPDATE include_in_context=CASE WHEN reply IS NULL THEN VALUES(include_in_context) ELSE include_in_context END,"
                + "reply=COALESCE(reply,VALUES(reply))";
        }
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            statement.setString(2, turn.id);
            statement.setString(3, turn.question);
            statement.setString(4, turn.reply == null ? null : Main.GSON.toJson(turn.reply));
            statement.setBoolean(5, turn.reply != null && !"unavailable".equals(turn.reply.mode));
            statement.setLong(6, turn.time);
            statement.executeUpdate();
        }
    }

    private void touch(Connection connection, String id, long time) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "UPDATE agent_conversation SET updated_at=GREATEST(updated_at,?) WHERE id=?")) {
            statement.setLong(1, time);
            statement.setString(2, id);
            statement.executeUpdate();
        }
    }

    private static Conversation conversation(ResultSet row) throws SQLException {
        return new Conversation(row.getString("id"), row.getString("assistant_type"), row.getString("title"),
            row.getLong("created_at"), row.getLong("updated_at"));
    }

    private static Turn turn(ResultSet row) throws SQLException {
        JavaAssistant.Answer answer = Main.GSON.fromJson(row.getString("reply"), JavaAssistant.Answer.class);
        return new Turn(row.getString("id"), row.getString("question"), answer, row.getLong("created_at"));
    }

    private static String question(JsonObject object) {
        String question = JavaAssistant.string(object, "question").trim();
        if (question.isEmpty() || question.length() > 2000) throw new ApiException(400, "请输入 1–2000 个字符的问题。");
        return question;
    }

    private static String title(String question) {
        String line = question.replaceAll("\\s+", " ").trim();
        return line.substring(0, line.offsetByCodePoints(0, Math.min(160, line.codePointCount(0, line.length()))));
    }

    static String requiredId(JsonObject object, String key) {
        JsonElement field = object.get(key);
        if (field == null || field.isJsonNull()) throw new ApiException(400, "缺少 " + key + "。");
        return id(JavaAssistant.string(object, key));
    }

    private static String optionalId(JsonObject object, String key) {
        JsonElement field = object.get(key);
        return field == null || field.isJsonNull() ? null : id(JavaAssistant.string(object, key));
    }

    static String id(String value) {
        if (!value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new ApiException(400, "会话或消息编号格式无效。");
        }
        return value;
    }

    private static String mode(JsonObject object, String key, String defaultValue) {
        JsonElement field = object.get(key);
        String mode = field == null || field.isJsonNull() ? defaultValue : JavaAssistant.string(object, key);
        if (!"java".equals(mode) && !"general".equals(mode)) throw new ApiException(400, "助手类型需要是 java 或 general。");
        return mode;
    }

    private static long importedTime(JsonObject object) {
        JsonElement field = object.get("time");
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber()) {
            throw new ApiException(400, "旧消息时间无效。");
        }
        long time = field.getAsLong();
        if (time < 0 || time > 253402300799999L) throw new ApiException(400, "旧消息时间超出范围。");
        return time;
    }

    private static JavaAssistant.Answer importedReply(JsonElement value) {
        if (value == null || value.isJsonNull()) return null;
        if (!value.isJsonObject()) throw new ApiException(400, "旧消息回复格式无效。");
        JsonObject object = value.getAsJsonObject();
        String answer = JavaAssistant.string(object, "content");
        if (answer.isEmpty() || answer.length() > 1024 * 1024) throw new ApiException(400, "旧消息回复长度无效。");
        List<JavaAssistant.Source> sources = new ArrayList<>();
        JsonElement references = object.get("sources");
        if (references != null && references.isJsonArray()) {
            for (JsonElement reference : references.getAsJsonArray()) {
                if (sources.size() >= 10) break;
                if (!reference.isJsonObject()) continue;
                String title = JavaAssistant.string(reference.getAsJsonObject(), "title");
                String url = JavaAssistant.string(reference.getAsJsonObject(), "url");
                if (title.length() <= 200 && url.length() <= 2048 && url.startsWith("https://")) {
                    sources.add(new JavaAssistant.Source(title, url));
                }
            }
        }
        String diagnostic = JavaAssistant.string(object, "modelError");
        JsonElement include = object.get("includeInContext");
        boolean success = include != null && include.isJsonPrimitive() && include.getAsJsonPrimitive().isBoolean()
            && include.getAsBoolean() && "assistant".equals(JavaAssistant.string(object, "role"));
        String mode = !success ? "unavailable" : "内置知识条目".equals(JavaAssistant.string(object, "label")) ? "knowledge" : "model";
        return new JavaAssistant.Answer(answer, mode, sources, diagnostic.isEmpty() ? null
            : diagnostic.substring(0, Math.min(1000, diagnostic.length())));
    }

    static final class Conversation {
        final String id;
        final String type;
        final String title;
        final long createdAt;
        final long updatedAt;

        Conversation(String id, String type, String title, long createdAt, long updatedAt) {
            this.id = id;
            this.type = type;
            this.title = title;
            this.createdAt = createdAt;
            this.updatedAt = updatedAt;
        }
    }

    static final class Turn {
        final String id;
        final String question;
        final JavaAssistant.Answer reply;
        final long time;

        Turn(String id, String question, JavaAssistant.Answer reply, long time) {
            this.id = id;
            this.question = question;
            this.reply = reply;
            this.time = time;
        }
    }

    static final class Detail {
        final Conversation conversation;
        final List<Turn> turns;

        Detail(Conversation conversation, List<Turn> turns) {
            this.conversation = conversation;
            this.turns = turns;
        }
    }

    static final class Started {
        final Conversation conversation;
        final Turn turn;
        final List<JavaAssistant.Message> context;
        final boolean created;

        Started(Conversation conversation, Turn turn, List<JavaAssistant.Message> context, boolean created) {
            this.conversation = conversation;
            this.turn = turn;
            this.context = context;
            this.created = created;
        }
    }
}
