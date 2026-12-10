package dev.javaagent.model;

import java.util.List;

public class ConversationTurn {
    public String id;
    public String question;
    public ChatAnswer reply;
    public long time;
    public int version = 1;
    public AnswerFeedback feedback;
    public List<AnswerRevision> revisions;
}
