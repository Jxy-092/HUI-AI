package dev.javaagent.service;

import dev.javaagent.common.JsonSupport;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Component
class KnowledgeBase {
    private List<Article> articles;

    @PostConstruct
    void load() throws IOException {
        InputStream input = KnowledgeBase.class.getResourceAsStream("/knowledge.json");
        if (input == null) {
            throw new IOException("knowledge.json missing");
        }
        try (Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            articles = Arrays.asList(JsonSupport.GSON.fromJson(reader, Article[].class));
        }
    }

    List<Article> search(String query) {
        String normalized = normalize(query);
        List<Match> matches = new ArrayList<>();
        for (Article article : articles) {
            int score = 0;
            for (String keyword : article.keywords) {
                String term = normalize(keyword);
                if (normalized.contains(term)) {
                    score += term.length();
                }
            }
            if (score > 0) {
                matches.add(new Match(article, score));
            }
        }
        matches.sort(Comparator.comparingInt((Match match) -> match.score).reversed());
        List<Article> results = new ArrayList<>();
        for (int index = 0; index < Math.min(3, matches.size()); index++) {
            results.add(matches.get(index).article);
        }
        return results;
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-]+", "");
    }

    static final class Article {
        String title;
        String[] keywords;
        String answer;
        String url;
    }

    private static final class Match {
        final Article article;
        final int score;

        Match(Article article, int score) {
            this.article = article;
            this.score = score;
        }
    }
}
