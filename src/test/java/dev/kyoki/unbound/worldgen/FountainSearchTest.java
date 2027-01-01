package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.lang.reflect.Proxy;
import java.util.function.Predicate;
import net.minecraft.block.Blocks;
import net.minecraft.block.pattern.BlockPattern;
import net.minecraft.block.pattern.BlockPatternBuilder;
import net.minecraft.block.pattern.CachedBlockPosition;
import net.minecraft.predicate.block.BlockPredicate;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkSection;
import org.junit.jupiter.api.Test;

class FountainSearchTest {
    private static final int BOTTOM = -FrameConstants.Y_WINDOW_HALF_BLOCKS >> 4;
    private static final int COUNT = -2 * BOTTOM;

    private static ChunkSection section() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        return new ChunkSection(biomes);
    }

    // Use just the necessary center so that every transform is possible independently.
    private static BlockPattern pattern(Predicate<CachedBlockPosition> center) {
        var builder = BlockPatternBuilder.start();
        for (int i = 0; i < 5; i++)
            builder.aisle("       ", "       ", "       ", i == 3 ? "   #   " : "       ", "       ", "       ", "       ");
        return builder.where('#', center).build();
    }

    private static BlockPattern obsidian() {
        var block = BlockPredicate.make(Blocks.OBSIDIAN);
        return pattern(FountainSearch.bind(block, CachedBlockPosition.matchesBlockState(block)));
    }

    @Test void rejectsEveryEmptyHeightAndChecksLivePalettesAgainAfterAnEdit() {
        var empty = section();
        var array = new ChunkSection[COUNT];
        java.util.Arrays.fill(array, empty);
        var pattern = obsidian();
        for (int y = -FrameConstants.Y_WINDOW_HALF_BLOCKS; y < FrameConstants.Y_WINDOW_HALF_BLOCKS; y++)
            assertFalse(FountainSearch.mayMatch(pattern, new BlockPos(0, y, 0), BOTTOM, (x, z) -> array));
        var changed = section();
        array[-BOTTOM] = changed;
        changed.setBlockState(0, 0, 0, Blocks.OBSIDIAN.getDefaultState(), false);
        assertTrue(FountainSearch.mayMatch(pattern, BlockPos.ORIGIN, BOTTOM, (x, z) -> array));
        assertFalse(FountainSearch.mayMatch(pattern, new BlockPos(0, -10, 0), BOTTOM, (x, z) -> array));
        assertFalse(FountainSearch.mayMatch(pattern, new BlockPos(0, 19, 0), BOTTOM, (x, z) -> array));
    }

    @Test void nativeTransformsAtAllSearchCornersAcrossSignedChunkAndSectionEdgesStayEligible() {
        var empty = section();
        var blank = new ChunkSection[COUNT];
        java.util.Arrays.fill(blank, empty);
        var occupied = section();
        occupied.setBlockState(0, 0, 0, Blocks.OBSIDIAN.getDefaultState(), false);
        var pattern = obsidian();
        var view = (WorldView)Proxy.newProxyInstance(WorldView.class.getClassLoader(), new Class<?>[]{WorldView.class},
                (self, method, args) -> switch (method.getName()) {
                    case "isChunkLoaded" -> true;
                    case "getBlockState" -> Blocks.OBSIDIAN.getDefaultState();
                    default -> throw new AssertionError(method);
                });
        int tested = 0;
        for (var forward : Direction.values()) for (var up : Direction.values()) {
            if (forward.getAxis() == up.getAxis()) continue;
            for (int edge : new int[]{-16, -9, 0, 7}) for (int corner = 0; corner < 8; corner++) {
                var base = new BlockPos(edge, edge, edge);
                var first = base.add((corner & 1) * 6, (corner & 2) * 3, (corner & 4) == 0 ? 0 : 6);
                var result = pattern.testTransform(view, first, forward, up);
                assertNotNull(result);
                var center = result.translate(3, 3, 3).getBlockPos();
                var column = blank.clone();
                column[Math.floorDiv(center.getY(), 16) - BOTTOM] = occupied;
                assertTrue(FountainSearch.mayMatch(pattern, base, BOTTOM, (x, z) ->
                        x == Math.floorDiv(center.getX(), 16) && z == Math.floorDiv(center.getZ(), 16) ? column : blank));
                tested++;
            }
        }
        assertEquals(768, tested);
    }

    @Test void unknownColumnAndReplacedPredicatesRequireNativeSearch() {
        var empty = section();
        var array = new ChunkSection[COUNT];
        java.util.Arrays.fill(array, empty);
        var pattern = obsidian();
        assertTrue(FountainSearch.mayMatch(pattern, BlockPos.ORIGIN, BOTTOM, (x, z) -> x == -1 && z == -1 ? null : array));
        pattern.getPattern()[3][3][3] = ignored -> true;
        assertTrue(FountainSearch.mayMatch(pattern, BlockPos.ORIGIN, BOTTOM, (x, z) -> array));
        var wrapped = pattern(FountainSearch.bind(BlockPredicate.make(Blocks.OBSIDIAN), ignored -> true));
        assertTrue(FountainSearch.mayMatch(wrapped, BlockPos.ORIGIN, BOTTOM, (x, z) -> array));
    }
}
