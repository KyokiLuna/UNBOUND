package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.DebugChunkGenerator;
import org.junit.jupiter.api.Test;

class LogicalDebugTerrainTest {
    @Test void nativeGalleryAndDefaultBlockEntitiesFollowLogicalOriginAcrossCharts() {
        var generator = generator("debug_all_block_states");
        var space = new SpaceId("unbound:overworld");
        var zero = generator.context(FrameState.zero(space));
        var shifted = generator.context(new FrameState(new SimulationOrigin(space, ExactInteger.ONE, ExactInteger.ONE.negate()), ExactInteger.ZERO));
        BlockPos[] selected = {find(state -> state.isOf(Blocks.BEDROCK)), find(BlockState::hasBlockEntity)};
        for (BlockPos sample : selected) {
            var nativeChunk = chunk(sample.getX() >> 4, sample.getZ() >> 4);
            var movedChunk = chunk((sample.getX() >> 4) - FrameConstants.SECTOR_CHUNKS, (sample.getZ() >> 4) + FrameConstants.SECTOR_CHUNKS);
            LogicalDebugTerrain.apply(zero, nativeChunk); LogicalDebugTerrain.apply(shifted, movedChunk);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int lx = nativeChunk.getPos().getStartX() + x, lz = nativeChunk.getPos().getStartZ() + z;
                var expected = DebugChunkGenerator.getBlockState(lx, lz);
                if (expected.isOf(Blocks.BEDROCK)) expected = Blocks.DEEPSLATE.getDefaultState();
                var at = new BlockPos(lx, 70, lz);
                var moved = at.add(-FrameConstants.SECTOR_BLOCKS, 0, FrameConstants.SECTOR_BLOCKS);
                assertEquals(expected, nativeChunk.getBlockState(at));
                assertEquals(expected, movedChunk.getBlockState(moved));
                assertTrue(nativeChunk.getBlockState(at.down(10)).isOf(Blocks.GLASS));
                assertTrue(movedChunk.getBlockState(moved.down(10)).isOf(Blocks.GLASS));
                if (expected.hasBlockEntity()) {
                    var nbt = nativeChunk.getBlockEntityNbt(at);
                    assertNotNull(nbt); assertEquals("DUMMY", nbt.getString("id"));
                    assertEquals(at.getX(), nbt.getInt("x")); assertEquals(at.getY(), nbt.getInt("y")); assertEquals(at.getZ(), nbt.getInt("z"));
                }
            }
        }
    }

    @Test void hugeFramesDoNotRepeatTheGalleryOrMoveItsFixedYRows() {
        var generator = generator("debug_all_block_states");
        var space = new SpaceId("unbound:overworld");
        var huge = ExactInteger.parse("2^(10^100)");
        var horizontal = generator.context(new FrameState(new SimulationOrigin(space, huge, huge.negate()), ExactInteger.ZERO));
        var originBand = chunk(0, 0); LogicalDebugTerrain.apply(horizontal, originBand);
        assertTrue(originBand.getBlockState(new BlockPos(1, 60, 1)).isOf(Blocks.GLASS));
        assertTrue(originBand.getBlockState(new BlockPos(1, 70, 1)).isAir());
        for (var y : new ExactInteger[]{huge, huge.negate()}) {
            var empty = chunk(0, 0);
            LogicalDebugTerrain.apply(generator.context(new FrameState(SimulationOrigin.zero(space), y)), empty);
            for (var section : empty.getSectionArray()) assertTrue(section.isEmpty());
        }
    }

    @Test void anotherPresetDoesNotAcquireADebugFloor() {
        var ordinary = generator(""); var empty = chunk(0, 0);
        LogicalDebugTerrain.apply(ordinary.context(FrameState.zero(new SpaceId("unbound:overworld"))), empty);
        assertTrue(empty.getBlockState(new BlockPos(1, 60, 1)).isAir());
    }

    private static LogicalChunkGenerator generator(String preset) {
        var lookup = WorldgenSampling.registries();
        var generator = new LogicalChunkGenerator(new FixedBiomeSource(lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.THE_VOID)),
                lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD), new Identifier("unbound", "overworld"), preset);
        generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L); return generator;
    }
    private static ProtoChunk chunk(int x, int z) {
        var biomes = new net.minecraft.registry.SimpleRegistry<Biome>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        for (var key : java.util.List.of(BiomeKeys.PLAINS, BiomeKeys.THE_VOID)) Registry.register(biomes, key, lookup.getOrThrow(key).value());
        return new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null);
    }
    private static BlockPos find(java.util.function.Predicate<BlockState> predicate) {
        int count = Registries.BLOCK.stream().mapToInt(block -> block.getStateManager().getStates().size()).sum();
        int maximum = 2 * ((int) Math.ceil(Math.sqrt(count)) + 1);
        for (int x = 1; x <= maximum; x += 2) for (int z = 1; z <= maximum; z += 2)
            if (predicate.test(DebugChunkGenerator.getBlockState(x, z))) return new BlockPos(x, 70, z);
        throw new AssertionError("Native debug gallery omitted its registered block state");
    }
}
