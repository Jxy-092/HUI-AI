package dev.javaagent.controller;

import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.ApiInterceptor;
import dev.javaagent.model.ChatAnswer;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.ConversationService;
import dev.javaagent.service.JavaAssistant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class ChatController {
    private static final Logger LOG = LoggerFactory.getLogger(ChatController.class);
    private static final MediaType NDJSON = MediaType.parseMediaType("application/x-ndjson; charset=utf-8");

    @Autowired
    private ConversationService conversations;

    @Autowired
    private JavaAssistant assistant;

    @PostMapping("/api/chat")
    public ResponseEntity<StreamingResponseBody> chat(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                                      HttpServletRequest request) throws IOException {
        ConversationService.Started started = conversations.begin(user.id, ApiBodies.read(request, ApiBodies.STANDARD_LIMIT));
        return streamResponse(started);
    }

    @PostMapping("/api/conversations/{id}/turns/{turnId}/retry")
    public ResponseEntity<StreamingResponseBody> retry(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                                       @PathVariable("id") String id, @PathVariable("turnId") String turnId,
                                                       HttpServletRequest request) throws IOException {
        ConversationService.Started started = conversations.beginRetry(user.id, ConversationService.id(id),
            ConversationService.id(turnId), ApiBodies.read(request, ApiBodies.STANDARD_LIMIT));
        return streamResponse(started);
    }

    private ResponseEntity<StreamingResponseBody> streamResponse(ConversationService.Started started) {
        return ResponseEntity.ok().contentType(NDJSON).header("X-Accel-Buffering", "no")
            .body(output -> stream(started, output));
    }

    private void stream(ConversationService.Started started, OutputStream output) {
        StreamWriter writer = new StreamWriter();
        writer.output = output;
        writer.write("start", "conversation", started.conversation, "turn", started.turn);
        if (!started.created) {
            writer.write("done", "turn", started.turn, null, null);
            return;
        }
        ChatAnswer answer = assistant.answer(started.turn.question, started.conversation.type, started.context,
            content -> writer.write("delta", "content", content, null, null));
        try {
            writer.write("done", "turn", conversations.complete(started, answer), null, null);
        } catch (DataAccessException | IllegalStateException failure) {
            LOG.warn("对话消息保存失败：{}", failure.getClass().getSimpleName());
            writer.write("error", "message", "回答已生成，但写入 MySQL 失败。", "answer", answer);
        }
    }

    private static final class StreamWriter {
        private OutputStream output;
        private boolean open = true;

        void write(String event, String key, Object value, String secondKey, Object secondValue) {
            if (!open) return;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", event);
            data.put(key, value);
            if (secondKey != null) data.put(secondKey, secondValue);
            try {
                output.write((JsonSupport.GSON.toJson(data) + "\n").getBytes(StandardCharsets.UTF_8));
                output.flush();
            } catch (IOException error) {
                // Let the service save the generated answer if the browser disconnects.
                open = false;
            }
        }
    }
}
