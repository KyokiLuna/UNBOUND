package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;
import org.junit.jupiter.api.Test;

class CanonicalLightingTest {
    @Test void completedNativePropagationMustPublishTheFinalNibbleArrays() throws Exception {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        ProtoChunk chunk = chunk(biomes, 0, 0, -64, 384);
        chunk.setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        // No sky provider can incidentally cause a second native pass that publishes block light.
        LightingProvider lighting = new LightingProvider(new View(chunk), true, false);
        lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 0), false);
        while (lighting.hasUpdates()) lighting.doLightUpdates();
        lighting.propagateLight(chunk.getPos());
        assertTrue(lighting.hasUpdates(), "fixture must enqueue real native luminance propagation");
        var complete = CanonicalLighting.class.getDeclaredMethod("drain", LightingProvider.class);
        complete.setAccessible(true); complete.invoke(null, lighting);
        assertFalse(lighting.hasUpdates(), "native propagation queues must actually be empty");
        assertEquals(14, lighting.get(LightType.BLOCK).getLightLevel(new BlockPos(9, 8, 8)),
                "completed propagation must publish its final public light data before a snapshot reads it");
        assertEquals(14, lighting.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(chunk.getPos(), 0)).get(9, 8, 8));
    }

    @Test void realVanillaLightSolveSurvivesBothClipsIncludingLightSourcesOutsideTheVisibleWindow() {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            ProtoChunk chunk = chunk(biomes, x, z, -64, 384); chunks.put(chunk.getPos().toLong(), chunk);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                chunk.setBlockState(new BlockPos(x * 16 + dx, -64, z * 16 + dz), Blocks.BEDROCK.getDefaultState(), false);
                chunk.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            }
        }
        chunks.get(ChunkPos.toLong(-1, 0)).setBlockState(new BlockPos(-1, 0, 8), Blocks.AIR.getDefaultState(), false);
        ProtoChunk center = chunks.get(0L);
        // Both excluded sources lie on an XZ face, so restored positive-edge reconciliation must select their visible light.
        center.setBlockState(new BlockPos(0, 15, 7), Blocks.GLOWSTONE.getDefaultState(), false);
        center.setBlockState(new BlockPos(15, -16, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var source = CanonicalLighting.solve(center.getPos(), chunks);
        assertEquals(14, source.light(LightType.SKY, 0, -17, 8), "lateral skylight from a real adjacent-chunk opening");
        assertEquals(14, source.light(LightType.BLOCK, 0, 16, 7), "light crosses the lower clip from its excluded source");
        assertEquals(14, source.light(LightType.BLOCK, 15, -17, 8), "light crosses the upper clip from its excluded source");
        for (int sector : new int[]{-1, 1}) {
            var context = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.valueOf(sector)));
            ProtoChunk target = chunk(biomes, 0, 0, -2032, 4064);
            int offset = sector * 2048, lo = Math.max(-64, target.getBottomY() + offset), hi = Math.min(320, target.getTopY() + offset);
            for (int y = lo; y < hi; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                target.setBlockState(new BlockPos(x, y - offset, z), center.getBlockState(new BlockPos(x, y, z)), false);
            target.refreshSurfaceY();
            LightingProvider projected = new LightingProvider(new View(target), true, true);
            // Same native initialization as ServerLightingProvider:118-133, before the projection is applied.
            for (int i = 0; i < target.getSectionArray().length; i++) if (!target.getSectionArray()[i].isEmpty())
                projected.setSectionStatus(ChunkSectionPos.from(target.getPos(), target.sectionIndexToCoord(i)), false);
            drain(projected);
            source.projectTo(projected, context, target);
            drain(projected);
            var pos = new BlockPos.Mutable();
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1) GenerationLightRestore.load(context, () -> {
                    GenerationLightRestore.reconcileBlockEdges(projected, target); drain(projected); return null;
                });
                for (LightType type : LightType.values()) for (int y = lo; y < hi; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    pos.set(x, y - offset, z);
                    assertEquals(source.light(type, x, y, z), projected.get(type).getLightLevel(pos),
                            type + " sourceY=" + y + " frame=" + sector + " restored=" + (pass == 1));
                }
            }
        }
    }

    private static ProtoChunk chunk(Registry<Biome> biomes, int x, int z, int bottom, int height) {
        var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height), biomes, null);
        chunk.setStatus(ChunkStatus.FEATURES); return chunk;
    }
    private static void drain(LightingProvider provider) { while (provider.hasUpdates()) provider.doLightUpdates(); }

    private record View(ProtoChunk chunk) implements ChunkProvider, BlockView {
        @Override public LightSourceView getChunk(int x, int z) { return x == chunk.getPos().x && z == chunk.getPos().z ? chunk : null; }
        @Override public BlockView getWorld() { return this; }
        @Override public int getBottomY() { return chunk.getBottomY(); }
        @Override public int getHeight() { return chunk.getHeight(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return chunk.getBlockEntity(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { return chunk.getBlockState(pos); }
        @Override public FluidState getFluidState(BlockPos pos) { return chunk.getFluidState(pos); }
    }
}
