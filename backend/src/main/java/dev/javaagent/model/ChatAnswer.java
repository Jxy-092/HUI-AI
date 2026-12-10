package dev.javaagent.model;

import java.util.List;

public final class ChatAnswer {
    public final String answer;
    public final String mode;
    public final List<Source> sources;
    public final String modelError;

    public ChatAnswer(String answer, String mode, List<Source> sources, String modelError) {
        this.answer = answer;
        this.mode = mode;
        this.sources = sources;
        this.modelError = modelError;
    }

    public static final class Source {
        public final String title;
        public final String url;

        public Source(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }
}
