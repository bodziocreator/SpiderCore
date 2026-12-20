package pl.majkel.spidercore.ability.powers;

import java.util.function.Supplier;
import org.bukkit.entity.Player;
import pl.majkel.spidercore.config.ConfigManager;
import pl.majkel.spidercore.config.Settings;
import pl.majkel.spidercore.player.PlayerStateService;

/** Resolves saved player choices against the current administrative settings. */
public final class SpiderPowersService {
    public enum Choice { ON, OFF, STRENGTH, AGILITY }

    public record Active(boolean powers, boolean strength, boolean agility) {
        private static final Active NONE = new Active(false, false, false);
    }

    private final Supplier<PlayerStateService> players;
    private final ConfigManager config;

    public SpiderPowersService(Supplier<PlayerStateService> players, ConfigManager config) {
        this.players = players;
        this.config = config;
    }

    public Active active(Player player) {
        if (!player.hasPermission("spidercore.use")) {
            return Active.NONE;
        }
        var state = players.get();
        var uuid = player.getUniqueId();
        if (state == null || state.status(uuid) != PlayerStateService.Status.READY) {
            return Active.NONE;
        }
        return resolve(state.profile(uuid).powerState(), config.current().abilities().superhuman());
    }

    public void change(Player player, Choice choice) {
        var state = players.get();
        var uuid = player.getUniqueId();
        if (state == null || !player.hasPermission("spidercore.use") || state.status(uuid) != PlayerStateService.Status.READY) {
            return;
        }
        var settings = config.current().abilities().superhuman();
        var previous = state.profile(uuid).powerState();
        state.updatePowerState(uuid, choose(previous, settings.enabledByDefault(), choice));
    }

    static Active resolve(SpiderPowerState state, Settings.Superhuman settings) {
        if (!settings.enabled() || !state.enabled(settings.enabledByDefault())) {
            return Active.NONE;
        }
        return new Active(true, state.strength() && settings.strength().enabled(),
                state.agility() && settings.agility().enabled());
    }

    static SpiderPowerState choose(SpiderPowerState previous, boolean enabledByDefault, Choice choice) {
        boolean enabled = previous.enabled(enabledByDefault);
        return switch (choice) {
            case ON -> new SpiderPowerState(true, true, true);
            case OFF -> previous.withEnabled(false);
            case STRENGTH -> enabled ? previous.withStrength(!previous.strength())
                    : new SpiderPowerState(true, true, false);
            case AGILITY -> enabled ? previous.withAgility(!previous.agility())
                    : new SpiderPowerState(true, false, true);
        };
    }
}
