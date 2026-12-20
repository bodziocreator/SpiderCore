package pl.majkel.spidercore.data;

import java.sql.Connection;
import java.sql.SQLException;

final class SqliteSchema {
    static final int CURRENT_VERSION = 2;

    private SqliteSchema() {
    }

    static void migrate(Connection connection) throws SQLException {
        int version;
        try (var statement = connection.createStatement();
             var row = statement.executeQuery("PRAGMA user_version")) {
            if (!row.next()) {
                throw new SQLException("SQLite did not return the database schema version.");
            }
            version = row.getInt(1);
        }
        if (version < 0 || version > CURRENT_VERSION) {
            throw new SQLException("Unsupported SpiderCore database schema version: " + version);
        }
        if (version == 0) {
            transaction(connection, () -> {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("""
                            CREATE TABLE player_profiles (
                                uuid TEXT PRIMARY KEY NOT NULL CHECK (
                                    length(uuid) = 36
                                    AND substr(uuid, 9, 1) = '-' AND substr(uuid, 14, 1) = '-'
                                    AND substr(uuid, 19, 1) = '-' AND substr(uuid, 24, 1) = '-'
                                    AND length(replace(uuid, '-', '')) = 32
                                    AND replace(uuid, '-', '') NOT GLOB '*[^0-9a-f]*'
                                ),
                                created_at TEXT NOT NULL,
                                spider_sense INTEGER NOT NULL CHECK (spider_sense IN (0, 1)),
                                schema_version INTEGER NOT NULL CHECK (schema_version >= 1),
                                revision INTEGER NOT NULL CHECK (revision >= 0)
                            ) STRICT
                            """);
                    statement.executeUpdate("""
                            CREATE TABLE unlocked_abilities (
                                player_uuid TEXT NOT NULL REFERENCES player_profiles(uuid) ON DELETE CASCADE,
                                ability TEXT NOT NULL CHECK (length(ability) > 0),
                                PRIMARY KEY (player_uuid, ability)
                            ) STRICT
                            """);
                    statement.executeUpdate("""
                            CREATE TABLE power_usage (
                                player_uuid TEXT NOT NULL REFERENCES player_profiles(uuid) ON DELETE CASCADE,
                                power TEXT NOT NULL CHECK (length(power) > 0),
                                amount INTEGER NOT NULL CHECK (amount >= 0),
                                PRIMARY KEY (player_uuid, power)
                            ) STRICT
                            """);
                    statement.executeUpdate("PRAGMA user_version = 1");
                }
                return null;
            });
        }

        if (version < 2) {
            validateTables(connection, false);
            transaction(connection, () -> {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("""
                            ALTER TABLE player_profiles ADD COLUMN powers_enabled INTEGER
                            CHECK (powers_enabled IN (0, 1))
                            """);
                    statement.executeUpdate("""
                            ALTER TABLE player_profiles ADD COLUMN powers_strength INTEGER NOT NULL DEFAULT 1
                            CHECK (powers_strength IN (0, 1))
                            """);
                    statement.executeUpdate("""
                            ALTER TABLE player_profiles ADD COLUMN powers_agility INTEGER NOT NULL DEFAULT 1
                            CHECK (powers_agility IN (0, 1))
                            """);
                    statement.executeUpdate("PRAGMA user_version = 2");
                }
                return null;
            });
        }
        validateTables(connection, true);
    }

    private static void validateTables(Connection connection, boolean includePowers) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute("SELECT uuid, created_at, spider_sense, schema_version, revision FROM player_profiles LIMIT 0");
            statement.execute("SELECT player_uuid, ability FROM unlocked_abilities LIMIT 0");
            statement.execute("SELECT player_uuid, power, amount FROM power_usage LIMIT 0");
            if (includePowers) {
                statement.execute("SELECT powers_enabled, powers_strength, powers_agility FROM player_profiles LIMIT 0");
            }
        } catch (SQLException failure) {
            throw new SQLException("Incomplete SpiderCore database schema", failure);
        }
    }

    static <T> T transaction(Connection connection, SqlWork<T> work) throws SQLException {
        try {
            connection.setAutoCommit(false);
        } catch (SQLException failure) {
            throw new BrokenTransactionException(failure);
        }
        T result;
        try {
            result = work.run();
            connection.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.rollback();
                connection.setAutoCommit(true);
            } catch (SQLException recoveryFailure) {
                failure.addSuppressed(recoveryFailure);
                throw new BrokenTransactionException(failure);
            }
            throw failure;
        }
        try {
            connection.setAutoCommit(true);
        } catch (SQLException failure) {
            throw new BrokenTransactionException(failure);
        }
        return result;
    }

    static final class BrokenTransactionException extends SQLException {
        private BrokenTransactionException(Throwable cause) {
            super("Could not restore a clean SQLite transaction state", cause);
        }
    }

    @FunctionalInterface
    interface SqlWork<T> {
        T run() throws SQLException;
    }
}
