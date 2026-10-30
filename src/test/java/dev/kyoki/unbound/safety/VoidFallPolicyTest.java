package dev.kyoki.unbound.safety;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VoidFallPolicyTest {
    @Test void promptsAtFifteenSecondsExactlyAndOnlyOnceUntilLanding() {
        var policy = new VoidFallPolicy(300);
        var id = UUID.randomUUID();
        for (long tick=10;tick<310;tick++) assertFalse(policy.observe(id,tick,true));
        assertTrue(policy.observe(id,310,true));
        assertFalse(policy.observe(id,500,true));
        assertFalse(policy.observe(id,501,false));
        assertFalse(policy.observe(id,502,true));
        assertTrue(policy.observe(id,802,true));
    }
    @Test void discontinuousAndBackwardsClocksNeverCreateAnInstantPrompt() {
        var policy = new VoidFallPolicy(300);
        var id = UUID.randomUUID();
        assertFalse(policy.observe(id,900,true));
        assertFalse(policy.observe(id,100,true));
        assertFalse(policy.observe(id,399,true));
        assertTrue(policy.observe(id,400,true));
        policy.clear();
        assertFalse(policy.observe(id,10000,true));
    }
}
