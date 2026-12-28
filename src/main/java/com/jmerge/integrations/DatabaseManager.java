package com.jmerge.integrations;

import com.jmerge.core.LinePreProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class DatabaseManager {

    public record RegexPresetRecord(
        long id,
        String name,
        String pattern,
        String replacement,
        String description,
        boolean enabled,
        boolean builtin,
        long createdAt
    ) {
        public LinePreProcessor.RegexRule toRegexRule() {
            return new LinePreProcessor.RegexRule(name, pattern, replacement == null ? "" : replacement, enabled);
        }
    }

    public record QueueItem(
        long id,
        String filePath,
        String itemType,
        String status,
        String addedAt
    ) {}

    private static final String SETTING_IGNORE_PATTERNS = "ignore_patterns";
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault());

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
            seedBuiltinRegexPresetsIfEmpty(conn);
        } catch (SQLException e) {
            throw new RuntimeException("Gagal inisialisasi SQLite (" + jdbcUrl + ")", e);
        }
    }

    private void seedBuiltinRegexPresetsIfEmpty(Connection conn) throws SQLException {
        int builtinCount = 0;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM regex_presets WHERE is_builtin = 1")) {
            if (rs.next()) {
                builtinCount = rs.getInt(1);
            }
        }
        if (builtinCount > 0) {
            return;
        }
        long now = System.currentTimeMillis();
        String insertSql = "INSERT INTO regex_presets(name, pattern, replacement, description, is_enabled, is_builtin, created_at) " +
            "VALUES(?, ?, ?, ?, ?, 1, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (LinePreProcessor.RegexRule preset : LinePreProcessor.builtinPresets()) {
                ps.setString(1, preset.name());
                ps.setString(2, preset.pattern());
                ps.setString(3, preset.replacement());
                ps.setString(4, describeBuiltinPreset(preset.name()));
                ps.setInt(5, preset.enabled() ? 1 : 0);
                ps.setLong(6, now);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static String describeBuiltinPreset(String name) {
        return switch (name) {
            case "ISO-8601 Timestamps" -> "Abaikan perbedaan waktu format ISO-8601 (mis. 2026-12-23T16:00:00Z)";
            case "UUID / GUID" -> "Abaikan perbedaan UUID/GUID acak";
            case "Git Commit SHA-1" -> "Abaikan hash commit Git (7-40 karakter hex)";
            case "Trailing Whitespace" -> "Hapus spasi atau tab di akhir baris saat membandingkan";
            default -> "Preset bawaan";
        };
    }

    private static String toJdbcUrl(Path dbFile) {
        return "jdbc:sqlite:" + dbFile.toAbsolutePath().normalize().toString().replace('\\', '/');
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    // ==================== app_settings ====================

    public String getSetting(String key, String defaultValue) {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement("SELECT value FROM app_settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString(1);
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal membaca setting " + key + ": " + ex.getMessage());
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
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal menyimpan setting " + key + ": " + ex.getMessage());
        }
    }

    public List<String> getIgnorePatterns(List<String> defaults) {
        String raw = getSetting(SETTING_IGNORE_PATTERNS, null);
        if (raw == null || raw.isBlank()) {
            return defaults != null ? new ArrayList<>(defaults) : new ArrayList<>();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String line : raw.split("\\r?\\n")) {
            String clean = line.trim();
            if (!clean.isEmpty()) {
                result.add(clean);
            }
        }
        return result.isEmpty() && defaults != null
            ? new ArrayList<>(defaults)
            : new ArrayList<>(result);
    }

    public void setIgnorePatterns(List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            setSetting(SETTING_IGNORE_PATTERNS, "");
            return;
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String p : patterns) {
            if (p != null) {
                String clean = p.trim();
                if (!clean.isEmpty()) {
                    unique.add(clean);
                }
            }
        }
        setSetting(SETTING_IGNORE_PATTERNS, String.join("\n", unique));
    }

    // ==================== regex_presets ====================

    public List<RegexPresetRecord> listRegexPresets() {
        List<RegexPresetRecord> list = new ArrayList<>();
        String sql = "SELECT id, name, pattern, replacement, description, is_enabled, is_builtin, created_at " +
            "FROM regex_presets ORDER BY is_builtin DESC, id ASC";
        try (Connection conn = connect();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                list.add(new RegexPresetRecord(
                    rs.getLong("id"),
                    rs.getString("name"),
                    rs.getString("pattern"),
                    rs.getString("replacement"),
                    rs.getString("description"),
                    rs.getInt("is_enabled") != 0,
                    rs.getInt("is_builtin") != 0,
                    rs.getLong("created_at")
                ));
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal memuat regex_presets: " + ex.getMessage());
        }
        return list;
    }

    public List<LinePreProcessor.RegexRule> listEnabledRegexRules() {
        List<LinePreProcessor.RegexRule> rules = new ArrayList<>();
        for (RegexPresetRecord rec : listRegexPresets()) {
            if (rec.enabled()) {
                rules.add(rec.toRegexRule());
            }
        }
        return rules;
    }

    public long insertRegexPreset(String name, String pattern, String replacement, String description, boolean enabled) {
        long now = System.currentTimeMillis();
        String sql = "INSERT INTO regex_presets(name, pattern, replacement, description, is_enabled, is_builtin, created_at) " +
            "VALUES(?, ?, ?, ?, ?, 0, ?)";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, pattern);
            ps.setString(3, replacement == null ? "" : replacement);
            ps.setString(4, description == null ? "" : description);
            ps.setInt(5, enabled ? 1 : 0);
            ps.setLong(6, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal menambah regex preset: " + ex.getMessage());
        }
        return -1L;
    }

    public boolean updateRegexPreset(long id, String name, String pattern, String replacement, String description, boolean enabled) {
        String sql = "UPDATE regex_presets SET name=?, pattern=?, replacement=?, description=?, is_enabled=? " +
            "WHERE id=? AND is_builtin=0";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, pattern);
            ps.setString(3, replacement == null ? "" : replacement);
            ps.setString(4, description == null ? "" : description);
            ps.setInt(5, enabled ? 1 : 0);
            ps.setLong(6, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal memperbarui regex preset: " + ex.getMessage());
            return false;
        }
    }

    public boolean setRegexPresetEnabled(long id, boolean enabled) {
        String sql = "UPDATE regex_presets SET is_enabled=? WHERE id=?";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal mengubah status regex preset: " + ex.getMessage());
            return false;
        }
    }

    public boolean deleteRegexPreset(long id) {
        String sql = "DELETE FROM regex_presets WHERE id=? AND is_builtin=0";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal menghapus regex preset: " + ex.getMessage());
            return false;
        }
    }

    // ==================== comparison_queue ====================

    public List<QueueItem> listQueueItems() {
        List<QueueItem> list = new ArrayList<>();
        String sql = "SELECT id, file_path, item_type, status, added_at FROM comparison_queue ORDER BY id ASC";
        try (Connection conn = connect();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                long addedMs = rs.getLong("added_at");
                list.add(new QueueItem(
                    rs.getLong("id"),
                    rs.getString("file_path"),
                    rs.getString("item_type"),
                    rs.getString("status"),
                    TS_FMT.format(Instant.ofEpochMilli(addedMs))
                ));
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal memuat comparison_queue: " + ex.getMessage());
        }
        return list;
    }

    public List<QueueItem> listPendingQueueItems() {
        List<QueueItem> list = new ArrayList<>();
        String sql = "SELECT id, file_path, item_type, status, added_at FROM comparison_queue " +
            "WHERE UPPER(status) = 'PENDING' ORDER BY id ASC";
        try (Connection conn = connect();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                long addedMs = rs.getLong("added_at");
                list.add(new QueueItem(
                    rs.getLong("id"),
                    rs.getString("file_path"),
                    rs.getString("item_type"),
                    rs.getString("status"),
                    TS_FMT.format(Instant.ofEpochMilli(addedMs))
                ));
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal memuat pending comparison_queue: " + ex.getMessage());
        }
        return list;
    }

    public long enqueueItem(String filePath, String itemType) {
        long now = System.currentTimeMillis();
        String sql = "INSERT INTO comparison_queue(file_path, item_type, status, added_at) VALUES(?, ?, 'PENDING', ?)";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, filePath);
            ps.setString(2, itemType == null || itemType.isBlank() ? "FILE" : itemType);
            ps.setLong(3, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal menambah item ke comparison_queue: " + ex.getMessage());
        }
        return -1L;
    }

    public boolean updateQueueStatus(long id, String status) {
        String sql = "UPDATE comparison_queue SET status=? WHERE id=?";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal memperbarui status queue item " + id + ": " + ex.getMessage());
            return false;
        }
    }

    public boolean deleteQueueItem(long id) {
        String sql = "DELETE FROM comparison_queue WHERE id=?";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal menghapus queue item " + id + ": " + ex.getMessage());
            return false;
        }
    }

    public int clearCompletedQueue() {
        String sql = "DELETE FROM comparison_queue WHERE UPPER(status) IN ('DONE', 'PAIRED')";
        try (Connection conn = connect();
             Statement st = conn.createStatement()) {
            return st.executeUpdate(sql);
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal membersihkan completed queue: " + ex.getMessage());
            return 0;
        }
    }

    public int clearAllQueue() {
        String sql = "DELETE FROM comparison_queue";
        try (Connection conn = connect();
             Statement st = conn.createStatement()) {
            return st.executeUpdate(sql);
        } catch (SQLException ex) {
            System.err.println("[DB] Gagal mengosongkan comparison_queue: " + ex.getMessage());
            return 0;
        }
    }
}