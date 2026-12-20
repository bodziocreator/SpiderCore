package pl.majkel.spidercore.ability.powers;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import pl.majkel.spidercore.ability.agility.EnhancedAgilityService;
import pl.majkel.spidercore.ability.strength.SuperhumanStrengthService;
import pl.majkel.spidercore.core.SpiderModule;

/** Opt-in in-memory sampling for isolated performance runs. */
public final class SuperhumanTimings implements SpiderModule, Listener {
    private static final int CAPACITY = 70_000;
    private final JavaPlugin plugin;
    private final EnhancedAgilityService agility;
    private final SuperhumanStrengthService strength;
    private final Path output;
    private final List<Sample> samples = new ArrayList<>();

    public SuperhumanTimings(JavaPlugin plugin, EnhancedAgilityService agility, SuperhumanStrengthService strength,
                            Path output) {
        this.plugin = plugin;
        this.agility = agility;
        this.strength = strength;
        this.output = output;
    }

    @Override public String id() { return "superhuman-timings"; }
    @Override public Set<String> dependencies() { return Set.of("agility", "strength"); }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTick(ServerTickEndEvent event) {
        var agilitySample = agility.drainMetrics();
        long combat = strength.drainCombatNanos();
        if (samples.size() < CAPACITY) {
            samples.add(new Sample(event.getTickNumber(), combat, agilitySample, event.getTickDuration()));
        }
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        try (var writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            writer.write("tick,combat_ns,agility_ns,air_control_ns,modifiers,errors,paper_tick_ms\n");
            for (var sample : samples) {
                var measured = sample.agility();
                writer.write(sample.tick() + "," + sample.combat() + "," + measured.reconcileNanos() + ","
                        + measured.airControlNanos() + "," + measured.activeModifiers() + "," + measured.errors()
                        + "," + sample.paperMillis() + "\n");
            }
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not write Superhuman timing samples to " + output, failure);
        }
    }

    private record Sample(int tick, long combat, EnhancedAgilityService.TickMetrics agility, double paperMillis) {}
}
