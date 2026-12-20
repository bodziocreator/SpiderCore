package pl.majkel.spidercore.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.sqlite.JDBC;
import pl.majkel.spidercore.ability.powers.SpiderPowerState;

public final class SqlitePlayerRepository implements PlayerRepository, AutoCloseable {
    private final Path databaseFile;
    private final int busyTimeoutMillis;
    private final ExecutorService executor;

    private volatile Thread worker;
    // The executor owns the connection. Public methods enqueue operations.
    private Connection connection;
    private boolean connectionUsable;
    private CompletableFuture<Void> closing;

    public SqlitePlayerRepository(Path databaseFile, int busyTimeoutMillis) {
        this.databaseFile = Objects.requireNonNull(databaseFile, "databaseFile").toAbsolutePath().normalize();
        if (busyTimeoutMillis < 1) {
            throw new IllegalArgumentException("The SQLite busy timeout must be positive.");
        }
        this.busyTimeoutMillis = busyTimeoutMillis;
        this.executor = Executors.newSingleThreadExecutor(task -> {
            var thread = new Thread(task, "SpiderCore-SQLite");
            worker = thread;
            return thread;
        });
    }

    public CompletableFuture<Void> initialize() {
        return submit(() -> {
            if (connection != null && !connection.isClosed()) {
                requireConnection();
                return null;
            }
            Files.createDirectories(databaseFile.getParent());
            Connection opened = new JDBC().connect("jdbc:sqlite:" + databaseFile, new Properties());
            connection = opened;
            try {
                configure(opened);
                SqliteSchema.migrate(opened);
                connectionUsable = true;
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    opened.close();
                    connection = null;
                } catch (SQLException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<SpiderPlayer> loadOrCreate(UUID id, boolean defaultSpiderSense) {
        Objects.requireNonNull(id, "id");
        return submit(() -> {
            Connection database = requireConnection();
            return transact(database, () -> {
                SpiderPlayer existing = readProfile(database, id);
                if (existing != null) {
                    return existing;
                }
                SpiderPlayer created = SpiderPlayer.create(id, Instant.now(), defaultSpiderSense);
                writeProfileRow(database, created);
                return created;
            });
        });
    }

    @Override
    public CompletableFuture<Void> save(SpiderPlayer profile) {
        Objects.requireNonNull(profile, "profile");
        return submit(() -> {
            if (profile.schemaVersion() != SpiderPlayer.CURRENT_SCHEMA_VERSION) {
                throw new SQLException("Unsupported SpiderCore profile schema version: " + profile.schemaVersion());
            }
            Connection database = requireConnection();
            return transact(database, () -> {
                if (writeProfileRow(database, profile)) {
                    writeAbilities(database, profile);
                    writeUsage(database, profile);
                }
                return null;
            });
        });
    }

    @Override
    public void close() {
        if (Thread.currentThread() == worker) {
            throw new IllegalStateException("SQLite cannot be closed from its own worker.");
        }
        beginClose().join();
    }

    private synchronized CompletableFuture<Void> beginClose() {
        if (closing == null) {
            closing = CompletableFuture.runAsync(() -> {
                try {
                    if (connection != null) {
                        connection.close();
                    }
                } catch (SQLException failure) {
                    throw new CompletionException(failure);
                } finally {
                    connection = null;
                }
            }, executor);
            executor.shutdown();
        }
        return closing;
    }

    private synchronized <T> CompletableFuture<T> submit(DatabaseWork<T> task) {
        if (closing != null) {
            return CompletableFuture.failedFuture(new IllegalStateException("SQLite repository is closed."));
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.run();
            } catch (IOException | SQLException failure) {
                throw new CompletionException(failure);
            }
        }, executor).copy();
    }

    private Connection requireConnection() throws SQLException {
        if (!connectionUsable || connection == null || connection.isClosed()) {
            throw new SQLException("SQLite repository is unavailable. Check the database initialization result.");
        }
        return connection;
    }

    private <T> T transact(Connection database, SqliteSchema.SqlWork<T> work) throws SQLException {
        try {
            return SqliteSchema.transaction(database, work);
        } catch (SqliteSchema.BrokenTransactionException failure) {
            connectionUsable = false;
            throw failure;
        }
    }

    private void configure(Connection database) throws SQLException {
        try (var statement = database.createStatement()) {
            statement.execute("PRAGMA busy_timeout = " + busyTimeoutMillis);
            statement.execute("PRAGMA foreign_keys = ON");
            try (var journalMode = statement.executeQuery("PRAGMA journal_mode = WAL")) {
                if (!journalMode.next() || !"wal".equalsIgnoreCase(journalMode.getString(1))) {
                    throw new SQLException("SQLite could not enable WAL for " + databaseFile);
                }
            }
        }
    }

    private static SpiderPlayer readProfile(Connection database, UUID id) throws SQLException {
        try (var statement = database.prepareStatement("""
                SELECT created_at, spider_sense, schema_version, revision, powers_enabled, powers_strength, powers_agility
                FROM player_profiles
                WHERE uuid = ?
                """)) {
            statement.setString(1, id.toString());
            try (var row = statement.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                int version = row.getInt("schema_version");
                if (version != SpiderPlayer.CURRENT_SCHEMA_VERSION) {
                    throw new SQLException("Unsupported profile schema version " + version + " for " + id);
                }
                try {
                    Boolean enabled = row.getBoolean("powers_enabled");
                    if (row.wasNull()) {
                        enabled = null;
                    }
                    var powerState = new SpiderPowerState(enabled, row.getBoolean("powers_strength"),
                            row.getBoolean("powers_agility"));
                    return new SpiderPlayer(id, Instant.parse(row.getString("created_at")),
                            readAbilities(database, id), row.getBoolean("spider_sense"), readUsage(database, id),
                            version, row.getLong("revision"), powerState);
                } catch (DateTimeParseException | IllegalArgumentException invalid) {
                    throw new SQLException("Invalid SpiderCore profile data for " + id, invalid);
                }
            }
        }
    }

    private static HashSet<String> readAbilities(Connection database, UUID id) throws SQLException {
        var abilities = new HashSet<String>();
        try (var statement = database.prepareStatement(
                "SELECT ability FROM unlocked_abilities WHERE player_uuid = ?")) {
            statement.setString(1, id.toString());
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    abilities.add(rows.getString(1));
                }
            }
        }
        return abilities;
    }

    private static HashMap<String, Long> readUsage(Connection database, UUID id) throws SQLException {
        var usage = new HashMap<String, Long>();
        try (var statement = database.prepareStatement(
                "SELECT power, amount FROM power_usage WHERE player_uuid = ?")) {
            statement.setString(1, id.toString());
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    usage.put(rows.getString(1), rows.getLong(2));
                }
            }
        }
        return usage;
    }

    private static boolean writeProfileRow(Connection database, SpiderPlayer profile) throws SQLException {
        try (var statement = database.prepareStatement("""
                INSERT INTO player_profiles(uuid, created_at, spider_sense, schema_version, revision,
                    powers_enabled, powers_strength, powers_agility)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET
                    spider_sense = excluded.spider_sense,
                    schema_version = excluded.schema_version,
                    revision = excluded.revision,
                    powers_enabled = excluded.powers_enabled,
                    powers_strength = excluded.powers_strength,
                    powers_agility = excluded.powers_agility
                WHERE excluded.revision > player_profiles.revision
                """)) {
            statement.setString(1, profile.uuid().toString());
            statement.setString(2, profile.createdAt().toString());
            statement.setBoolean(3, profile.spiderSenseEnabled());
            statement.setInt(4, profile.schemaVersion());
            statement.setLong(5, profile.revision());
            SpiderPowerState powers = profile.powerState();
            if (powers.enabledOverride() == null) {
                statement.setNull(6, Types.INTEGER);
            } else {
                statement.setBoolean(6, powers.enabledOverride());
            }
            statement.setBoolean(7, powers.strength());
            statement.setBoolean(8, powers.agility());
            return statement.executeUpdate() == 1;
        }
    }

    private static void writeAbilities(Connection database, SpiderPlayer profile) throws SQLException {
        deleteForPlayer(database, "DELETE FROM unlocked_abilities WHERE player_uuid = ?", profile.uuid());
        if (profile.unlockedAbilities().isEmpty()) {
            return;
        }
        try (var statement = database.prepareStatement(
                "INSERT INTO unlocked_abilities(player_uuid, ability) VALUES (?, ?)")) {
            statement.setString(1, profile.uuid().toString());
            for (String ability : profile.unlockedAbilities()) {
                statement.setString(2, ability);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void writeUsage(Connection database, SpiderPlayer profile) throws SQLException {
        deleteForPlayer(database, "DELETE FROM power_usage WHERE player_uuid = ?", profile.uuid());
        if (profile.usageStats().isEmpty()) {
            return;
        }
        try (var statement = database.prepareStatement(
                "INSERT INTO power_usage(player_uuid, power, amount) VALUES (?, ?, ?)")) {
            statement.setString(1, profile.uuid().toString());
            for (var entry : profile.usageStats().entrySet()) {
                statement.setString(2, entry.getKey());
                statement.setLong(3, entry.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void deleteForPlayer(Connection database, String sql, UUID id) throws SQLException {
        try (var statement = database.prepareStatement(sql)) {
            statement.setString(1, id.toString());
            statement.executeUpdate();
        }
    }

    @FunctionalInterface
    private interface DatabaseWork<T> {
        T run() throws IOException, SQLException;
    }
}
