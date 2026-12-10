package dev.javaagent.model;

public class AnswerRevision {
    public transient String turnId;
    public int version;
    public long time;
    public ChatAnswer reply;
    public AnswerFeedback feedback;
}
