package dev.javaagent.controller;

import dev.javaagent.config.ApiInterceptor;
import dev.javaagent.model.AnswerFeedback;
import dev.javaagent.model.SharedAnswer;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.AnswerActionsService;
import dev.javaagent.service.ConversationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;

@RestController
public class AnswerActionsController {
    private static final String ANSWER = "/api/conversations/{id}/turns/{turnId}/answers/{version}";

    @Autowired
    private AnswerActionsService actions;

    @PutMapping(ANSWER + "/feedback")
    public AnswerFeedback feedback(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                   @PathVariable("id") String id, @PathVariable("turnId") String turnId,
                                   @PathVariable("version") int version, HttpServletRequest request) throws IOException {
        return actions.feedback(user.id, ConversationService.id(id), ConversationService.id(turnId), version,
            ApiBodies.read(request, ApiBodies.STANDARD_LIMIT));
    }

    @GetMapping(ANSWER + "/share")
    public Map<String, String> existing(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                        @PathVariable("id") String id, @PathVariable("turnId") String turnId,
                                        @PathVariable("version") int version) {
        String token = actions.shareToken(user.id, ConversationService.id(id), ConversationService.id(turnId), version);
        return token == null ? Collections.emptyMap() : Collections.singletonMap("token", token);
    }

    @PostMapping(ANSWER + "/share")
    public Map<String, String> share(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                    @PathVariable("id") String id, @PathVariable("turnId") String turnId,
                                    @PathVariable("version") int version, HttpServletRequest request) throws IOException {
        ApiBodies.read(request, ApiBodies.STANDARD_LIMIT);
        String token = actions.share(user.id, ConversationService.id(id), ConversationService.id(turnId), version);
        return Collections.singletonMap("token", token);
    }

    @DeleteMapping(ANSWER + "/share")
    public Map<String, String> revoke(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                     @PathVariable("id") String id, @PathVariable("turnId") String turnId,
                                     @PathVariable("version") int version) {
        actions.revoke(user.id, ConversationService.id(id), ConversationService.id(turnId), version);
        return Collections.emptyMap();
    }

    @GetMapping("/api/shares/{token}")
    public SharedAnswer shared(@PathVariable("token") String token) {
        return actions.shared(token);
    }
}
