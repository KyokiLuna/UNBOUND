package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.pager.mc.NativeSkySectionSummary;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class NativeSkySectionSummaryTest {
    @Test void upperPartialFaceBlocksAirBelowAtSectionBoundaryAndRemovalRecomputesLowerOwner() {
        WorldgenSampling.registries();
        var states = new HashMap<BlockPos, BlockState>();
        var view = view(states);
        var slab = new BlockPos(3, 16, 4);
        states.put(slab, Blocks.STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
        assertEquals(0, view.getBlockState(slab.down()).getOpacity(view, slab.down()), "lower voxel is genuine transparent AIR");
        assertEquals(0, NativeSkySectionSummary.summarize(view, 0, 0, 0)[3 + 4 * 16], "native source scan skips a wholly empty section");
        states.put(new BlockPos(0, 0, 0), Blocks.STONE.getDefaultState());
        assertEquals(16, NativeSkySectionSummary.summarize(view, 0, 0, 0)[3 + 4 * 16], "upper bottom-face closes the interface, despite AIR below");
        var section = new LogicalSectionKey(new SpaceId("unbound:overworld"), ExactInteger.ZERO, ExactInteger.ONE, ExactInteger.ZERO);
        assertEquals(java.util.List.of(section, new LogicalSectionKey(section.space(), section.x(), ExactInteger.ZERO, section.z())),
                NativeSkySectionSummary.affectedSections(section, 0));
        assertEquals(java.util.List.of(section), NativeSkySectionSummary.affectedSections(section, 1));
        states.remove(slab);
        assertEquals(0, NativeSkySectionSummary.summarize(view, 0, 0, 0)[3 + 4 * 16]);
    }

    @Test void sectionReductionMatchesActualNativeSourceCutoffForEveryMixedBlockColumn() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-16, 64), biomes, null);
        BlockState[] palette = {Blocks.AIR.getDefaultState(), Blocks.GLASS.getDefaultState(), Blocks.OAK_LEAVES.getDefaultState(),
                Blocks.STONE.getDefaultState(), Blocks.STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM),
                Blocks.STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP), Blocks.WATER.getDefaultState()};
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            for (int layer = 0; layer < 4; layer++) {
                int y = new int[]{-16, 0, 15, 32}[layer];
                chunk.setBlockState(new BlockPos(x, y, z), palette[Math.floorMod(x + z * 3 + layer * 2, palette.length)], false);
            }
        }
        chunk.refreshSurfaceY();
        int[] cutoffs = new int[256]; java.util.Arrays.fill(cutoffs, Integer.MIN_VALUE);
        for (int y = -16; y < 48; y += 16) {
            byte[] summary = NativeSkySectionSummary.summarize(chunk, 0, y, 0);
            for (int cell = 0; cell < 256; cell++) if (summary[cell] != 0) cutoffs[cell] = Math.max(cutoffs[cell], y + summary[cell]);
        }
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            assertEquals(chunk.getChunkSkyLight().get(x, z), cutoffs[x + z * 16], "native source cutoff at " + x + "," + z);
    }

    private static BlockView view(Map<BlockPos, BlockState> states) {
        return new BlockView() {
            @Override public int getBottomY() { return -16; }
            @Override public int getHeight() { return 64; }
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        };
    }
}
