package dev.javaagent.service;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.javaagent.common.ApiException;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.mapper.AnswerMapper;
import dev.javaagent.mapper.ConversationMapper;
import dev.javaagent.model.AnswerFeedback;
import dev.javaagent.model.AnswerRevision;
import dev.javaagent.model.ChatAnswer;
import dev.javaagent.model.ChatMessage;
import dev.javaagent.model.Conversation;
import dev.javaagent.model.ConversationTurn;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ConversationService {
    @Autowired
    private ConversationMapper mapper;

    @Autowired
    private AnswerMapper answers;

    public List<Conversation> list(long userId) {
        return mapper.list(userId);
    }

    @Transactional(readOnly = true)
    public Detail detail(long userId, String id) {
        Detail detail = new Detail();
        detail.conversation = owned(userId, id, false);
        detail.turns = mapper.listTurns(id);
        Map<String, ConversationTurn> turns = new HashMap<>();
        Map<String, Map<Integer, AnswerFeedback>> feedback = new HashMap<>();
        for (AnswerFeedback item : answers.listFeedback(id)) {
            feedback.computeIfAbsent(item.turnId, ignored -> new HashMap<>()).put(item.version, item);
        }
        for (ConversationTurn turn : detail.turns) {
            turns.put(turn.id, turn);
            turn.feedback = feedback.getOrDefault(turn.id, Collections.emptyMap()).get(1);
        }
        for (AnswerRevision revision : answers.listRevisions(id)) {
            ConversationTurn turn = turns.get(revision.turnId);
            if (turn == null) continue;
            if (turn.revisions == null) turn.revisions = new ArrayList<>();
            revision.feedback = feedback.getOrDefault(turn.id, Collections.emptyMap()).get(revision.version);
            turn.revisions.add(revision);
        }
        return detail;
    }

    @Transactional(rollbackFor = Exception.class)
    public Started begin(long userId, JsonObject body) {
        String question = question(body);
        String mode = mode(body, "assistantType", "java");
        String requestedConversation = optionalId(body, "conversationId");
        String requestedTurn = optionalId(body, "requestId");
        String turnId = requestedTurn == null ? UUID.randomUUID().toString() : requestedTurn;
        String conversationId = requestedConversation == null ? turnId : requestedConversation;
        long now = System.currentTimeMillis();
        if (requestedConversation == null) {
            mapper.insertConversation(conversation(conversationId, mode, title(question), now, now), userId, null);
        }

        Started started = new Started();
        started.conversation = owned(userId, conversationId, true);
        if (!started.conversation.type.equals(mode)) throw new ApiException(400, "会话的助手类型与请求不一致。");

        ConversationTurn existing = mapper.findTurn(conversationId, turnId);
        if (existing != null) {
            if (!question.equals(existing.question)) throw new ApiException(409, "该请求标识已用于其他问题。");
            started.turn = existing;
            return started;
        }

        started.context = context(conversationId, null);
        started.turn = turn(turnId, question, null, now);
        started.created = true;
        mapper.insertTurn(conversationId, started.turn, false, false);
        mapper.touch(conversationId, now);
        return started;
    }

    @Transactional(rollbackFor = Exception.class)
    public Started beginRetry(long userId, String id, String turnId, JsonObject body) {
        String requestId = requiredId(body, "requestId");
        Started started = new Started();
        started.conversation = owned(userId, id, true);
        ConversationTurn original = mapper.findTurn(id, turnId);
        if (original == null) throw new ApiException(404, "这条问题不存在。");
        AnswerRevision existing = answers.findByRequest(id, turnId, requestId);
        if (existing != null) {
            started.turn = revisedTurn(original, existing.version, existing.reply, existing.time);
            return started;
        }
        int version = answers.lastVersion(id, turnId) + 1;
        long now = System.currentTimeMillis();
        started.context = context(id, original);
        started.turn = revisedTurn(original, version, null, now);
        started.created = true;
        answers.insertRevision(id, turnId, requestId, version, now);
        mapper.touch(id, now);
        return started;
    }

    public ConversationTurn complete(Started started, ChatAnswer reply) {
        ConversationTurn turn = started.turn;
        String id = started.conversation.id;
        int saved = turn.version == 1
            ? mapper.completeTurn(id, turn.id, reply, includeInContext(reply))
            : answers.completeRevision(id, turn.id, turn.version, reply, includeInContext(reply));
        if (saved != 1) {
            throw new IllegalStateException("待保存的对话消息不存在或已保存。");
        }
        return revisedTurn(turn, turn.version, reply, turn.time);
    }

    @Transactional(rollbackFor = Exception.class)
    public Conversation importLegacy(long userId, JsonObject body) {
        String legacyId = requiredId(body, "legacyId");
        String type = mode(body, "assistantType", "java");
        JsonElement raw = body.get("turns");
        if (raw == null || !raw.isJsonArray()) throw new ApiException(400, "旧对话需要包含消息数组。");
        JsonArray values = raw.getAsJsonArray();
        if (values.size() < 1 || values.size() > 25) throw new ApiException(400, "每批导入 1 到 25 条消息。");
        List<ConversationTurn> turns = new ArrayList<>();
        long first = Long.MAX_VALUE;
        long last = 0;
        for (JsonElement value : values) {
            if (!value.isJsonObject()) throw new ApiException(400, "旧消息格式无效。");
            JsonObject object = value.getAsJsonObject();
            long time = importedTime(object);
            turns.add(turn(requiredId(object, "id"), question(object), importedReply(object.get("reply")), time));
            first = Math.min(first, time);
            last = Math.max(last, time);
        }
        String name = JsonSupport.string(body, "title").trim();
        if (name.isEmpty()) name = turns.get(0).question;
        mapper.insertConversation(conversation(UUID.randomUUID().toString(), type, title(name), first, last), userId, legacyId);
        Conversation item = mapper.findLegacyForUpdate(userId, legacyId);
        if (item == null) throw new IllegalStateException("导入的对话不存在。");
        if (!type.equals(item.type)) throw new ApiException(409, "该旧会话已按其他助手类型导入。");
        for (ConversationTurn turn : turns) {
            mapper.insertTurn(item.id, turn, includeInContext(turn.reply), true);
        }
        mapper.touch(item.id, last);
        return item;
    }

    private Conversation owned(long userId, String id, boolean lock) {
        Conversation item = mapper.findOwned(userId, id, lock);
        if (item == null) throw new ApiException(404, "对话不存在。");
        return item;
    }

    private List<ChatMessage> context(String id, ConversationTurn before) {
        List<ConversationTurn> turns = mapper.recentSuccessfulTurns(id, before);
        Collections.reverse(turns);
        List<ChatMessage> context = new ArrayList<>();
        for (ConversationTurn turn : turns) {
            context.add(new ChatMessage("user", turn.question));
            context.add(new ChatMessage("assistant", turn.reply.answer.substring(0, Math.min(4000, turn.reply.answer.length()))));
        }
        return context;
    }

    private static boolean includeInContext(ChatAnswer answer) {
        return answer != null && !"unavailable".equals(answer.mode) && !"stopped".equals(answer.mode);
    }

    private static Conversation conversation(String id, String type, String title, long createdAt, long updatedAt) {
        Conversation item = new Conversation();
        item.id = id;
        item.type = type;
        item.title = title;
        item.createdAt = createdAt;
        item.updatedAt = updatedAt;
        return item;
    }

    private static ConversationTurn turn(String id, String question, ChatAnswer reply, long time) {
        ConversationTurn turn = new ConversationTurn();
        turn.id = id;
        turn.question = question;
        turn.reply = reply;
        turn.time = time;
        return turn;
    }

    private static ConversationTurn revisedTurn(ConversationTurn original, int version, ChatAnswer reply, long time) {
        ConversationTurn turn = turn(original.id, original.question, reply, time);
        turn.version = version;
        return turn;
    }

    private static String question(JsonObject object) {
        String question = JsonSupport.string(object, "question").trim();
        if (question.isEmpty() || question.length() > 2000) throw new ApiException(400, "请输入 1–2000 个字符的问题。");
        return question;
    }

    private static String title(String question) {
        String line = question.replaceAll("\\s+", " ").trim();
        return line.substring(0, line.offsetByCodePoints(0, Math.min(160, line.codePointCount(0, line.length()))));
    }

    private static String requiredId(JsonObject object, String key) {
        JsonElement field = object.get(key);
        if (field == null || field.isJsonNull()) throw new ApiException(400, "缺少 " + key + "。");
        return id(JsonSupport.string(object, key));
    }

    private static String optionalId(JsonObject object, String key) {
        JsonElement field = object.get(key);
        return field == null || field.isJsonNull() ? null : id(JsonSupport.string(object, key));
    }

    public static String id(String value) {
        if (!value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new ApiException(400, "会话或消息编号格式无效。");
        }
        return value;
    }

    private static String mode(JsonObject object, String key, String defaultValue) {
        JsonElement field = object.get(key);
        String mode = field == null || field.isJsonNull() ? defaultValue : JsonSupport.string(object, key);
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

    private static ChatAnswer importedReply(JsonElement value) {
        if (value == null || value.isJsonNull()) return null;
        if (!value.isJsonObject()) throw new ApiException(400, "旧消息回复格式无效。");
        JsonObject object = value.getAsJsonObject();
        String answer = JsonSupport.string(object, "content");
        if (answer.isEmpty() || answer.length() > 1024 * 1024) throw new ApiException(400, "旧消息回复长度无效。");
        List<ChatAnswer.Source> sources = new ArrayList<>();
        JsonElement references = object.get("sources");
        if (references != null && references.isJsonArray()) {
            for (JsonElement reference : references.getAsJsonArray()) {
                if (sources.size() >= 10) break;
                if (!reference.isJsonObject()) continue;
                String title = JsonSupport.string(reference.getAsJsonObject(), "title");
                String url = JsonSupport.string(reference.getAsJsonObject(), "url");
                if (title.length() <= 200 && url.length() <= 2048 && url.startsWith("https://")) {
                    sources.add(new ChatAnswer.Source(title, url));
                }
            }
        }
        String diagnostic = JsonSupport.string(object, "modelError");
        JsonElement include = object.get("includeInContext");
        boolean success = include != null && include.isJsonPrimitive() && include.getAsJsonPrimitive().isBoolean()
            && include.getAsBoolean() && "assistant".equals(JsonSupport.string(object, "role"));
        String mode = !success ? "unavailable" : "内置知识条目".equals(JsonSupport.string(object, "label")) ? "knowledge" : "model";
        return new ChatAnswer(answer, mode, sources, diagnostic.isEmpty() ? null
            : diagnostic.substring(0, Math.min(1000, diagnostic.length())));
    }

    public static final class Detail {
        public Conversation conversation;
        public List<ConversationTurn> turns;
    }

    public static final class Started {
        public Conversation conversation;
        public ConversationTurn turn;
        public List<ChatMessage> context;
        public boolean created;
    }
}
