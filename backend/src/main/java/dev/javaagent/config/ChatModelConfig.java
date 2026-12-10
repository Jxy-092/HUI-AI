package dev.javaagent.config;

import dev.javaagent.service.ChatModel;
import dev.javaagent.service.CloudChatClient;
import dev.javaagent.service.OllamaClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ChatModelConfig {
    @Autowired
    private AppConfig config;

    @Bean
    public ChatModel chatModel() {
        return "ollama".equals(config.modelProvider()) ? new OllamaClient() : new CloudChatClient();
    }
}
