package pl.majkel.spidercore.data;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import pl.majkel.spidercore.ability.powers.SpiderPowerState;

public record SpiderPlayer(
        UUID uuid,
        Instant createdAt,
        Set<String> unlockedAbilities,
        boolean spiderSenseEnabled,
        Map<String, Long> usageStats,
        int schemaVersion,
        long revision,
        SpiderPowerState powerState
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public SpiderPlayer {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(powerState, "powerState");
        unlockedAbilities = Set.copyOf(unlockedAbilities);
        usageStats = Map.copyOf(usageStats);
        if (unlockedAbilities.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Unlocked ability keys cannot be blank.");
        }
        if (usageStats.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 0)) {
            throw new IllegalArgumentException("Usage statistics require nonblank keys and nonnegative counts.");
        }
        if (schemaVersion < 1 || revision < 0) {
            throw new IllegalArgumentException("Invalid profile schema version or revision.");
        }
    }

    public SpiderPlayer(UUID uuid, Instant createdAt, Set<String> unlockedAbilities, boolean spiderSenseEnabled,
                        Map<String, Long> usageStats, int schemaVersion, long revision) {
        this(uuid, createdAt, unlockedAbilities, spiderSenseEnabled, usageStats, schemaVersion, revision,
                SpiderPowerState.DEFAULT);
    }

    public SpiderPlayer withPowerState(SpiderPowerState preferences) {
        if (powerState.equals(preferences)) {
            return this;
        }
        return new SpiderPlayer(uuid, createdAt, unlockedAbilities, spiderSenseEnabled, usageStats,
                schemaVersion, Math.incrementExact(revision), preferences);
    }

    public static SpiderPlayer create(UUID uuid, Instant createdAt, boolean spiderSenseEnabled) {
        return new SpiderPlayer(uuid, createdAt, Set.of(), spiderSenseEnabled, Map.of(), CURRENT_SCHEMA_VERSION, 0);
    }
}
