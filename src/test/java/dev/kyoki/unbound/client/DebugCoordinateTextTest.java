package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DebugCoordinateTextTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private static final List<String> VANILLA = List.of("XYZ: 0 / 0 / 0", "Block: 0 0 0", "Chunk: 0 0 0",
            "Client Light: 15 (15 sky, 0 block)", "Biome: minecraft:plains");

    @Test void displaysLogicalPositionsAndFloorsNegativeBlockChunkAndRegionCoordinates() {
        var origin = GameplayPosition.blocks(SPACE, ExactInteger.of(40_000_000), ExactInteger.of(-4096), ExactInteger.ZERO);
        var position = origin.offset(new PhysicalPosition(0.25, 95.75, -0.125));
        assertEquals(List.of("XYZ: 40000000.25 / -4000.25 / -0.125", "Block: 40000000 -4001 -1 [0 15 15]",
                "Chunk: 2500000 -251 -1 [0 31 in r.78125.-1]", VANILLA.get(3), VANILLA.get(4)),
                DebugCoordinateText.coordinates(VANILLA, position, 36, "waiting"));

        var target = new ArrayList<>(List.of("Targeted Block: 2, 96, -1", "minecraft:stone"));
        DebugCoordinateText.target(target, "Targeted Block", origin.offset(new PhysicalPosition(2, 96, -1)), 36);
        assertEquals(List.of("Targeted Block: 40000002, -4000, -1", "minecraft:stone"), target);
    }

    @Test void rendersLargeDecimalCoordinatesAndBoundsSymbolicDisplayWork() {
        var magnitude = ExactInteger.parse("1000000000000000000000000000000");
        var position = GameplayPosition.blocks(SPACE, magnitude, magnitude.negate(), ExactInteger.ZERO);
        assertEquals("XYZ: 1000000000000000000000000000000 / -1000000000000000000000000000000 / 0",
                DebugCoordinateText.coordinates(VANILLA, position, 36, "waiting").get(0));

        var enormous = ExactInteger.parse("2^(1000000000000000000000000000000)");
        var symbolic = GameplayPosition.blocks(SPACE, enormous, enormous.negate(), ExactInteger.ZERO);
        var xyz = DebugCoordinateText.coordinates(VANILLA, symbolic, 36, "waiting").get(0);
        assertTrue(xyz.startsWith("XYZ: 2^("));
        assertTrue(xyz.length() <= 3 * 36 + "XYZ:  /  / ".length());
    }

    @Test void provisionalFrameHasNoMislabelledPhysicalCoordinates() {
        assertEquals(List.of("XYZ: waiting", VANILLA.get(3), VANILLA.get(4)),
                DebugCoordinateText.coordinates(VANILLA, null, 24, "waiting"));
        var right = new ArrayList<>(List.of("Targeted Fluid: 2, 5, 3", "minecraft:water"));
        DebugCoordinateText.target(right, "Targeted Fluid", null, 24);
        assertEquals(List.of("Targeted Fluid", "minecraft:water"), right);
    }

    @Test void namedChartRowsShowExactOffsetsThroughFractionalRounding() {
        var point = GameplayPosition.blocks(SPACE, ExactInteger.parse("TREE(3)-37"), ExactInteger.of(81),
                ExactInteger.parse("-TREE(3)+1")).offset(new PhysicalPosition(-0.50002, 0, 0.25));
        var rows = DebugCoordinateText.coordinates(VANILLA, point, 36, "waiting");
        assertEquals("XYZ: TREE(3)-37.50002 / 81 / -TREE(3)+1.25", rows.get(0));
        assertTrue(rows.get(1).startsWith("Block: TREE(3)-38 81 -TREE(3)+1"));
        assertTrue(rows.get(2).startsWith("Chunk: TREE(3)/16-3 5 -TREE(3)/16"));
    }
}
