package pl.majkel.spidercore.movement;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Input;
import org.bukkit.entity.Player;
import pl.majkel.spidercore.physics.Vec3;

/** Main-thread input. Events latch short taps between physics steps. */
public final class MovementInput {
    public static final int JUMP = 1, SNEAK = 2, FORWARD = 4, BACK = 8, LEFT = 16, RIGHT = 32, SPRINT = 64;
    private final Map<UUID, State> states = new HashMap<>();

    public record Frame(Input keys, int pressed, int released, Vec3 look, Vec3 right, boolean shiftAction) {
        public boolean jumpPressed() { return (pressed & JUMP) != 0; }
        public int forward() { return (keys.isForward() ? 1 : 0) - (keys.isBackward() ? 1 : 0); }
        public int side() { return (keys.isRight() ? 1 : 0) - (keys.isLeft() ? 1 : 0); }
    }

    private static int mask(Input k) {
        return (k.isJump() ? JUMP : 0) | (k.isSneak() ? SNEAK : 0)
                | (k.isForward() ? FORWARD : 0) | (k.isBackward() ? BACK : 0)
                | (k.isLeft() ? LEFT : 0) | (k.isRight() ? RIGHT : 0) | (k.isSprint() ? SPRINT : 0);
    }

    private static final class State {
        int held, pressed, released, shiftSteps;
        boolean suppressShift;
        Integer captureTick;
        Integer pointTick;
        Vec3 airPosition;
        int airTick;
        int knockbackTick;
        boolean knocked;

        State(Input keys) { held = mask(keys); }

        void change(Input keys) {
            int next = mask(keys);
            pressed |= next & ~held;
            released |= held & ~next;
            held = next;
            if ((held & SNEAK) == 0) {
                suppressShift = false;
                shiftSteps = 0;
            }
        }

        void reset() {
            airPosition = null;
            pressed = released = shiftSteps = 0;
            suppressShift = (held & SNEAK) != 0;
        }
    }

    private State state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), id -> new State(p.getCurrentInput()));
    }

    void change(Player p, Input keys) {
        State state = states.get(p.getUniqueId());
        if (state != null) state.change(keys);
    }

    public void begin(Player p) {
        State state = state(p);
        state.change(p.getCurrentInput());
        state.reset();
    }

    void reset(UUID id) {
        State state = states.get(id);
        if (state != null) state.reset();
    }

    void zipIntent(Player p) { state(p).suppressShift = true; }

    public boolean pointReady(UUID id, int tick, int cooldown) {
        State state = states.get(id);
        return state == null || state.pointTick == null || tick - state.pointTick >= cooldown;
    }

    public void pointLaunched(UUID id, int tick) {
        states.get(id).pointTick = tick;
        blockCapture(id, tick);
    }

    public void blockCapture(UUID id, int tick) {
        State state = states.get(id);
        if (state != null) state.captureTick = tick;
    }

    public boolean captureBlocked(UUID id, int tick) {
        State state = states.get(id);
        return state != null && state.captureTick != null && tick - state.captureTick < 3;
    }

    void knockback(Player p, int tick) {
        State s = state(p);
        s.knocked = true;
        s.knockbackTick = tick;
    }

    public boolean protectedImpulse(Player p) {
        State s = states.get(p.getUniqueId());
        if (s == null || !s.knocked) return false;
        if (p.getServer().getCurrentTick() - s.knockbackTick >= 10) s.knocked = false;
        return s.knocked;
    }

    /** Use only a consecutive observed step, never a stored pre-impact velocity. */
    public Vec3 airStep(Player p) {
        State state = state(p);
        var loc = p.getLocation();
        Vec3 now = new Vec3(loc.getX(), loc.getY(), loc.getZ());
        int tick = p.getServer().getCurrentTick();
        Vec3 delta = state.airPosition != null && tick - state.airTick == 1
                ? now.subtract(state.airPosition) : null;
        state.airTick = tick;
        state.airPosition = now;
        return delta != null && delta.length() <= 4 ? delta : null;
    }

    public Frame take(Player p) {
        State state = state(p);
        Input keys = p.getCurrentInput();
        state.change(keys);
        var location = p.getLocation();
        var direction = location.getDirection();
        double yaw = Math.toRadians(location.getYaw());
        boolean shift = keys.isSneak() && !state.suppressShift && ++state.shiftSteps >= 2;
        Frame frame = new Frame(keys, state.pressed, state.released,
                new Vec3(direction.getX(), direction.getY(), direction.getZ()),
                new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw)), shift);
        state.pressed = state.released = 0;
        return frame;
    }

    void forget(UUID id) { states.remove(id); }
    void clear() { states.clear(); }
}
