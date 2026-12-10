package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.JigsawJunction;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.StructureWeightSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.structure.StructureStart;
import net.minecraft.world.gen.StructureTerrainAdaptation;
import org.junit.jupiter.api.Test;

class NativeNoiseCursorTest {
    private static final StructureAccessor NO_STRUCTURES = new StructureAccessor(null, null, null) {
        @Override public List<StructureStart> getStructureStarts(ChunkPos pos, Predicate<Structure> predicate) {
            return List.of();
        }
    };

    @Test void sparseNativeNoiseMatchesTheActualFillWithAquifersAndStructureWeights() {
        var sampling = new WorldgenSampling(0x7769746e657373L);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var noise = sampling.logical.noise(context);
        var settings = sampling.settings.value();
        var shape = settings.generationShapeConfig();
        assertTrue(NativeTerrainProof.supports(settings));
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries()
                .forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        context.run(() -> GenerationRawSource.isolated(() -> {
            for (var column : List.of(new ChunkPos(-3, 2), new ChunkPos(2, -3))) {
                var expected = chunk(column, biomes, settings);
                expected.getOrCreateChunkNoiseSampler(ch -> makeSampler(ch, column, noise, settings));
                sampling.vanilla.populateNoise(Runnable::run, Blender.getNoBlending(), noise, NO_STRUCTURES, expected).join();
                for (int x : new int[]{0, 3, 8, 15}) {
                    for (int y : new int[]{-57, -16, 63, 79, 111, 187}) {
                        var pos = column.getBlockPos(x, y, 15 - x);
                        var candidate = makeSampler(chunk(column, biomes, settings), column, noise, settings);
                        var sample = NativeNoiseCursor.sample(candidate, shape, column, pos, settings.defaultBlock(), true, 80);
                        assertSame(expected.getBlockState(pos), sample.block(), () -> "native weighted point " + pos);
                        if (sample.above() != null)
                            assertSame(expected.getBlockState(pos.up()), sample.above(), () -> "native roof point " + pos);
                        if (sample.surfaceHeight() != Integer.MIN_VALUE)
                            assertEquals(expected.sampleHeightmap(net.minecraft.world.Heightmap.Type.WORLD_SURFACE_WG,
                                    x, 15 - x) + 1, sample.surfaceHeight(), () -> "native top biome height " + pos);
                    }
                }
            }
            return null;
        }));
    }

    @Test void witnessRequiresTheStockSurfaceFloorOrProtectedOpening() {
        var stone = Blocks.STONE.getDefaultState();
        var air = Blocks.AIR.getDefaultState();
        var water = Blocks.WATER.getDefaultState();
        var floor = NativeTerrainProof.Question.ORE_FLOOR;
        var opening = NativeTerrainProof.Question.DUNGEON_OPENING;
        assertTrue(NativeTerrainProof.survivingSurfacePredicate(floor, 30, new NativeNoiseCursor.Sample(stone, null), 40, stone));
        assertFalse(NativeTerrainProof.survivingSurfacePredicate(floor, 40, new NativeNoiseCursor.Sample(stone, null), 40, stone));
        assertTrue(NativeTerrainProof.survivingSurfacePredicate(opening, 30, new NativeNoiseCursor.Sample(air, stone), 40, stone));
        assertFalse(NativeTerrainProof.survivingSurfacePredicate(opening, 30, new NativeNoiseCursor.Sample(air, air), 40, stone));
        assertTrue(NativeTerrainProof.survivingSurfacePredicate(opening, 30, new NativeNoiseCursor.Sample(water, null), 40, stone));
        assertFalse(NativeTerrainProof.survivingSurfacePredicate(opening, 40, new NativeNoiseCursor.Sample(water, null), 40, stone));
    }

    private static ChunkNoiseSampler makeSampler(net.minecraft.world.chunk.Chunk chunk, ChunkPos pos,
            net.minecraft.world.gen.noise.NoiseConfig noise, ChunkGeneratorSettings settings) {
        var pieces = new ObjectArrayList<StructureWeightSampler.Piece>();
        pieces.add(new StructureWeightSampler.Piece(new BlockBox(pos.getStartX() + 3, 60, pos.getStartZ() + 3,
                pos.getStartX() + 10, 72, pos.getStartZ() + 10), StructureTerrainAdaptation.BEARD_THIN, 0));
        var weights = new StructureWeightSampler(pieces.iterator(), new ObjectArrayList<JigsawJunction>().iterator());
        return ChunkNoiseSampler.create(chunk, noise, weights, settings, CanonicalAquifer.fluids(settings), Blender.getNoBlending());
    }

    private static ProtoChunk chunk(ChunkPos column, Registry<Biome> biomes, ChunkGeneratorSettings settings) {
        var shape = settings.generationShapeConfig();
        var result = new ProtoChunk(column, UpgradeData.NO_UPGRADE_DATA,
                net.minecraft.world.HeightLimitView.create(shape.minimumY(), shape.height()), biomes, null);
        result.setStatus(ChunkStatus.BIOMES);
        return result;
    }
}
