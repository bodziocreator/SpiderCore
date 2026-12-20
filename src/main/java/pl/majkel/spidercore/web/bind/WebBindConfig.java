package pl.majkel.spidercore.web.bind;

public record WebBindConfig(boolean enabled, double maxRange, int durationTicks, int cooldownTicks,
                            int maxTargetsPerPlayer, int maxActiveTargets, boolean surfacePinEnabled,
                            double maxPinDistance, boolean allowPlayers, boolean allowBosses,
                            boolean requireLineOfSight) {}
