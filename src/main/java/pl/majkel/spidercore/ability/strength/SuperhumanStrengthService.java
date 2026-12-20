package pl.majkel.spidercore.ability.strength;

import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.core.SpiderModule;

public final class SuperhumanStrengthService implements SpiderModule {
    private final JavaPlugin plugin;
    private final StrengthCombatListener combat;

    public SuperhumanStrengthService(JavaPlugin plugin, Supplier<StrengthConfig> config, BooleanSupplier pvpEnabled,
                                    Predicate<Player> active) {
        this.plugin = plugin;
        this.combat = new StrengthCombatListener(config, pvpEnabled, active, () -> plugin.getServer().getCurrentTick());
    }

    @Override public String id() { return "strength"; }

    @Override public Set<String> dependencies() { return Set.of("configuration", "players"); }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(combat, plugin);
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(combat);
        combat.clear();
    }

    /** Returns and resets the measured listener CPU time on the server thread. */
    public long drainCombatNanos() {
        return combat.drainCombatNanos();
    }
}
