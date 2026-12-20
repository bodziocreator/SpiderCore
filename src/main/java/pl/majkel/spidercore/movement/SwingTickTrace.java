package pl.majkel.spidercore.movement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Opt-in diagnostics for controlled server runs. Keeps disk I/O off the tick path. */
final class SwingTickTrace {
    private static final int CAPACITY = 70_000;
    private final Path output;
    private final List<Tick> ticks = new ArrayList<>();

    private SwingTickTrace(Path output) {
        this.output = output;
    }

    static SwingTickTrace configured() {
        String path = System.getProperty("spidercore.swing.metrics");
        return path == null || path.isBlank() ? null : new SwingTickTrace(Path.of(path));
    }

    void sample(int tick, int sessions, long controller, long physics, long visual, int particles,
                int failures, int unexpectedEnds, double paperMillis) {
        if (ticks.size() < CAPACITY) {
            ticks.add(new Tick(tick, sessions, controller, physics, visual, particles, failures, unexpectedEnds, paperMillis));
        }
    }

    void write(Logger logger) {
        try (var writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            writer.write("tick,sessions,controller_ns,physics_ns,visual_ns,particles,failures,unexpected_ends,paper_tick_ms\n");
            for (Tick tick : ticks) {
                writer.write(tick.id() + "," + tick.sessions() + "," + tick.controller() + "," + tick.physics() + ","
                        + tick.visual() + "," + tick.particles() + "," + tick.failures() + "," + tick.unexpectedEnds()
                        + "," + tick.paperMillis() + "\n");
            }
        } catch (IOException failure) {
            logger.log(Level.WARNING, "Could not write swing tick trace to " + output, failure);
        }
        if (ticks.size() == CAPACITY) {
            logger.warning("Swing tick trace reached its sample limit");
        }
    }

    private record Tick(int id, int sessions, long controller, long physics, long visual, int particles, int failures,
                        int unexpectedEnds, double paperMillis) {}
}
