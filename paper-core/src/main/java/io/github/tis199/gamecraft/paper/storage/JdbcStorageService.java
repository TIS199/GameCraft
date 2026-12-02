package io.github.tis199.gamecraft.paper.storage;

import com.google.gson.Gson;
import io.github.tis199.gamecraft.api.StorageService;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executor;

/**
 * Hardened SQLite (WAL + busy_timeout + connection reuse) &amp; MariaDB (bounded connection reuse) database layer.
 */
public final class JdbcStorageService implements StorageService, ProfileStatsStore, AutoCloseable {
    private static final int SCHEMA_VERSION = 3;
    private static final int MAX_MARIADB_POOL = 4;
    private static final Gson GSON = new Gson();

    private final JavaPlugin plugin;
    private final Executor executor;
    private final Path sqlitePath;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean mariadb;
    private final Object sqliteLock = new Object();
    private final Deque<Connection> mariaPool = new ConcurrentLinkedDeque<>();
    private final Map<UUID, PlayerProfile> profileCache = new ConcurrentHashMap<>();
    private Connection sqliteConnection;
    private volatile boolean closed;

    public JdbcStorageService(JavaPlugin plugin, Executor executor) {
        this.plugin = plugin;
        this.executor = executor;
        String type = plugin.getConfig().getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        if (type.equals("sqlite")) {
            String file = plugin.getConfig().getString("storage.sqlite-file", "gamecraft.db");
            Path dbPath = plugin.getDataFolder().toPath().resolve(file).normalize();
            if (!dbPath.startsWith(plugin.getDataFolder().toPath().normalize())) {
                throw new IllegalArgumentException("storage.sqlite-file must stay inside the plugin folder");
            }
            this.sqlitePath = dbPath;
            this.jdbcUrl = "jdbc:sqlite:" + dbPath;
            this.username = "";
            this.password = "";
            this.mariadb = false;
        } else if (type.equals("mariadb")) {
            this.sqlitePath = null;
            String host = plugin.getConfig().getString("storage.mariadb.host", "127.0.0.1");
            int port = plugin.getConfig().getInt("storage.mariadb.port", 3306);
            String database = plugin.getConfig().getString("storage.mariadb.database", "gamecraft");
            boolean ssl = plugin.getConfig().getBoolean("storage.mariadb.use-ssl", false);
            this.jdbcUrl = "jdbc:mariadb://" + host + ":" + port + "/" + database
                    + "?useUnicode=true&connectTimeout=5000&socketTimeout=10000&sslMode="
                    + (ssl ? "verify-full" : "disable");
            this.username = plugin.getConfig().getString("storage.mariadb.username", "gamecraft");
            this.password = plugin.getConfig().getString("storage.mariadb.password", "");
            this.mariadb = true;
        } else {
            throw new IllegalArgumentException("storage.type must be sqlite or mariadb");
        }
    }

    /** Direct SQLite constructor for automated unit testing without a Bukkit server instance. */
    JdbcStorageService(Path sqliteFile, Executor executor) {
        this.plugin = null;
        this.executor = executor;
        this.sqlitePath = sqliteFile.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.sqlitePath;
        this.username = "";
        this.password = "";
        this.mariadb = false;
    }

    public boolean isMariaDb() {
        return mariadb;
    }

    public void initialize() throws SQLException {
        if (!mariadb && sqlitePath != null && sqlitePath.getParent() != null) {
            try {
                Files.createDirectories(sqlitePath.getParent());
            } catch (IOException ex) {
                throw new SQLException("Could not create SQLite parent directory", ex);
            }
        }
        try {
            Class.forName(mariadb ? "org.mariadb.jdbc.Driver" : "org.sqlite.JDBC");
        } catch (ClassNotFoundException ex) {
            throw new SQLException("JDBC driver missing for " + (mariadb ? "MariaDB" : "SQLite"), ex);
        }
        String blobCol = mariadb ? "MEDIUMBLOB" : "BLOB";
        String tableSuffix = mariadb ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci" : "";
        withConnection(connection -> {
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("CREATE TABLE IF NOT EXISTS gc_schema_version ("
                        + "version INT PRIMARY KEY, applied_at BIGINT NOT NULL)" + tableSuffix);
                st.executeUpdate("CREATE TABLE IF NOT EXISTS gc_module_data ("
                        + "namespace VARCHAR(64) NOT NULL, data_key VARCHAR(191) NOT NULL, "
                        + "data_value " + blobCol + " NOT NULL, PRIMARY KEY(namespace, data_key))" + tableSuffix);
                st.executeUpdate("CREATE TABLE IF NOT EXISTS gc_players ("
                        + "player_uuid VARCHAR(36) PRIMARY KEY, "
                        + "player_name VARCHAR(32) NOT NULL, "
                        + "country_code VARCHAR(8) NOT NULL DEFAULT 'EARTH', "
                        + "country_chosen TINYINT(1) NOT NULL DEFAULT 0, "
                        + "render_mode VARCHAR(12) NOT NULL DEFAULT 'AUTO', "
                        + "first_seen BIGINT NOT NULL, "
                        + "updated_at BIGINT NOT NULL)" + tableSuffix);
                st.executeUpdate("CREATE TABLE IF NOT EXISTS gc_player_stats ("
                        + "player_uuid VARCHAR(36) NOT NULL, "
                        + "game_id VARCHAR(32) NOT NULL, "
                        + "wins INT NOT NULL DEFAULT 0, "
                        + "losses INT NOT NULL DEFAULT 0, "
                        + "draws INT NOT NULL DEFAULT 0, "
                        + "games_played INT NOT NULL DEFAULT 0, "
                        + "elo_rating INT NOT NULL DEFAULT 1000, "
                        + "win_streak INT NOT NULL DEFAULT 0, "
                        + "best_streak INT NOT NULL DEFAULT 0, "
                        + "last_played BIGINT NOT NULL DEFAULT 0, "
                        + "PRIMARY KEY(player_uuid, game_id))" + tableSuffix);
                st.executeUpdate("CREATE TABLE IF NOT EXISTS gc_match_history ("
                        + "match_id VARCHAR(36) PRIMARY KEY, "
                        + "game_id VARCHAR(32) NOT NULL, "
                        + "pvp TINYINT(1) NOT NULL DEFAULT 0, "
                        + "winner_uuid VARCHAR(36), "
                        + "winner_name VARCHAR(64), "
                        + "participants_json TEXT NOT NULL, "
                        + "duration_seconds BIGINT NOT NULL DEFAULT 0, "
                        + "finished_at BIGINT NOT NULL)" + tableSuffix);
                createIndexQuietly(st, "CREATE INDEX IF NOT EXISTS idx_gc_players_name ON gc_players(player_name)");
                createIndexQuietly(st, "CREATE INDEX IF NOT EXISTS idx_gc_stats_game_elo ON gc_player_stats(game_id, elo_rating DESC, wins DESC)");
                createIndexQuietly(st, "CREATE INDEX IF NOT EXISTS idx_gc_stats_game_wins ON gc_player_stats(game_id, wins DESC, elo_rating DESC)");
                createIndexQuietly(st, "CREATE INDEX IF NOT EXISTS idx_gc_history_game_time ON gc_match_history(game_id, finished_at DESC)");
            }
            String verSql = mariadb
                    ? "INSERT IGNORE INTO gc_schema_version(version, applied_at) VALUES(?, ?)"
                    : "INSERT OR IGNORE INTO gc_schema_version(version, applied_at) VALUES(?, ?)";
            try (PreparedStatement ps = connection.prepareStatement(verSql)) {
                ps.setInt(1, SCHEMA_VERSION);
                ps.setLong(2, System.currentTimeMillis());
                ps.executeUpdate();
            }
            return null;
        });
    }

    private void createIndexQuietly(Statement st, String sql) {
        try {
            st.executeUpdate(mariadb ? sql.replace("IF NOT EXISTS ", "") : sql);
        } catch (SQLException ignored) { }
    }

    /** Non-blocking profile snapshot for main/entity threads (does NOT leak offline UUIDs into cache). */
    public PlayerProfile getCachedProfile(UUID playerId, String fallbackName) {
        String safeName = fallbackName == null ? "Player" : fallbackName;
        if (playerId == null) {
            return new PlayerProfile(new UUID(0, 0), safeName, CountryCatalog.EARTH, false, RenderMode.AUTO, 0L);
        }
        PlayerProfile cached = profileCache.get(playerId);
        if (cached != null) return cached;
        return new PlayerProfile(playerId, safeName, CountryCatalog.EARTH, false, RenderMode.AUTO, 0L);
    }

    public void evictProfile(UUID playerId) {
        if (playerId != null) profileCache.remove(playerId);
    }

    // -------------------------------------------------------------------------
    // StorageService (KV)
    // -------------------------------------------------------------------------
    @Override
    public CompletionStage<Optional<byte[]>> get(String namespace, String key) {
        String ns = checkedNamespace(namespace);
        String k = checkedKey(key);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "SELECT data_value FROM gc_module_data WHERE namespace=? AND data_key=?")) {
                        ps.setString(1, ns);
                        ps.setString(2, k);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? Optional.of(rs.getBytes(1)) : Optional.empty();
                        }
                    }
                });
            } catch (SQLException ex) {
                throw new IllegalStateException("GameCraft storage read failed", ex);
            }
        }, executor);
    }

    @Override
    public CompletionStage<Void> put(String namespace, String key, byte[] value) {
        byte[] safeValue = value.clone();
        String ns = checkedNamespace(namespace);
        String k = checkedKey(key);
        return CompletableFuture.runAsync(() -> {
            String sql = mariadb
                    ? "INSERT INTO gc_module_data(namespace,data_key,data_value) VALUES(?,?,?) "
                    + "ON DUPLICATE KEY UPDATE data_value=VALUES(data_value)"
                    : "INSERT INTO gc_module_data(namespace,data_key,data_value) VALUES(?,?,?) "
                    + "ON CONFLICT(namespace,data_key) DO UPDATE SET data_value=excluded.data_value";
            try {
                withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, ns);
                        ps.setString(2, k);
                        ps.setBytes(3, safeValue);
                        ps.executeUpdate();
                    }
                    return null;
                });
            } catch (SQLException ex) {
                throw new IllegalStateException("GameCraft storage write failed", ex);
            }
        }, executor);
    }

    @Override
    public CompletionStage<Void> remove(String namespace, String key) {
        String ns = checkedNamespace(namespace);
        String k = checkedKey(key);
        return CompletableFuture.runAsync(() -> {
            try {
                withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "DELETE FROM gc_module_data WHERE namespace=? AND data_key=?")) {
                        ps.setString(1, ns);
                        ps.setString(2, k);
                        ps.executeUpdate();
                    }
                    return null;
                });
            } catch (SQLException ex) {
                throw new IllegalStateException("GameCraft storage delete failed", ex);
            }
        }, executor);
    }

    // -------------------------------------------------------------------------
    // ProfileStatsStore
    // -------------------------------------------------------------------------
    @Override
    public CompletionStage<PlayerProfile> loadOrCreateProfile(UUID playerId, String playerName) {
        String safeName = (playerName == null || playerName.isBlank()) ? "Player" : trimName(playerName);
        return CompletableFuture.supplyAsync(() -> {
            try {
                PlayerProfile loaded = withConnection(connection -> {
                    PlayerProfile existing = selectProfile(connection, playerId);
                    long now = System.currentTimeMillis();
                    if (existing != null) {
                        if (!existing.playerName().equals(safeName)) {
                            try (PreparedStatement ps = connection.prepareStatement(
                                    "UPDATE gc_players SET player_name=?, updated_at=? WHERE player_uuid=?")) {
                                ps.setString(1, safeName);
                                ps.setLong(2, now);
                                ps.setString(3, playerId.toString());
                                ps.executeUpdate();
                            }
                            return new PlayerProfile(playerId, safeName, existing.countryCode(),
                                    existing.countryChosen(), existing.renderMode(), now);
                        }
                        return existing;
                    }
                    PlayerProfile created = new PlayerProfile(playerId, safeName, CountryCatalog.EARTH, false, RenderMode.AUTO, now);
                    String sql = mariadb
                            ? "INSERT IGNORE INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,?,?,?,?,?)"
                            : "INSERT OR IGNORE INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,?,?,?,?,?)";
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, playerId.toString());
                        ps.setString(2, safeName);
                        ps.setString(3, created.countryCode());
                        ps.setInt(4, 0);
                        ps.setString(5, created.renderMode().name());
                        ps.setLong(6, now);
                        ps.setLong(7, now);
                        ps.executeUpdate();
                    }
                    return created;
                });
                profileCache.compute(playerId, (id, cur) -> (cur != null && cur.updatedAt() > loaded.updatedAt()) ? cur : loaded);
                return profileCache.getOrDefault(playerId, loaded);
            } catch (SQLException ex) {
                logWarn("Could not load player profile for " + safeName + ": " + ex.getMessage());
                return getCachedProfile(playerId, safeName);
            }
        }, executor);
    }

    @Override
    public CompletionStage<Void> updateCountry(UUID playerId, String playerName, String countryCode) {
        String norm = CountryCatalog.normalize(countryCode);
        String safeName = (playerName == null || playerName.isBlank()) ? "Player" : trimName(playerName);
        long now = System.currentTimeMillis();
        profileCache.compute(playerId, (id, cur) -> new PlayerProfile(
                id, safeName, norm, true, cur != null ? cur.renderMode() : RenderMode.AUTO, now));
        return CompletableFuture.runAsync(() -> {
            String sql = mariadb
                    ? "INSERT INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,?,1,'AUTO',?,?) "
                    + "ON DUPLICATE KEY UPDATE player_name=VALUES(player_name), country_code=VALUES(country_code), country_chosen=1, updated_at=VALUES(updated_at)"
                    : "INSERT INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,?,1,'AUTO',?,?) "
                    + "ON CONFLICT(player_uuid) DO UPDATE SET player_name=excluded.player_name, country_code=excluded.country_code, country_chosen=1, updated_at=excluded.updated_at";
            try {
                withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, playerId.toString());
                        ps.setString(2, safeName);
                        ps.setString(3, norm);
                        ps.setLong(4, now);
                        ps.setLong(5, now);
                        ps.executeUpdate();
                    }
                    return null;
                });
            } catch (SQLException ex) {
                logWarn("Failed to persist country code for " + safeName + ": " + ex.getMessage());
            }
        }, executor);
    }

    @Override
    public CompletionStage<Void> updateRenderMode(UUID playerId, String playerName, RenderMode mode) {
        RenderMode safeMode = mode == null ? RenderMode.AUTO : mode;
        String safeName = (playerName == null || playerName.isBlank()) ? "Player" : trimName(playerName);
        long now = System.currentTimeMillis();
        profileCache.compute(playerId, (id, cur) -> new PlayerProfile(
                id, safeName, cur != null ? cur.countryCode() : CountryCatalog.EARTH,
                cur != null && cur.countryChosen(), safeMode, now));
        return CompletableFuture.runAsync(() -> {
            String sql = mariadb
                    ? "INSERT INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,'EARTH',0,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE player_name=VALUES(player_name), render_mode=VALUES(render_mode), updated_at=VALUES(updated_at)"
                    : "INSERT INTO gc_players(player_uuid,player_name,country_code,country_chosen,render_mode,first_seen,updated_at) VALUES(?,?,'EARTH',0,?,?,?) "
                    + "ON CONFLICT(player_uuid) DO UPDATE SET player_name=excluded.player_name, render_mode=excluded.render_mode, updated_at=excluded.updated_at";
            try {
                withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, playerId.toString());
                        ps.setString(2, safeName);
                        ps.setString(3, safeMode.name());
                        ps.setLong(4, now);
                        ps.setLong(5, now);
                        ps.executeUpdate();
                    }
                    return null;
                });
            } catch (SQLException ex) {
                logWarn("Failed to persist render mode for " + safeName + ": " + ex.getMessage());
            }
        }, executor);
    }

    @Override
    public CompletionStage<Void> recordMatch(MatchOutcome outcome) {
        if (outcome == null || outcome.humanPlayers() == null || outcome.humanPlayers().isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.runAsync(() -> {
            String game = outcome.gameId().toLowerCase(Locale.ROOT);
            long now = outcome.finishedAt() > 0 ? outcome.finishedAt() : System.currentTimeMillis();
            try {
                withConnection(connection -> {
                    boolean prevAuto = connection.getAutoCommit();
                    connection.setAutoCommit(false);
                    try {
                        // Insert match history first to deduplicate matchId atomically before mutating stats!
                        String histSql = mariadb
                                ? "INSERT IGNORE INTO gc_match_history(match_id,game_id,pvp,winner_uuid,winner_name,participants_json,duration_seconds,finished_at) VALUES(?,?,?,?,?,?,?,?)"
                                : "INSERT OR IGNORE INTO gc_match_history(match_id,game_id,pvp,winner_uuid,winner_name,participants_json,duration_seconds,finished_at) VALUES(?,?,?,?,?,?,?,?)";
                        int inserted;
                        try (PreparedStatement ps = connection.prepareStatement(histSql)) {
                            ps.setString(1, outcome.matchId().toString());
                            ps.setString(2, game);
                            ps.setInt(3, outcome.pvp() ? 1 : 0);
                            ps.setString(4, outcome.winnerId() == null ? null : outcome.winnerId().toString());
                            ps.setString(5, outcome.winnerName());
                            ps.setString(6, GSON.toJson(outcome.participantNames()));
                            ps.setLong(7, Math.max(0L, outcome.durationSeconds()));
                            ps.setLong(8, now);
                            inserted = ps.executeUpdate();
                        }
                        if (inserted == 0) {
                            connection.commit();
                            return null;
                        }

                        Map<UUID, PlayerGameStats> current = new HashMap<>();
                        for (UUID pid : outcome.humanPlayers()) {
                            current.put(pid, selectPlayerGameStats(connection, pid, game, mariadb));
                        }
                        Map<UUID, Integer> nextElos = new HashMap<>();
                        if (outcome.pvp() && outcome.humanPlayers().size() >= 2) {
                            for (UUID pid : outcome.humanPlayers()) {
                                int curElo = current.get(pid) != null ? current.get(pid).eloRating() : 1000;
                                double score = outcome.winnerId() == null ? 0.5 : (pid.equals(outcome.winnerId()) ? 1.0 : 0.0);
                                // Compute opponent average strictly excluding pid itself!
                                int oppElo = (int) Math.round(outcome.humanPlayers().stream()
                                        .filter(id -> !id.equals(pid))
                                        .mapToInt(id -> current.get(id) != null ? current.get(id).eloRating() : 1000)
                                        .average().orElse(1000.0));
                                nextElos.put(pid, ProfileStatsStore.computeElo(curElo, oppElo, score)[0]);
                            }
                        }

                        String upsert = mariadb
                                ? "INSERT INTO gc_player_stats(player_uuid,game_id,wins,losses,draws,games_played,elo_rating,win_streak,best_streak,last_played) "
                                + "VALUES(?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE wins=VALUES(wins), losses=VALUES(losses), draws=VALUES(draws), "
                                + "games_played=VALUES(games_played), elo_rating=VALUES(elo_rating), win_streak=VALUES(win_streak), best_streak=VALUES(best_streak), last_played=VALUES(last_played)"
                                : "INSERT INTO gc_player_stats(player_uuid,game_id,wins,losses,draws,games_played,elo_rating,win_streak,best_streak,last_played) "
                                + "VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(player_uuid,game_id) DO UPDATE SET wins=excluded.wins, losses=excluded.losses, draws=excluded.draws, "
                                + "games_played=excluded.games_played, elo_rating=excluded.elo_rating, win_streak=excluded.win_streak, best_streak=excluded.best_streak, last_played=excluded.last_played";

                        for (UUID pid : outcome.humanPlayers()) {
                            PlayerGameStats prev = current.get(pid);
                            boolean won = pid.equals(outcome.winnerId());
                            boolean draw = outcome.winnerId() == null
                                    && (outcome.winnerName() == null || outcome.winnerName().isBlank());
                            int wins = (prev != null ? prev.wins() : 0) + (won ? 1 : 0);
                            int draws = (prev != null ? prev.draws() : 0) + (draw ? 1 : 0);
                            int losses = (prev != null ? prev.losses() : 0) + (!won && !draw ? 1 : 0);
                            int played = (prev != null ? prev.gamesPlayed() : 0) + 1;
                            int streak = won ? ((prev != null ? prev.winStreak() : 0) + 1) : 0;
                            int best = Math.max(prev != null ? prev.bestStreak() : 0, streak);
                            int elo = nextElos.getOrDefault(pid, prev != null ? prev.eloRating() : 1000);
                            try (PreparedStatement ps = connection.prepareStatement(upsert)) {
                                ps.setString(1, pid.toString());
                                ps.setString(2, game);
                                ps.setInt(3, wins);
                                ps.setInt(4, losses);
                                ps.setInt(5, draws);
                                ps.setInt(6, played);
                                ps.setInt(7, elo);
                                ps.setInt(8, streak);
                                ps.setInt(9, best);
                                ps.setLong(10, now);
                                ps.executeUpdate();
                            }
                        }
                        connection.commit();
                    } catch (SQLException ex) {
                        connection.rollback();
                        throw ex;
                    } finally {
                        connection.setAutoCommit(prevAuto);
                    }
                    return null;
                });
            } catch (SQLException ex) {
                logWarn("Failed to record match stats: " + ex.getMessage());
            }
        }, executor);
    }

    @Override
    public CompletionStage<Optional<PlayerGameStats>> loadPlayerStats(UUID playerId, String gameId) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return withConnection(connection -> {
                    if ("overall".equalsIgnoreCase(gameId)) {
                        String sql = "SELECT p.player_name, p.country_code, SUM(s.wins), SUM(s.losses), SUM(s.draws), "
                                + "SUM(s.games_played), ROUND(AVG(s.elo_rating)), MAX(s.win_streak), MAX(s.best_streak), MAX(s.last_played) "
                                + "FROM gc_player_stats s LEFT JOIN gc_players p ON p.player_uuid = s.player_uuid "
                                + "WHERE s.player_uuid=? GROUP BY s.player_uuid, p.player_name, p.country_code";
                        try (PreparedStatement ps = connection.prepareStatement(sql)) {
                            ps.setString(1, playerId.toString());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) return Optional.empty();
                                return Optional.of(new PlayerGameStats(playerId,
                                        nonNull(rs.getString(1), "Player"), nonNull(rs.getString(2), CountryCatalog.EARTH),
                                        "overall", rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
                                        (int) Math.round(rs.getDouble(7)), rs.getInt(8), rs.getInt(9), rs.getLong(10)));
                            }
                        }
                    }
                    return Optional.ofNullable(selectPlayerGameStats(connection, playerId, gameId.toLowerCase(Locale.ROOT), false));
                });
            } catch (SQLException ex) {
                logWarn("Failed to query player stats: " + ex.getMessage());
                return Optional.empty();
            }
        }, executor);
    }

    @Override
    public CompletionStage<List<PlayerGameStats>> loadAllPlayerStats(UUID playerId) {
        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT s.game_id, p.player_name, p.country_code, s.wins, s.losses, s.draws, s.games_played, "
                    + "s.elo_rating, s.win_streak, s.best_streak, s.last_played "
                    + "FROM gc_player_stats s LEFT JOIN gc_players p ON p.player_uuid = s.player_uuid "
                    + "WHERE s.player_uuid=? ORDER BY s.wins DESC, s.elo_rating DESC";
            try {
                return withConnection(connection -> {
                    List<PlayerGameStats> list = new ArrayList<>();
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        ps.setString(1, playerId.toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                list.add(new PlayerGameStats(playerId,
                                        nonNull(rs.getString(2), "Player"), nonNull(rs.getString(3), CountryCatalog.EARTH),
                                        rs.getString(1), rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7),
                                        rs.getInt(8), rs.getInt(9), rs.getInt(10), rs.getLong(11)));
                            }
                        }
                    }
                    return List.copyOf(list);
                });
            } catch (SQLException ex) {
                logWarn("Failed to query player game stats: " + ex.getMessage());
                return List.of();
            }
        }, executor);
    }

    @Override
    public CompletionStage<List<PlayerGameStats>> loadLeaderboard(String gameId, LeaderboardSort sort, int limit, int offset) {
        int safeLim = Math.max(1, Math.min(50, limit));
        int safeOff = Math.max(0, offset);
        boolean overall = gameId == null || gameId.isBlank() || "overall".equalsIgnoreCase(gameId);
        return CompletableFuture.supplyAsync(() -> {
            String orderBy = switch (sort == null ? LeaderboardSort.ELO : sort) {
                case WINS -> "total_wins DESC, avg_elo DESC";
                case WINRATE -> "win_rate DESC, total_wins DESC";
                case STREAK -> "max_best_streak DESC, total_wins DESC";
                default -> "avg_elo DESC, total_wins DESC";
            };
            String sql = overall
                    ? "SELECT s.player_uuid, p.player_name, p.country_code, SUM(s.wins) AS total_wins, SUM(s.losses) AS total_losses, "
                    + "SUM(s.draws) AS total_draws, SUM(s.games_played) AS total_played, "
                    + "ROUND(AVG(s.elo_rating)) AS avg_elo, MAX(s.win_streak) AS cur_streak, "
                    + "MAX(s.best_streak) AS max_best_streak, MAX(s.last_played) AS last_p, "
                    + "(CASE WHEN SUM(s.games_played) > 0 THEN (1.0 * SUM(s.wins) / SUM(s.games_played)) ELSE 0 END) AS win_rate "
                    + "FROM gc_player_stats s LEFT JOIN gc_players p ON p.player_uuid = s.player_uuid "
                    + "GROUP BY s.player_uuid, p.player_name, p.country_code "
                    + "ORDER BY " + orderBy + " LIMIT ? OFFSET ?"
                    : "SELECT s.player_uuid, p.player_name, p.country_code, s.wins AS total_wins, s.losses AS total_losses, "
                    + "s.draws AS total_draws, s.games_played AS total_played, s.elo_rating AS avg_elo, "
                    + "s.win_streak AS cur_streak, s.best_streak AS max_best_streak, s.last_played AS last_p, "
                    + "(CASE WHEN s.games_played > 0 THEN (1.0 * s.wins / s.games_played) ELSE 0 END) AS win_rate "
                    + "FROM gc_player_stats s LEFT JOIN gc_players p ON p.player_uuid = s.player_uuid "
                    + "WHERE s.game_id=? ORDER BY " + orderBy + " LIMIT ? OFFSET ?";
            try {
                return withConnection(connection -> {
                    List<PlayerGameStats> out = new ArrayList<>();
                    try (PreparedStatement ps = connection.prepareStatement(sql)) {
                        int idx = 1;
                        if (!overall) ps.setString(idx++, gameId.toLowerCase(Locale.ROOT));
                        ps.setInt(idx++, safeLim);
                        ps.setInt(idx, safeOff);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(new PlayerGameStats(UUID.fromString(rs.getString(1)),
                                        nonNull(rs.getString(2), "Player"), nonNull(rs.getString(3), CountryCatalog.EARTH),
                                        overall ? "overall" : gameId.toLowerCase(Locale.ROOT),
                                        rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7),
                                        (int) Math.round(rs.getDouble(8)), rs.getInt(9), rs.getInt(10), rs.getLong(11)));
                            }
                        }
                    }
                    return List.copyOf(out);
                });
            } catch (SQLException ex) {
                logWarn("Failed to load leaderboard: " + ex.getMessage());
                return List.of();
            }
        }, executor);
    }

    private PlayerProfile selectProfile(Connection connection, UUID playerId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_name, country_code, country_chosen, render_mode, updated_at FROM gc_players WHERE player_uuid=?")) {
            ps.setString(1, playerId.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new PlayerProfile(playerId, nonNull(rs.getString(1), "Player"),
                        CountryCatalog.normalize(rs.getString(2)), rs.getInt(3) != 0,
                        RenderMode.parse(rs.getString(4)), rs.getLong(5));
            }
        }
    }

    public CompletionStage<Optional<PlayerProfile>> findPlayerByName(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        String query = playerName.trim();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return withConnection(connection -> {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "SELECT player_uuid, player_name, country_code, country_chosen, render_mode, updated_at "
                                    + "FROM gc_players WHERE LOWER(player_name)=LOWER(?) ORDER BY updated_at DESC LIMIT 1")) {
                        ps.setString(1, query);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) return Optional.empty();
                            return Optional.of(new PlayerProfile(
                                    UUID.fromString(rs.getString(1)),
                                    nonNull(rs.getString(2), query),
                                    CountryCatalog.normalize(rs.getString(3)),
                                    rs.getInt(4) != 0,
                                    RenderMode.parse(rs.getString(5)),
                                    rs.getLong(6)));
                        }
                    }
                });
            } catch (SQLException | IllegalArgumentException ex) {
                return Optional.empty();
            }
        }, executor);
    }

    private PlayerGameStats selectPlayerGameStats(Connection connection, UUID playerId, String gameId, boolean forUpdate) throws SQLException {
        String sql = "SELECT p.player_name, p.country_code, s.wins, s.losses, s.draws, s.games_played, "
                + "s.elo_rating, s.win_streak, s.best_streak, s.last_played "
                + "FROM gc_player_stats s LEFT JOIN gc_players p ON p.player_uuid = s.player_uuid "
                + "WHERE s.player_uuid=? AND s.game_id=?" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, playerId.toString());
            ps.setString(2, gameId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new PlayerGameStats(playerId, nonNull(rs.getString(1), "Player"),
                        nonNull(rs.getString(2), CountryCatalog.EARTH), gameId,
                        rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
                        rs.getInt(7), rs.getInt(8), rs.getInt(9), rs.getLong(10));
            }
        }
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T withConnection(SqlWork<T> work) throws SQLException {
        if (closed) throw new SQLException("GameCraft storage is closed");
        if (!mariadb) {
            synchronized (sqliteLock) {
                if (closed) throw new SQLException("GameCraft storage is closed");
                if (sqliteConnection == null || sqliteConnection.isClosed()) {
                    Connection conn = DriverManager.getConnection(jdbcUrl);
                    try (Statement st = conn.createStatement()) {
                        st.execute("PRAGMA journal_mode=WAL");
                        st.execute("PRAGMA synchronous=NORMAL");
                        st.execute("PRAGMA busy_timeout=5000");
                        st.execute("PRAGMA foreign_keys=ON");
                    }
                    sqliteConnection = conn;
                }
                return work.run(sqliteConnection);
            }
        }
        Connection conn = borrowMariaConnection();
        boolean broken = false;
        try {
            return work.run(conn);
        } catch (SQLException ex) {
            broken = true;
            throw ex;
        } finally {
            releaseMariaConnection(conn, broken);
        }
    }

    private Connection borrowMariaConnection() throws SQLException {
        while (true) {
            Connection pooled = mariaPool.pollFirst();
            if (pooled == null) break;
            try {
                if (!pooled.isClosed() && pooled.isValid(2)) {
                    return pooled;
                }
            } catch (SQLException ignored) { }
            try { pooled.close(); } catch (SQLException ignored) { }
        }
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private void releaseMariaConnection(Connection conn, boolean broken) {
        if (conn == null) return;
        if (broken || closed || mariaPool.size() >= MAX_MARIADB_POOL) {
            try { conn.close(); } catch (SQLException ignored) { }
            return;
        }
        try {
            if (!conn.getAutoCommit()) conn.setAutoCommit(true);
            mariaPool.offerFirst(conn);
        } catch (SQLException ignored) {
            try { conn.close(); } catch (SQLException ignored2) { }
        }
    }

    private void logWarn(String message) {
        if (plugin != null) plugin.getLogger().warning(message);
    }

    private static String nonNull(String s, String fallback) {
        return (s == null || s.isBlank()) ? fallback : s;
    }

    private static String trimName(String name) {
        return name.length() > 32 ? name.substring(0, 32) : name;
    }

    private static String checkedNamespace(String value) {
        if (value == null || !value.matches("[a-z][a-z0-9-]{0,63}")) {
            throw new IllegalArgumentException("Namespace must be lowercase alphanumeric/hyphen and at most 64 chars");
        }
        return value;
    }

    private static String checkedKey(String value) {
        if (value == null || value.isBlank() || value.length() > 191) {
            throw new IllegalArgumentException("Storage key must contain 1-191 characters");
        }
        return value;
    }

    @Override
    public void close() {
        closed = true;
        synchronized (sqliteLock) {
            if (sqliteConnection != null) {
                try { sqliteConnection.close(); } catch (SQLException ignored) { }
                sqliteConnection = null;
            }
        }
        Connection c;
        while ((c = mariaPool.pollFirst()) != null) {
            try { c.close(); } catch (SQLException ignored) { }
        }
        profileCache.clear();
    }
}
