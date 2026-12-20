package pl.majkel.spidercore.movement.crawl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JumpButtonTest {
    @Test
    void holdingJumpAtTheTimeOfAttachingDoesNotLaunch() {
        var button = new JumpButton(true);
        button.update(true);
        assertFalse(button.consume());
        button.update(false);
        button.update(true);
        assertTrue(button.consume());
    }

    @Test
    void onePressProducesOneImpulseEvenIfReleasedBeforeTheNextTick() {
        var button = new JumpButton(false);
        button.update(true);
        button.update(false);
        assertTrue(button.consume());
        assertFalse(button.consume());
        button.update(true);
        assertTrue(button.consume());
        button.update(true);
        assertFalse(button.consume());
    }
}
