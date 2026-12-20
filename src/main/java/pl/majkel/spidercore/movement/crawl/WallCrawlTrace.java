package pl.majkel.spidercore.movement.crawl;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

final class WallCrawlTrace {
    private static final int CAPACITY = 70_000;
    private final Path output;
    private final List<Tick> samples = new ArrayList<>();

    private WallCrawlTrace(Path output) { this.output = output; }

    static WallCrawlTrace configured() {
        String path = System.getProperty("spidercore.crawl.metrics");
        return path == null || path.isBlank() ? null : new WallCrawlTrace(Path.of(path));
    }

    void sample(Tick tick) {
        if (samples.size() < CAPACITY) {
            samples.add(tick);
        }
    }

    void write(Logger logger) {
        try (var writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            writer.write("tick,sessions,controller_ns,physics_ns,surface_ns,transition_ns,visual_ns,particles,failures,unexpected_ends,transitions,failed_transitions,paper_tick_ms\n");
            for (var tick : samples) {
                writer.write(tick.id() + "," + tick.sessions() + "," + tick.controller() + "," + tick.physics() + ","
                        + tick.surface() + "," + tick.transition() + "," + tick.visual() + "," + tick.particles() + ","
                        + tick.failures() + "," + tick.unexpected() + "," + tick.transitions() + ","
                        + tick.failedTransitions() + "," + tick.paperMillis() + "\n");
            }
        } catch (IOException failure) {
            logger.log(Level.WARNING, "Could not write wall crawl timing samples to " + output, failure);
        }
        if (samples.size() == CAPACITY) {
            logger.warning("Wall Crawl timing sample limit reached");
        }
    }

    record Tick(int id, int sessions, long controller, long physics, long surface, long transition, long visual,
                int particles, int failures, int unexpected, int transitions, int failedTransitions, double paperMillis) {}
}
