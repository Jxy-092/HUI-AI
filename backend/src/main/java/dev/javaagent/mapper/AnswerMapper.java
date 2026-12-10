package dev.javaagent.mapper;

import dev.javaagent.model.AnswerFeedback;
import dev.javaagent.model.AnswerRevision;
import dev.javaagent.model.ChatAnswer;
import dev.javaagent.model.SharedAnswer;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AnswerMapper {
    List<AnswerRevision> listRevisions(@Param("id") String id);

    AnswerRevision findRevision(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version);

    AnswerRevision findByRequest(@Param("id") String id, @Param("turnId") String turnId, @Param("requestId") String requestId);

    int lastVersion(@Param("id") String id, @Param("turnId") String turnId);

    int insertRevision(@Param("id") String id, @Param("turnId") String turnId, @Param("requestId") String requestId,
                       @Param("version") int version, @Param("time") long time);

    int completeRevision(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version,
                         @Param("reply") ChatAnswer reply, @Param("include") boolean include);

    List<AnswerFeedback> listFeedback(@Param("id") String id);

    AnswerFeedback findFeedback(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version);

    int saveFeedback(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version,
                     @Param("rating") int rating, @Param("note") String note);

    String findShareToken(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version);

    int insertShare(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version,
                    @Param("token") String token);

    int deleteShare(@Param("id") String id, @Param("turnId") String turnId, @Param("version") int version);

    SharedAnswer findSharedAnswer(@Param("token") String token);
}
