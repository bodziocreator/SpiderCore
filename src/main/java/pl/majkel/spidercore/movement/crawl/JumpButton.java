package pl.majkel.spidercore.movement.crawl;

/** Tracks a rising edge even if press and release arrive between controller ticks. */
final class JumpButton {
    private boolean down;
    private boolean pending;

    JumpButton(boolean down) { this.down = down; }

    void update(boolean held) {
        pending |= held && !down;
        down = held;
    }

    boolean consume() {
        boolean pressed = pending;
        pending = false;
        return pressed;
    }
}
