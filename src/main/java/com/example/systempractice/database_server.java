package com.example.systempractice;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class database_server {
    public static Connection getConnection() throws SQLException {
        String url = readConfig("BOARDING_DB_URL", "jdbc:mysql://localhost:3306/boarding_system");
        String user = readConfig("BOARDING_DB_USER", null);
        String password = readConfig("BOARDING_DB_PASSWORD", null);
        if (user == null || user.isBlank() || password == null) {
            throw new SQLException("Database credentials are not configured.");
        }
        if (url.isBlank()) {
            throw new SQLException("BOARDING_DB_URL must not be blank.");
        }
        return DriverManager.getConnection(url, user, password);
    }

    private static String readConfig(String name, String defaultValue) {
        String systemProperty = System.getProperty(name);
        if (systemProperty != null) return systemProperty;

        String environmentValue = System.getenv(name);
        if (environmentValue != null) return environmentValue;

        Path localConfig = Path.of(System.getProperty("user.home"), ".boarding-house", "database.properties");
        if (Files.isRegularFile(localConfig)) {
            Properties properties = new Properties();
            try (InputStream input = Files.newInputStream(localConfig)) {
                properties.load(input);
                String value = properties.getProperty(name);
                if (value != null) return value;
            } catch (IOException ignored) {
            }
        }
        return defaultValue;
    }
}
