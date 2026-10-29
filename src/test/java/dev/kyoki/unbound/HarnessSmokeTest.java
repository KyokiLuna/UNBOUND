package dev.kyoki.unbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Proves the JUnit harness runs. Real tests arrive with Phase 1; this one is not evidence of anything else. */
class HarnessSmokeTest {
    @Test
    void junitRuns() {
        assertEquals("unbound", Unbound.MOD_ID);
    }
}
