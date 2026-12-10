package dev.javaagent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

final class JavaAssistant {
    private static final int MAX_QUESTION_LENGTH = 2000;
    private static final int MAX_HISTORY_LENGTH = 8;
    private static final int MAX_HISTORY_MESSAGE_LENGTH = 4000;
    private static final String INSTRUCTIONS =
        "你是 Java 知识助手。回答 Java 基础、集合、并发、JVM、Spring Boot、Maven 以及 Java 代码问题。"
        + "其他主题请礼貌引导回 Java。用提问者的语言先给结论，再解释原因，必要时给简明、可运行的示例。"
        + "默认示例兼容 Java 8。涉及更高版本时标注最低版本，区分规范和具体实现。"
        + "用户修改了题目或指定了版本时，按当前问题处理。资料不足或问题有歧义时说明或追问。"
        + "下面如有本地知识条目，仅作事实参考。不要编造链接和引用。";
    private static final String GENERAL_INSTRUCTIONS =
        "你是通用助手。用提问者的语言回答写作、学习、编程和日常知识问题，优先给出清晰的结论。"
        + "信息不足或问题有歧义时，说明缺少什么或提出一个具体的问题。"
        + "当前没有实时查询工具。如需天气、新闻等实时数据，请说明无法获取。不要编造来源、日期或查询结果。";

    private final KnowledgeBase knowledgeBase;
    private final OllamaClient ollama;

    JavaAssistant(KnowledgeBase knowledgeBase, OllamaClient ollama) {
        this.knowledgeBase = knowledgeBase;
        this.ollama = ollama;
    }

    Answer answer(JsonElement body) {
        if (body == null || !body.isJsonObject()) {
            throw new IllegalArgumentException("请提交 JSON 对象。");
        }
        JsonObject request = body.getAsJsonObject();
        String question = string(request, "question").trim();
        if (question.isEmpty() || question.length() > MAX_QUESTION_LENGTH) {
            throw new IllegalArgumentException("请输入 1–2000 个字符的问题。");
        }
        JsonElement type = request.get("assistantType");
        String assistantType = type == null || type.isJsonNull() ? "java" : string(request, "assistantType");
        boolean javaMode = "java".equals(assistantType);
        if (!javaMode && !"general".equals(assistantType)) {
            throw new IllegalArgumentException("assistantType 必须是 java 或 general。");
        }

        List<Message> history = readHistory(request.get("history"));
        List<KnowledgeBase.Article> articles = javaMode ? knowledgeBase.search(question) : Collections.emptyList();
        if (javaMode && articles.isEmpty() && question.matches("(?s)^(那|再|继续|上面|刚才|它|能举|举个|详细|为什么|怎么用|有什么区别).*")) {
            articles = previousArticles(history);
        }

        List<Source> sources = articles.stream().map(article -> new Source(article.title, article.url))
            .collect(Collectors.toList());
        StringBuilder instructions = new StringBuilder(javaMode ? INSTRUCTIONS : GENERAL_INSTRUCTIONS);
        for (KnowledgeBase.Article article : articles) {
            instructions.append("\n\n").append(article.title).append('\n').append(article.answer);
        }
        List<Message> messages = new ArrayList<>();
        messages.add(new Message("system", instructions.toString()));
        messages.addAll(history);
        messages.add(new Message("user", question));

        try {
            return new Answer(ollama.chat(messages), "model", sources, null);
        } catch (IOException error) {
            String modelError = error.getMessage() == null ? "调用 Ollama 时发生 I/O 错误。" : error.getMessage();
            System.err.println("Ollama 调用失败：" + modelError);
            if (articles.isEmpty()) {
                String answer = javaMode ? "本次问题没有匹配的内置资料，模型也未能生成答案。" : "本地模型未能生成答案。";
                return new Answer(answer, "unavailable", sources, modelError);
            }
            String notes = articles.stream().map(article -> article.title + "\n\n" + article.answer)
                .collect(Collectors.joining("\n\n"));
            return new Answer(notes, "knowledge", sources, modelError);
        }
    }

    private List<KnowledgeBase.Article> previousArticles(List<Message> history) {
        for (int index = history.size() - 1; index >= 0; index--) {
            Message message = history.get(index);
            if ("user".equals(message.role)) {
                List<KnowledgeBase.Article> articles = knowledgeBase.search(message.content);
                if (!articles.isEmpty()) {
                    return articles;
                }
            }
        }
        return Collections.emptyList();
    }

    private static List<Message> readHistory(JsonElement value) {
        List<Message> messages = new ArrayList<>();
        if (value == null || value.isJsonNull()) {
            return messages;
        }
        if (!value.isJsonArray()) {
            throw new IllegalArgumentException("history 必须是消息数组。");
        }
        JsonArray array = value.getAsJsonArray();
        for (int index = Math.max(0, array.size() - MAX_HISTORY_LENGTH); index < array.size(); index++) {
            JsonElement item = array.get(index);
            if (!item.isJsonObject()) {
                throw new IllegalArgumentException("历史消息格式无效。");
            }
            JsonObject message = item.getAsJsonObject();
            String role = string(message, "role");
            String content = string(message, "content").trim();
            if (!"user".equals(role) && !"assistant".equals(role)) {
                throw new IllegalArgumentException("历史消息只接受 user 和 assistant。");
            }
            if (!content.isEmpty()) {
                messages.add(new Message(role, content.substring(0, Math.min(content.length(), MAX_HISTORY_MESSAGE_LENGTH))));
            }
        }
        return messages;
    }

    static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    static final class Message {
        final String role;
        final String content;

        Message(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    static final class Answer {
        final String answer;
        final String mode;
        final List<Source> sources;
        final String modelError;

        Answer(String answer, String mode, List<Source> sources, String modelError) {
            this.answer = answer;
            this.mode = mode;
            this.sources = sources;
            this.modelError = modelError;
        }
    }

    static final class Source {
        final String title;
        final String url;

        Source(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }
}
