package dev.javaagent.controller;

import dev.javaagent.config.AppConfig;
import dev.javaagent.service.OllamaClient;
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
    private OllamaClient ollama;

    @GetMapping("/api/config")
    public Map<String, Object> config() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("model", config.model());
        details.put("modelReady", ollama.isReady());
        details.put("registrationEnabled", config.registrationEnabled());
        return details;
    }
}
