package dev.javaagent.controller;

import dev.javaagent.config.AppConfig;
import dev.javaagent.service.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class ConfigController {
    @Autowired
    private AppConfig config;

    @Autowired
    private ChatModel chatModel;

    @GetMapping("/api/config")
    public Map<String, Object> config() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("provider", config.modelProvider());
        details.put("model", config.model());
        details.put("modelReady", chatModel.isReady());
        details.put("registrationEnabled", config.registrationEnabled());
        return details;
    }
}
