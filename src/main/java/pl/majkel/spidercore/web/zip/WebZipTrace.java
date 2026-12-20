package pl.majkel.spidercore.web.zip;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Buffers opt-in tick measurements until shutdown. */
final class WebZipTrace {
    private static final int CAPACITY = 70_000;
    private final Path output;
    private final List<Tick> ticks = new ArrayList<>();

    private WebZipTrace(Path output) { this.output = output; }

    static WebZipTrace configured() {
        String path = System.getProperty("spidercore.zip.metrics");
        return path == null || path.isBlank() ? null : new WebZipTrace(Path.of(path));
    }

    void sample(int id, int sessions, long controller, long physics, long visual, int particles, int failures,
                int unexpected, double paperMillis, int started, int completed, int cancelled) {
        if (ticks.size() < CAPACITY) {
            ticks.add(new Tick(id, sessions, controller, physics, visual, particles, failures, unexpected,
                    paperMillis, started, completed, cancelled));
        }
    }

    void write(Logger logger) {
        try (var writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            writer.write("tick,sessions,controller_ns,physics_ns,visual_ns,particles,failures,unexpected_ends,"
                    + "paper_tick_ms,started,completed,cancelled\n");
            for (var tick : ticks) {
                writer.write(tick.id() + "," + tick.sessions() + "," + tick.controller() + "," + tick.physics() + ","
                        + tick.visual() + "," + tick.particles() + "," + tick.failures() + "," + tick.unexpected()
                        + "," + tick.paperMillis() + "," + tick.started() + "," + tick.completed() + ","
                        + tick.cancelled() + "\n");
            }
        } catch (IOException failure) {
            logger.log(Level.WARNING, "Could not write Web Zip tick trace to " + output, failure);
        }
        if (ticks.size() == CAPACITY) {
            logger.warning("Web Zip tick trace reached its sample limit");
        }
    }

    private record Tick(int id, int sessions, long controller, long physics, long visual, int particles,
                        int failures, int unexpected, double paperMillis, int started, int completed, int cancelled) {}
}
