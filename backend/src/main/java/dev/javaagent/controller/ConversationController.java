package dev.javaagent.controller;

import dev.javaagent.config.ApiInterceptor;
import dev.javaagent.model.Conversation;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.ConversationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    @Autowired
    private ConversationService conversations;

    @GetMapping
    public List<Conversation> list(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user) {
        return conversations.list(user.id);
    }

    @GetMapping("/{id}")
    public ConversationService.Detail detail(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                             @PathVariable("id") String id) {
        return conversations.detail(user.id, ConversationService.id(id));
    }

    @PostMapping("/import")
    public Conversation importLegacy(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user, HttpServletRequest request)
            throws IOException {
        return conversations.importLegacy(user.id, ApiBodies.read(request, ApiBodies.IMPORT_LIMIT));
    }
}
