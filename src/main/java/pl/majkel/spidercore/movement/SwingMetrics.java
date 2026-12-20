package pl.majkel.spidercore.movement;

import java.util.Locale;

final class SwingMetrics {
    private static final int WINDOW_TICKS = 200;
    private int active;
    private int samples;
    private long controllerNanos;
    private long physicsNanos;
    private long visualNanos;
    private long particles;
    private int peakParticles;

    void sample(int sessionCount, long controller, long physics, long visuals, int emitted) {
        if (sessionCount != active || samples >= WINDOW_TICKS) {
            active = sessionCount;
            samples = 0;
            controllerNanos = 0;
            physicsNanos = 0;
            visualNanos = 0;
            particles = 0;
            peakParticles = 0;
        }
        samples++;
        controllerNanos += controller;
        physicsNanos += physics;
        visualNanos += visuals;
        particles += emitted;
        peakParticles = Math.max(peakParticles, emitted);
    }

    String summary() {
        double period = Math.max(1, samples);
        return String.format(Locale.ROOT,
                "sessions=%d ticks=%d controller_us=%.2f physics_us=%.2f visual_us=%.2f particles_avg=%.1f particles_peak=%d",
                active, samples, controllerNanos / period / 1_000, physicsNanos / period / 1_000,
                visualNanos / period / 1_000, particles / period, peakParticles);
    }
}
