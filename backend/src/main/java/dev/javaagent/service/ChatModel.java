package dev.javaagent.service;

import dev.javaagent.model.ChatMessage;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

public interface ChatModel {
    boolean isReady();

    String chat(List<ChatMessage> messages, Consumer<String> delta, Generation generation) throws IOException;
}
