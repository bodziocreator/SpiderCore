package pl.majkel.spidercore.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.JDBC;
import pl.majkel.spidercore.ability.powers.SpiderPowerState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@Timeout(15)
class SqlitePlayerRepositoryTest {
    @TempDir
    Path directory;

    @Test
    void createsMigratedDatabaseWithWalAndForeignKeyDefinitions() throws Exception {
        Path database = directory.resolve("plugins/SpiderCore/profiles.db");
        try (var repository = new SqlitePlayerRepository(database, 500)) {
            repository.initialize().join();
            repository.initialize().join();
        }

        assertTrue(Files.isRegularFile(database));
        try (var connection = connect(database); var statement = connection.createStatement()) {
            try (var result = statement.executeQuery("PRAGMA user_version")) {
                assertTrue(result.next());
                assertEquals(2, result.getInt(1));
            }
            try (var result = statement.executeQuery("PRAGMA journal_mode")) {
                assertTrue(result.next());
                assertEquals("wal", result.getString(1));
            }
            try (var result = statement.executeQuery("PRAGMA foreign_key_list(unlocked_abilities)")) {
                assertTrue(result.next());
                assertEquals("player_profiles", result.getString("table"));
                assertEquals("CASCADE", result.getString("on_delete"));
            }
            try (var result = statement.executeQuery("PRAGMA foreign_key_list(power_usage)")) {
                assertTrue(result.next());
                assertEquals("player_profiles", result.getString("table"));
                assertEquals("CASCADE", result.getString("on_delete"));
            }
        }
    }

    @Test
    void createsMissingProfileAndRetainsItAcrossReopen() {
        Path database = directory.resolve("profiles.db");
        UUID id = UUID.randomUUID();
        SpiderPlayer updated;
        try (var repository = open(database)) {
            SpiderPlayer initial = repository.loadOrCreate(id, true).join();
            assertEquals(id, initial.uuid());
            assertTrue(initial.spiderSenseEnabled());
            assertTrue(initial.unlockedAbilities().isEmpty());
            assertTrue(initial.usageStats().isEmpty());
            assertEquals(1, initial.schemaVersion());
            assertEquals(0, initial.revision());
            assertEquals(initial, repository.loadOrCreate(id, false).join());

            var abilities = new HashSet<>(Set.of("web_swing"));
            var stats = new HashMap<>(Map.of("web_swing", 7L));
            updated = new SpiderPlayer(id, initial.createdAt(), abilities, false, stats, 1, 1);
            repository.save(updated).join();
            abilities.clear();
            stats.clear();
        }
        try (var repository = open(database)) {
            SpiderPlayer reloaded = repository.loadOrCreate(id, true).join();
            assertEquals(updated, reloaded);
            assertEquals(Set.of("web_swing"), reloaded.unlockedAbilities());
            assertEquals(Map.of("web_swing", 7L), reloaded.usageStats());
            assertFalse(reloaded.spiderSenseEnabled());
        }
    }

    @Test
    void ignoresOlderAndEqualSnapshotsAndReplacesRemovedChildRows() {
        Path database = directory.resolve("profiles.db");
        UUID id = UUID.randomUUID();
        try (var repository = open(database)) {
            SpiderPlayer initial = repository.loadOrCreate(id, false).join();
            var older = new SpiderPlayer(id, initial.createdAt(), Set.of("web_bind"), false,
                    Map.of("web_bind", 4L), 1, 1);
            var latest = new SpiderPlayer(id, initial.createdAt(), Set.of(), true, Map.of(), 1, 2);
            var equal = new SpiderPlayer(id, initial.createdAt(), Set.of("web_swing"), false, Map.of(), 1, 2);
            repository.save(older).join();
            repository.save(latest).join();
            repository.save(older).join();
            repository.save(equal).join();
            assertEquals(latest, repository.loadOrCreate(id, false).join());
        }
    }

    @Test
    void drainsAcceptedWritesAndRejectsNewOperationsDuringClose() {
        Path database = directory.resolve("profiles.db");
        UUID id = UUID.randomUUID();
        var repository = open(database);
        SpiderPlayer latest;
        try (repository) {
            SpiderPlayer initial = repository.loadOrCreate(id, false).join();
            var older = new SpiderPlayer(id, initial.createdAt(), Set.of(), false, Map.of("web_swing", 40L), 1, 1);
            latest = new SpiderPlayer(id, initial.createdAt(), Set.of(), false, Map.of("web_swing", 41L), 1, 2);
            var firstWrite = repository.save(older);
            var finalWrite = repository.save(latest);
            repository.close();
            assertTrue(firstWrite.isDone());
            assertTrue(finalWrite.isDone());
            firstWrite.join();
            finalWrite.join();
            var failure = assertThrows(CompletionException.class, () -> repository.loadOrCreate(id, false).join());
            assertInstanceOf(IllegalStateException.class, failure.getCause());
        }

        try (var reloaded = open(database)) {
            assertEquals(latest, reloaded.loadOrCreate(id, false).join());
        }
    }

    @Test
    void reportsConnectionFailureAndClosesRepository() throws IOException {
        Path file = Files.createFile(directory.resolve("file"));
        try (var repository = new SqlitePlayerRepository(file.resolve("profiles.db"), 500)) {
            var failure = assertThrows(CompletionException.class, () -> repository.initialize().join());
            assertInstanceOf(IOException.class, failure.getCause());
            var loadFailure = assertThrows(CompletionException.class,
                    () -> repository.loadOrCreate(UUID.randomUUID(), true).join());
            assertInstanceOf(SQLException.class, loadFailure.getCause());
        }
    }

    @Test
    void refusesFutureDatabaseSchema() throws SQLException {
        Path database = directory.resolve("future.db");
        try (var connection = connect(database); var statement = connection.createStatement()) {
            statement.execute("PRAGMA user_version = 3");
        }
        try (var repository = new SqlitePlayerRepository(database, 500)) {
            var failure = assertThrows(CompletionException.class, () -> repository.initialize().join());
            assertTrue(failure.getCause().getMessage().contains("schema version: 3"));
        }
    }

    @Test
    void migratesExistingProfilesWithoutLosingDataOrPinningServerDefaults() throws SQLException {
        Path database = directory.resolve("stage4b.sqlite");
        UUID id = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
        createLegacyProfile(database, id);

        SpiderPlayer updated;
        try (var repository = open(database)) {
            SpiderPlayer profile = repository.loadOrCreate(id, true).join();
            assertEquals(Instant.EPOCH, profile.createdAt());
            assertFalse(profile.spiderSenseEnabled());
            assertEquals(7, profile.revision());
            assertEquals(Set.of("web_swing"), profile.unlockedAbilities());
            assertEquals(Map.of("web_swing", 123L), profile.usageStats());
            assertEquals(SpiderPowerState.DEFAULT, profile.powerState());
            assertFalse(profile.powerState().enabled(false));
            assertTrue(profile.powerState().enabled(true));

            updated = profile.withPowerState(new SpiderPowerState(false, false, true));
            repository.save(updated).join();
            repository.save(profile).join();
        }
        try (var reopened = open(database)) {
            assertEquals(updated, reopened.loadOrCreate(id, false).join());
        }
    }

    @Test
    void rollsBackAnIncompleteMigrationAndKeepsTheOriginalVersion() throws SQLException {
        Path database = directory.resolve("partial.sqlite");
        UUID id = UUID.randomUUID();
        createLegacyProfile(database, id);
        try (var connection = connect(database); var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE player_profiles ADD COLUMN powers_strength INTEGER");
        }
        try (var repository = new SqlitePlayerRepository(database, 500)) {
            assertThrows(CompletionException.class, () -> repository.initialize().join());
        }
        try (var connection = connect(database); var statement = connection.createStatement()) {
            try (var version = statement.executeQuery("PRAGMA user_version")) {
                assertTrue(version.next());
                assertEquals(1, version.getInt(1));
            }
            assertThrows(SQLException.class,
                    () -> statement.executeQuery("SELECT powers_enabled FROM player_profiles"));
            try (var profile = statement.executeQuery("SELECT uuid FROM player_profiles")) {
                assertTrue(profile.next());
                assertEquals(id.toString(), profile.getString(1));
            }
        }
    }

    private static void createLegacyProfile(Path database, UUID id) throws SQLException {
        try (var connection = connect(database); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE player_profiles (
                        uuid TEXT NOT NULL PRIMARY KEY, created_at TEXT NOT NULL, spider_sense INTEGER NOT NULL,
                        schema_version INTEGER NOT NULL, revision INTEGER NOT NULL
                    ) STRICT
                    """);
            statement.execute("""
                    CREATE TABLE unlocked_abilities (
                        player_uuid TEXT NOT NULL REFERENCES player_profiles(uuid) ON DELETE CASCADE,
                        ability TEXT NOT NULL, PRIMARY KEY (player_uuid, ability)
                    ) STRICT
                    """);
            statement.execute("""
                    CREATE TABLE power_usage (
                        player_uuid TEXT NOT NULL REFERENCES player_profiles(uuid) ON DELETE CASCADE,
                        power TEXT NOT NULL, amount INTEGER NOT NULL, PRIMARY KEY (player_uuid, power)
                    ) STRICT
                    """);
            statement.execute("PRAGMA user_version = 1");
            try (var profile = connection.prepareStatement("INSERT INTO player_profiles VALUES (?, ?, 0, 1, 7)");
                 var ability = connection.prepareStatement("INSERT INTO unlocked_abilities VALUES (?, 'web_swing')");
                 var usage = connection.prepareStatement("INSERT INTO power_usage VALUES (?, 'web_swing', 123)")) {
                profile.setString(1, id.toString());
                profile.setString(2, Instant.EPOCH.toString());
                profile.executeUpdate();
                ability.setString(1, id.toString());
                ability.executeUpdate();
                usage.setString(1, id.toString());
                usage.executeUpdate();
            }
        }
    }

    @Test
    void rejectsMissingTablesInAnAlreadyVersionedDatabase() throws SQLException {
        Path file = directory.resolve("incomplete.sqlite");
        try (var connection = connect(file);
             var statement = connection.createStatement()) {
            statement.execute("PRAGMA user_version = 1");
        }
        try (SqlitePlayerRepository repository = new SqlitePlayerRepository(file, 1000)) {
            var failure = assertThrows(CompletionException.class, () -> repository.initialize().join());
            assertTrue(failure.getCause().getMessage().contains("Incomplete SpiderCore database schema"));
        }
    }

    @Test
    void neverEnablesAutocommitAfterAFailedRollback() throws SQLException {
        var connection = mock(Connection.class);
        var writeFailure = new SQLException("write failure");
        var rollbackFailure = new SQLException("rollback failure");
        doThrow(rollbackFailure).when(connection).rollback();
        var failure = assertThrows(SqliteSchema.BrokenTransactionException.class,
                () -> SqliteSchema.transaction(connection, () -> {
                    throw writeFailure;
                }));
        assertEquals(writeFailure, failure.getCause());
        assertEquals(rollbackFailure, writeFailure.getSuppressed()[0]);
        verify(connection, never()).setAutoCommit(true);
        verify(connection, never()).commit();
    }

    @Test
    void rejectsInvalidProfileIdsAndDoesNotReplaceCorruptData() throws SQLException {
        Path database = directory.resolve("corrupt.db");
        UUID id = UUID.randomUUID();
        try (var repository = open(database)) {
            assertThrows(NullPointerException.class, () -> repository.loadOrCreate(null, true));
            repository.loadOrCreate(id, true).join();
        }
        try (var connection = connect(database);
             var statement = connection.prepareStatement("UPDATE player_profiles SET uuid = ? WHERE uuid = ?")) {
            statement.setString(1, "z0000000-0000-0000-0000-000000000000");
            statement.setString(2, id.toString());
            assertThrows(SQLException.class, statement::executeUpdate);
        }
        try (var connection = connect(database);
             var statement = connection.prepareStatement("UPDATE player_profiles SET created_at = ? WHERE uuid = ?")) {
            statement.setString(1, "invalid-instant");
            statement.setString(2, id.toString());
            assertEquals(1, statement.executeUpdate());
        }
        try (var repository = open(database)) {
            var failure = assertThrows(CompletionException.class, () -> repository.loadOrCreate(id, false).join());
            assertInstanceOf(SQLException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains(id.toString()));
            assertTrue(repository.loadOrCreate(UUID.randomUUID(), true).join().spiderSenseEnabled());
        }
        try (var connection = connect(database);
             var statement = connection.prepareStatement("SELECT created_at FROM player_profiles WHERE uuid = ?")) {
            statement.setString(1, id.toString());
            try (var result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals("invalid-instant", result.getString(1));
            }
        }
    }

    @Test
    void rejectsInvalidProfileValuesBeforeSendingThemToSqlite() {
        UUID id = UUID.randomUUID();
        Instant createdAt = Instant.now();
        assertThrows(IllegalArgumentException.class,
                () -> new SpiderPlayer(id, createdAt, Set.of(), false, Map.of("web", -1L), 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new SpiderPlayer(id, createdAt, Set.of(" "), false, Map.of(), 1, 0));
    }

    @Test
    void rollsBackEntireProfileWhenAChildWriteFails() throws SQLException {
        Path database = directory.resolve("rollback.db");
        UUID id = UUID.randomUUID();
        try (var repository = open(database)) {
            SpiderPlayer initial = repository.loadOrCreate(id, false).join();
            try (var connection = connect(database); var statement = connection.createStatement()) {
                statement.execute("""
                        CREATE TRIGGER reject_test_usage BEFORE INSERT ON power_usage
                        WHEN NEW.amount > 100
                        BEGIN
                            SELECT RAISE(FAIL, 'test write failure');
                        END
                        """);
            }
            var invalid = new SpiderPlayer(id, initial.createdAt(), Set.of("web_swing"), true,
                    Map.of("web_swing", 101L), 1, 1);
            assertThrows(CompletionException.class, () -> repository.save(invalid).join());
            assertEquals(initial, repository.loadOrCreate(id, false).join());

            var valid = new SpiderPlayer(id, initial.createdAt(), Set.of("web_swing"), true,
                    Map.of("web_swing", 100L), 1, 1);
            repository.save(valid).join();
            assertEquals(valid, repository.loadOrCreate(id, false).join());
        }
    }

    private static SqlitePlayerRepository open(Path database) {
        var repository = new SqlitePlayerRepository(database, 500);
        try {
            repository.initialize().join();
            return repository;
        } catch (RuntimeException | Error failure) {
            repository.close();
            throw failure;
        }
    }

    private static Connection connect(Path database) throws SQLException {
        return new JDBC().connect("jdbc:sqlite:" + database.toAbsolutePath(), new Properties());
    }
}
