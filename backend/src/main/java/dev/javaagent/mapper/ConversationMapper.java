package dev.javaagent.mapper;

import dev.javaagent.model.ChatAnswer;
import dev.javaagent.model.Conversation;
import dev.javaagent.model.ConversationTurn;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ConversationMapper {
    List<Conversation> list(@Param("userId") long userId);

    Conversation findOwned(@Param("userId") long userId, @Param("id") String id, @Param("lock") boolean lock);

    Conversation findLegacyForUpdate(@Param("userId") long userId, @Param("legacyId") String legacyId);

    List<ConversationTurn> listTurns(@Param("id") String id);

    ConversationTurn findTurn(@Param("id") String id, @Param("turnId") String turnId);

    List<ConversationTurn> recentSuccessfulTurns(@Param("id") String id, @Param("before") ConversationTurn before);

    int insertConversation(@Param("item") Conversation conversation, @Param("userId") long userId, @Param("legacyId") String legacyId);

    int insertTurn(@Param("id") String id, @Param("turn") ConversationTurn turn, @Param("include") boolean include,
                   @Param("importing") boolean importing);

    int completeTurn(@Param("id") String id, @Param("turnId") String turnId, @Param("reply") ChatAnswer answer,
                     @Param("include") boolean include);

    int touch(@Param("id") String id, @Param("time") long time);
}
