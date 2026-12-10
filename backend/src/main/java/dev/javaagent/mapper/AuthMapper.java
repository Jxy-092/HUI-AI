package dev.javaagent.mapper;

import dev.javaagent.model.UserAccount;
import org.apache.ibatis.annotations.Param;

public interface AuthMapper {
    int insertUser(@Param("user") UserAccount user, @Param("createdAt") long createdAt);

    UserAccount findUser(@Param("username") String username);

    UserAccount findBySession(@Param("hash") String hash, @Param("now") long now);

    int insertSession(@Param("hash") String hash, @Param("userId") long userId, @Param("expiresAt") long expiresAt);

    int deleteSession(@Param("hash") String hash);

    int deleteExpiredSessions(@Param("userId") long userId, @Param("now") long now);
}
