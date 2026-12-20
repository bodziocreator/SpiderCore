package pl.majkel.spidercore.ability.powers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import pl.majkel.spidercore.ability.agility.AgilityConfig;
import pl.majkel.spidercore.ability.strength.StrengthConfig;
import pl.majkel.spidercore.config.Settings;

class SpiderPowersServiceTest {
    @Test
    void inheritedPreferenceFollowsServerDefaultAndExplicitChoiceWins() {
        assertEquals(new SpiderPowersService.Active(true, true, true),
                SpiderPowersService.resolve(SpiderPowerState.DEFAULT, settings(true, true)));
        assertEquals(new SpiderPowersService.Active(false, false, false),
                SpiderPowersService.resolve(SpiderPowerState.DEFAULT, settings(true, false)));
        var on = SpiderPowersService.choose(SpiderPowerState.DEFAULT, false, SpiderPowersService.Choice.ON);
        assertEquals(new SpiderPowersService.Active(true, true, true), SpiderPowersService.resolve(on, settings(true, false)));
        assertEquals(new SpiderPowersService.Active(false, false, false), SpiderPowersService.resolve(on, settings(false, true)));
    }

    @Test
    void individualChoicesEnableOnlyTheSelectedPowerFromOff() {
        var off = SpiderPowersService.choose(SpiderPowerState.DEFAULT, true, SpiderPowersService.Choice.OFF);
        var strength = SpiderPowersService.choose(off, true, SpiderPowersService.Choice.STRENGTH);
        var agility = SpiderPowersService.choose(off, true, SpiderPowersService.Choice.AGILITY);
        assertEquals(new SpiderPowersService.Active(true, true, false), SpiderPowersService.resolve(strength, settings(true, true)));
        assertEquals(new SpiderPowersService.Active(true, false, true), SpiderPowersService.resolve(agility, settings(true, true)));
        assertEquals(new SpiderPowerState(true, false, false),
                SpiderPowersService.choose(agility, true, SpiderPowersService.Choice.AGILITY));
    }

    private static Settings.Superhuman settings(boolean available, boolean defaults) {
        return new Settings.Superhuman(available, defaults, false, new StrengthConfig(true, 1.25, 1.15),
                new AgilityConfig(true, 1.10, 1.20, .75, false, .035));
    }
}
