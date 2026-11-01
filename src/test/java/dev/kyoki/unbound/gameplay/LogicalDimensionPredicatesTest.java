package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalDimensionPredicatesTest {
    @BeforeAll static void bootstrap() { net.minecraft.SharedConstants.createGameVersion(); net.minecraft.Bootstrap.initialize(); }

    @Test void vanillaDimensionsRecognizeOnlyTheirExactLogicalCounterparts() {
        var vanilla = java.util.List.of(World.OVERWORLD, World.NETHER, World.END);
        var logical = java.util.List.of(key("unbound:overworld"), key("unbound:the_nether"), key("unbound:the_end"));
        for (int expected = 0; expected < 3; expected++) for (int actual = 0; actual < 3; actual++) {
            assertEquals(expected == actual, LogicalDimensionPredicates.matches(vanilla.get(expected), logical.get(actual)));
            assertEquals(expected == actual, LogicalDimensionPredicates.matches(vanilla.get(expected), vanilla.get(actual)));
            assertEquals(logical.get(actual), LogicalDimensionPredicates.nativeView(logical.get(expected), logical.get(actual)));
        }
    }

    @Test void customPredicatesStayExactAndNullStillMeansAnyDimension() {
        var custom = key("another:overworld"); var test = key("unbound:testflat"); var logical = key("unbound:overworld");
        for (var actual : java.util.List.of(World.OVERWORLD, World.NETHER, custom, test, logical)) {
            assertTrue(LogicalDimensionPredicates.matches(null, actual));
            assertEquals(actual == custom, LogicalDimensionPredicates.matches(custom, actual));
            assertEquals(actual == logical, LogicalDimensionPredicates.matches(logical, actual));
            assertEquals(actual == test, LogicalDimensionPredicates.matches(test, actual));
        }
        assertFalse(LogicalDimensionPredicates.matches(World.OVERWORLD, custom));
        assertFalse(LogicalDimensionPredicates.matches(World.OVERWORLD, test));
        assertEquals(World.OVERWORLD, LogicalDimensionPredicates.nativeView(World.OVERWORLD, logical));
        assertEquals(custom, LogicalDimensionPredicates.nativeView(World.OVERWORLD, custom));
    }

    private static RegistryKey<World> key(String id) { return RegistryKey.of(RegistryKeys.WORLD, new Identifier(id)); }
}
