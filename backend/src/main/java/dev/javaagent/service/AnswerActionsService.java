package dev.javaagent.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.javaagent.common.ApiException;
import dev.javaagent.mapper.AnswerMapper;
import dev.javaagent.mapper.ConversationMapper;
import dev.javaagent.model.AnswerFeedback;
import dev.javaagent.model.AnswerRevision;
import dev.javaagent.model.ChatAnswer;
import dev.javaagent.model.ConversationTurn;
import dev.javaagent.model.SharedAnswer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.stream.Collectors;

@Service
public class AnswerActionsService {
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private ConversationMapper conversations;

    @Autowired
    private AnswerMapper answers;

    @Transactional(rollbackFor = Exception.class)
    public AnswerFeedback feedback(long userId, String id, String turnId, int version, JsonObject body) {
        requireAnswer(userId, id, turnId, version, true);
        AnswerFeedback feedback = answers.findFeedback(id, turnId, version);
        if (feedback == null) feedback = new AnswerFeedback();
        feedback.rating = body.has("rating") ? rating(body.get("rating")) : feedback.rating;
        feedback.note = body.has("note") ? note(body.get("note")) : feedback.note == null ? "" : feedback.note;
        if (!body.has("rating") && !body.has("note")) throw new ApiException(400, "请提交评价或反馈说明。");
        answers.saveFeedback(id, turnId, version, feedback.rating, feedback.note);
        return feedback;
    }

    public String shareToken(long userId, String id, String turnId, int version) {
        requireAnswer(userId, id, turnId, version, false);
        return answers.findShareToken(id, turnId, version);
    }

    @Transactional(rollbackFor = Exception.class)
    public String share(long userId, String id, String turnId, int version) {
        ChatAnswer reply = requireAnswer(userId, id, turnId, version, true);
        if ("unavailable".equals(reply.mode) || reply.answer == null || reply.answer.trim().isEmpty()) {
            throw new ApiException(400, "这条回答尚未完成，请重新生成后再分享。");
        }
        String token = answers.findShareToken(id, turnId, version);
        if (token == null) {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            answers.insertShare(id, turnId, version, token);
        }
        return token;
    }

    @Transactional(rollbackFor = Exception.class)
    public void revoke(long userId, String id, String turnId, int version) {
        requireAnswer(userId, id, turnId, version, true);
        answers.deleteShare(id, turnId, version);
    }

    public SharedAnswer shared(String token) {
        SharedAnswer shared = token.matches("[A-Za-z0-9_-]{43}") ? answers.findSharedAnswer(token) : null;
        if (shared == null || shared.reply == null) throw new ApiException(404, "链接已撤销或不存在。");
        ChatAnswer reply = shared.reply;
        shared.reply = new ChatAnswer(reply.answer, reply.mode, reply.sources == null ? null :
            reply.sources.stream().filter(source -> source.url != null).collect(Collectors.toList()), null);
        return shared;
    }

    private ChatAnswer requireAnswer(long userId, String id, String turnId, int version, boolean lock) {
        if (conversations.findOwned(userId, id, lock) == null || version < 1) {
            throw new ApiException(404, "回答不存在。");
        }
        ChatAnswer reply;
        if (version == 1) {
            ConversationTurn turn = conversations.findTurn(id, turnId);
            reply = turn == null ? null : turn.reply;
        } else {
            AnswerRevision revision = answers.findRevision(id, turnId, version);
            reply = revision == null ? null : revision.reply;
        }
        if (reply == null) throw new ApiException(404, "回答不存在。");
        return reply;
    }

    private static int rating(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !value.getAsString().matches("-1|0|1")) {
            throw new ApiException(400, "评价值应为 -1、0 或 1。");
        }
        return value.getAsInt();
    }

    private static String note(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new ApiException(400, "反馈说明需要是文本。");
        }
        String note = value.getAsString().trim();
        if (note.codePointCount(0, note.length()) > 1000) {
            throw new ApiException(400, "反馈说明最多 1000 个字符。");
        }
        return note;
    }
}
