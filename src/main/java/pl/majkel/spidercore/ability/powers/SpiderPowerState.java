package pl.majkel.spidercore.ability.powers;

/** Persistent preferences for the passive abilities. Null inherits the server default. */
public record SpiderPowerState(Boolean enabledOverride, boolean strength, boolean agility) {
    public static final SpiderPowerState DEFAULT = new SpiderPowerState(null, true, true);

    public boolean enabled(boolean configuredDefault) {
        return enabledOverride == null ? configuredDefault : enabledOverride;
    }

    public SpiderPowerState withEnabled(boolean enabled) {
        return new SpiderPowerState(enabled, strength, agility);
    }

    public SpiderPowerState withStrength(boolean enabled) {
        return new SpiderPowerState(enabledOverride, enabled, agility);
    }

    public SpiderPowerState withAgility(boolean enabled) {
        return new SpiderPowerState(enabledOverride, strength, enabled);
    }
}
