package dev.javaagent.mapper.type;

import dev.javaagent.common.JsonSupport;
import dev.javaagent.model.ChatAnswer;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class ChatAnswerTypeHandler extends BaseTypeHandler<ChatAnswer> {
    @Override
    public void setNonNullParameter(PreparedStatement statement, int index, ChatAnswer value, JdbcType type)
            throws SQLException {
        statement.setString(index, JsonSupport.GSON.toJson(value));
    }

    @Override
    public ChatAnswer getNullableResult(ResultSet result, String column) throws SQLException {
        return JsonSupport.GSON.fromJson(result.getString(column), ChatAnswer.class);
    }

    @Override
    public ChatAnswer getNullableResult(ResultSet result, int column) throws SQLException {
        return JsonSupport.GSON.fromJson(result.getString(column), ChatAnswer.class);
    }

    @Override
    public ChatAnswer getNullableResult(CallableStatement statement, int column) throws SQLException {
        return JsonSupport.GSON.fromJson(statement.getString(column), ChatAnswer.class);
    }
}
