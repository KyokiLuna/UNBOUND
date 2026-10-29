package dev.kyoki.unbound.safety;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class UnstickPolicyTest {
    private final UUID a = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private final UUID b = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void firstUseIsAllowed() {
        assertTrue(new UnstickPolicy().tryUse(a, 0).allowed());
    }

    @Test
    void secondUseWithinCooldownIsDeniedWithRemainingTime() {
        UnstickPolicy p = new UnstickPolicy();
        p.tryUse(a, 1_000);
        UnstickPolicy.Result r = p.tryUse(a, 1_100);
        assertFalse(r.allowed());
        assertEquals(UnstickPolicy.COOLDOWN_TICKS - 100, r.remainingTicks());
    }

    @Test
    void denialDoesNotExtendTheCooldown() {
        UnstickPolicy p = new UnstickPolicy();
        p.tryUse(a, 0);
        p.tryUse(a, 599); // denied, must not reset the clock
        assertTrue(p.tryUse(a, 600).allowed());
    }

    @Test
    void allowedExactlyAtCooldownBoundaryNotOneTickBefore() {
        UnstickPolicy p = new UnstickPolicy();
        p.tryUse(a, 0);
        assertFalse(p.tryUse(a, UnstickPolicy.COOLDOWN_TICKS - 1).allowed());
        assertTrue(p.tryUse(a, UnstickPolicy.COOLDOWN_TICKS).allowed());
    }

    @Test
    void playersAreIndependent() {
        UnstickPolicy p = new UnstickPolicy();
        assertTrue(p.tryUse(a, 5).allowed());
        assertTrue(p.tryUse(b, 6).allowed());
        assertFalse(p.tryUse(a, 7).allowed());
    }

    @Test
    void clockGoingBackwardsNeverLocksAPlayerOut() {
        UnstickPolicy p = new UnstickPolicy();
        p.tryUse(a, 1_000_000);
        assertTrue(p.tryUse(a, 10).allowed()); // server restarted, tick counter reset
    }

    @Test
    void clearForgetsEveryone() {
        UnstickPolicy p = new UnstickPolicy();
        p.tryUse(a, 0);
        p.clear();
        assertTrue(p.tryUse(a, 1).allowed());
    }

    @Test
    void secondsAreRoundedUp() {
        assertEquals(1, UnstickPolicy.secondsCeil(1));
        assertEquals(1, UnstickPolicy.secondsCeil(20));
        assertEquals(2, UnstickPolicy.secondsCeil(21));
        assertEquals(30, UnstickPolicy.secondsCeil(UnstickPolicy.COOLDOWN_TICKS));
    }

    @Test
    void negativeCooldownRejected() {
        assertThrows(IllegalArgumentException.class, () -> new UnstickPolicy(-1));
    }
}
