package dev.javaagent;

import com.mysql.cj.jdbc.MysqlDataSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

final class Database {
    private final MysqlDataSource source = new MysqlDataSource();

    Database(AppConfig config) throws SQLException, IOException {
        source.setURL(config.databaseUrl);
        source.setUser(config.databaseUsername);
        source.setPassword(config.databasePassword);
        try (Connection connection = connect()) {
            if (!config.initializeDatabase) return;
            try (InputStream input = Database.class.getResourceAsStream("/db/schema.sql");
                 Statement statement = connection.createStatement()) {
                if (input == null) throw new IOException("缺少 db/schema.sql。");
                String schema = new String(Main.readBytes(input, 64 * 1024), StandardCharsets.UTF_8);
                for (String sql : schema.split(";")) {
                    if (!sql.trim().isEmpty()) statement.execute(sql.trim());
                }
            }
        }
    }

    Connection connect() throws SQLException {
        return source.getConnection();
    }
}
