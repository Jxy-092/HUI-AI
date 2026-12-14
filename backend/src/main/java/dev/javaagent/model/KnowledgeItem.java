package dev.javaagent.model;

public class KnowledgeItem {
    public Long createdAt;
    public String id;
    public String baseId;
    public String categoryId;
    public String name;
    public String description;
    public String title;
    public String kind;
    public boolean enabled = true;
    public String embeddingModel;
    public String documentId;
    public Integer positionNo;
    public String content;
    public Integer chunks;
    public Double score;
    public String matchType;
}
