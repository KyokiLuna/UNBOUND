package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.world.gen.StructureAccessor;
import org.junit.jupiter.api.Test;

class GenerationRegionTest {
    // The vanilla constructor only stores these dependencies (StructureAccessor:38-42); no fake world/query result is used.
    private static StructureAccessor accessor() { return new StructureAccessor(null, null, null); }

    @Test void onlyTheActiveLiveAccessorRoutesAndThePrivateAccessorCannotRecurse() {
        var live = accessor(); var isolated = accessor(); var unrelated = accessor();
        assertNull(GenerationRegion.route(live));
        GenerationRegion.withAccessors(live, isolated, () -> {
            assertSame(isolated, GenerationRegion.route(live));
            assertNull(GenerationRegion.route(isolated));
            assertNull(GenerationRegion.route(unrelated));
            return null;
        });
        assertNull(GenerationRegion.route(live));
        assertThrows(IllegalArgumentException.class, () -> GenerationRegion.withAccessors(live, live, () -> null));
    }

    @Test void nestedGenerationRestoresTheOuterRegionEvenAfterAFailedQuery() {
        var live = accessor(); var outer = accessor(); var inner = accessor(); var failure = new IllegalStateException("query failure");
        GenerationRegion.withAccessors(live, outer, () -> {
            assertSame(outer, GenerationRegion.route(live));
            assertSame(failure, assertThrows(IllegalStateException.class, () -> GenerationRegion.withAccessors(live, inner, () -> {
                assertSame(inner, GenerationRegion.route(live));
                throw failure;
            })));
            assertSame(outer, GenerationRegion.route(live));
            return null;
        });
        assertNull(GenerationRegion.route(live));
    }

    @Test void anotherThreadKeepsOrdinaryGameplayQueries() throws Exception {
        var live = accessor(); var isolated = accessor(); var result = new AtomicReference<StructureAccessor>(isolated);
        GenerationRegion.withAccessors(live, isolated, () -> {
            Thread other = new Thread(() -> result.set(GenerationRegion.route(live)), "generation-region-scope-test");
            other.start();
            try { other.join(5000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
            assertFalse(other.isAlive());
            assertNull(result.get());
            assertSame(isolated, GenerationRegion.route(live));
            return null;
        });
        assertNull(GenerationRegion.route(live));
    }
}
