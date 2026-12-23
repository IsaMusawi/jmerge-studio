package com.jmerge.integrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseManager {

    private static final DatabaseManager INSTANCE = new DatabaseManager();
    private volatile String jdbcUrl = "jdbc:sqlite:jmerge_studio.db";

    private DatabaseManager() {}

    public static DatabaseManager getInstance() {
        return INSTANCE;
    }

    public Connection connect() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA journal_mode = WAL;");
            st.execute("PRAGMA foreign_keys = ON;");
        }
        return conn;
    }

    public void initialize() {
        initialize(null);
    }

    public void initialize(Path appRoot) {
        if (appRoot != null) {
            Path primary = appRoot.resolve("jmerge_studio.db").toAbsolutePath().normalize();
            try {
                if (primary.getParent() != null) {
                    Files.createDirectories(primary.getParent());
                }
                this.jdbcUrl = toJdbcUrl(primary);
                initializeSchema();
                return;
            } catch (IOException | RuntimeException ex) {
                Path fallback = Path.of(System.getProperty("user.home"), ".jmerge-studio", "jmerge_studio.db")
                    .toAbsolutePath()
                    .normalize();
                try {
                    if (fallback.getParent() != null) {
                        Files.createDirectories(fallback.getParent());
                    }
                    this.jdbcUrl = toJdbcUrl(fallback);
                    initializeSchema();
                    return;
                } catch (IOException fallbackEx) {
                    throw new RuntimeException("Gagal menyiapkan lokasi SQLite fallback: " + fallback, fallbackEx);
                }
            }
        }
        initializeSchema();
    }

    private void initializeSchema() {
        String sql = """
            CREATE TABLE IF NOT EXISTS session_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_type TEXT NOT NULL,
                left_path TEXT,
                center_path TEXT,
                right_path TEXT,
                title TEXT,
                created_at INTEGER NOT NULL,
                last_opened_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS regex_presets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                pattern TEXT NOT NULL,
                replacement TEXT,
                description TEXT,
                is_enabled INTEGER NOT NULL DEFAULT 0,
                is_builtin INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY,
                value TEXT,
                updated_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS comparison_queue (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                file_path TEXT NOT NULL,
                item_type TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'PENDING',
                added_at INTEGER NOT NULL
            );
            """;
        try (Connection conn = connect(); Statement st = conn.createStatement()) {
            for (String stmt : sql.split(";")) {
                if (!stmt.isBlank()) st.execute(stmt);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Gagal inisialisasi SQLite (" + jdbcUrl + ")", e);
        }
    }

    private static String toJdbcUrl(Path dbFile) {
        return "jdbc:sqlite:" + dbFile.toAbsolutePath().normalize().toString().replace('\\', '/');
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public String getSetting(String key, String defaultValue) {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement("SELECT value FROM app_settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString(1);
            }
        } catch (SQLException ignored) {
        }
        return defaultValue;
    }

    public void setSetting(String key, String value) {
        long now = System.currentTimeMillis();
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                 "INSERT INTO app_settings(key, value, updated_at) VALUES(?,?,?) " +
                 "ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setLong(3, now);
            ps.executeUpdate();
        } catch (SQLException ignored) {
        }
    }
}