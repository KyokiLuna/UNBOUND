package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.ShiftableStructurePiece;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.SwampHutGenerator;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.WorldAccess;
import org.junit.jupiter.api.Test;

class GenerationStructureGeometryTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrapVanilla() { WorldgenSampling.registries(); }
    private static final BlockBox WEST = new BlockBox(0, -64, -32, 15, 319, 31);
    private static final BlockBox EAST = new BlockBox(16, -64, -32, 31, 319, 31);
    private static final StructureContext STRUCTURES = new StructureContext(null, DynamicRegistryManager.EMPTY, null);

    private static WorldAccess slopedWorld() {
        return (WorldAccess) Proxy.newProxyInstance(WorldAccess.class.getClassLoader(), new Class<?>[]{WorldAccess.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getTopY") && (args == null || args.length == 0)) return 320;
                    if (method.getName().equals("getTopPosition")) {
                        BlockPos pos = (BlockPos)args[1];
                        return pos.withY(pos.getX() < 16 ? 40 : 80);
                    }
                    throw new AssertionError("Unexpected world access: " + method);
                });
    }

    private static ShiftableStructurePiece piece(boolean temple) {
        ShiftableStructurePiece piece = temple ? new DesertTempleGenerator(Random.create(1), 0, 0) : new SwampHutGenerator(Random.create(1), 0, 0);
        BlockBox bounds = piece.getBoundingBox();
        piece.translate(12 - bounds.getMinX(), 0, -bounds.getMinZ());
        assertTrue(piece.getBoundingBox().getMaxX() >= 16, "Real piece must straddle the chunk boundary");
        return piece;
    }

    private static void adjust(ShiftableStructurePiece piece, BlockBox owner) {
        assertDoesNotThrow(() -> {
            var method = ShiftableStructurePiece.class.getDeclaredMethod("adjustToAverageHeight", WorldAccess.class, BlockBox.class, int.class);
            method.setAccessible(true);
            assertEquals(true, method.invoke(piece, slopedWorld(), owner, 0));
        });
    }

    @Test void realHutAndTempleGeometryAndSerializedHeightAreIdenticalAcrossFeatureOwners() {
        var context = new WorldgenSampling(41).logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        for (boolean temple : new boolean[]{false, true}) {
            var west = piece(temple); var east = piece(temple);
            int columns = west.getBoundingBox().getBlockCountX();
            int expected = (4 * 40 + (columns - 4) * 80) / columns;
            EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 0, 0, () -> adjust(west, WEST));
            EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 1, 0, () -> adjust(east, EAST));
            assertEquals(expected, west.getBoundingBox().getMinY());
            assertEquals(west.toNbt(STRUCTURES), east.toNbt(STRUCTURES), "BB and HPos must agree as well as generated geometry");
            assertEquals(expected, west.toNbt(STRUCTURES).getInt("HPos"));
            var restored = temple ? new DesertTempleGenerator(west.toNbt(STRUCTURES)) : new SwampHutGenerator(west.toNbt(STRUCTURES));
            assertEquals(west.toNbt(STRUCTURES), restored.toNbt(STRUCTURES));
        }
        assertFalse(EntityGeneration.active());
    }


    private static void adjustMinimum(ShiftableStructurePiece piece, int offset) {
        assertDoesNotThrow(() -> {
            var method = ShiftableStructurePiece.class.getDeclaredMethod("adjustToMinHeight", WorldAccess.class, int.class);
            method.setAccessible(true);
            assertEquals(true, method.invoke(piece, slopedWorld(), offset));
        });
    }

    @Test void nativeMinimumHeightKeepsItsSmallJitterButIgnoresWhichOwnerDrewIt() {
        var sampling = new WorldgenSampling(41);
        var frame = WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO);
        var context = sampling.logical.context(frame);
        var west = piece(true); var east = piece(true);
        EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 0, 0, () -> adjustMinimum(west, 0));
        EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 1, 0, () -> adjustMinimum(east, -2));
        assertEquals(west.toNbt(STRUCTURES), east.toNbt(STRUCTURES), "Different owner RNG draws must not split one temple's geometry");
        assertTrue(west.getBoundingBox().getMinY() >= 38 && west.getBoundingBox().getMinY() <= 40);
        assertEquals(40, west.toNbt(STRUCTURES).getInt("HPos"));
        var shifted = piece(true);
        int blocks = dev.kyoki.unbound.spatial.FrameConstants.SECTOR_BLOCKS;
        shifted.translate(-blocks, 0, blocks);
        var moved = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        EntityGeneration.run(moved, EntityGeneration.Stage.FEATURES,
                -dev.kyoki.unbound.spatial.FrameConstants.SECTOR_CHUNKS,
                dev.kyoki.unbound.spatial.FrameConstants.SECTOR_CHUNKS, () -> adjustMinimum(shifted, -1));
        assertEquals(west.getBoundingBox().getMinY(), shifted.getBoundingBox().getMinY(), "Same logical piece in another physical frame keeps its jitter");
        var vanillaFirst = piece(true); var vanillaSecond = piece(true);
        adjustMinimum(vanillaFirst, 0); adjustMinimum(vanillaSecond, -2);
        assertEquals(40, vanillaFirst.getBoundingBox().getMinY());
        assertEquals(38, vanillaSecond.getBoundingBox().getMinY());
    }

    @Test void ordinaryVanillaCallsStillUseTheirSuppliedChunkIntersection() {
        for (boolean temple : new boolean[]{false, true}) {
            var west = piece(temple); var east = piece(temple);
            adjust(west, WEST); adjust(east, EAST);
            assertEquals(40, west.getBoundingBox().getMinY());
            assertEquals(80, east.getBoundingBox().getMinY());
        }
    }
}
