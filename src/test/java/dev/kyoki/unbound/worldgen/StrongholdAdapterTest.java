package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationChunkGeometry;
import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import dev.kyoki.unbound.spatial.GridMath;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalStrongholdRings;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import org.junit.jupiter.api.Test;

class StrongholdAdapterTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @Test void finiteVanillaCandidatesMatchIndependentRandomAndRingGolden() {
        // Independent Python implementation of the 48-bit LCG and source ring progression, seed 12345, distance32/spread3/count128.
        var candidates = LogicalStrongholds.vanillaCandidates(12345, 32, 3, 128);
        assertEquals(128, candidates.size());
        int[] indices = {0, 1, 2, 3, 7, 31, 63, 126, 127};
        int[][] chunks = {{-105, 124}, {-39, -107}, {114, 21}, {293, 0}, {-177, -306}, {469, -534}, {1011, -371}, {-448, 1441}, {-1163, 868}};
        long[] splitSeeds = {-3078921119283744887L, 4344647195749500666L, 8265573421575953197L, -4263262838430303025L,
                6472265773460362391L, -8750040877746075818L, 8154790603344429170L, 7126723266816671404L, 5783091486001290789L};
        for (int i = 0; i < indices.length; i++) {
            assertEquals(new ChunkPos(chunks[i][0], chunks[i][1]), candidates.get(indices[i]).chunk());
            assertEquals(splitSeeds[i], candidates.get(indices[i]).biomeSeed());
        }
        assertThrows(UnsupportedOperationException.class, () -> candidates.clear());
    }

    @Test void finiteCandidatesAreDeterministicAndKeepVanillaZeroCountBehaviour() {
        assertEquals(List.of(), LogicalStrongholds.vanillaCandidates(123, 32, 3, 0));
        assertEquals(LogicalStrongholds.vanillaCandidates(-1, 32, 3, 128), LogicalStrongholds.vanillaCandidates(-1, 32, 3, 128));
        assertNotEquals(LogicalStrongholds.vanillaCandidates(1, 32, 3, 128), LogicalStrongholds.vanillaCandidates(2, 32, 3, 128));
    }

    @Test void finiteNativeBoundsKeepTheFullBiomeAdjustmentMarginAndEmptyPlacements() {
        var sampling = new WorldgenSampling(0x5710_8a11L);
        ChunkPos raw = LogicalStrongholds.vanillaCandidates(sampling.seed, 32, 3, 1).get(0).chunk();
        var preferred = GenerationChunkGeometry.atOrigin(SPACE, raw.x + 7, raw.z - 7);
        var biomes = new PreferredBiomeSource(sampling, preferred, false);
        var generator = new LogicalChunkGenerator(biomes, sampling.settings, new Identifier(SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = generator.context(FrameState.zero(SPACE));
        var placement = new ConcentricRingsStructurePlacement(32, 3, 1, RegistryEntryList.of(biomes.preferred));
        var target = GenerationChunkGeometry.physical(context.frame().origin(), SPACE, preferred);
        assertEquals(List.of(new ChunkPos(target.x(), target.z())),
                LogicalStrongholds.candidates(context, placement, target.x(), target.z(), 0),
                "native biome adjustment can place a candidate beyond both finite raw bounds");
        assertEquals(57 * 57, biomes.samples.get(), "the native112-block search actually supplies the adjusted candidate");
        var empty = new ConcentricRingsStructurePlacement(32, 3, 0, RegistryEntryList.of(biomes.preferred));
        assertEquals(List.of(), LogicalStrongholds.candidates(context, empty, target.x(), target.z(), 0));
        assertEquals(57 * 57, biomes.samples.get(), "empty native placements never sample biomes");
    }

    @Test void outerPreferredBiomeAdjustmentMovesCandidateIntoZeroRadiusPlacementQuery() {
        Fixture f = fixture(BigInteger.valueOf(37));
        var physical = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.preferred());
        assertTrue(LogicalStrongholds.candidates(f.context(), f.placement(), physical.x(), physical.z(), 0)
                .contains(new ChunkPos(physical.x(), physical.z())), "outer candidate must move into its native preferred-biome chunk");
        assertTrue(LogicalStrongholds.isStartChunk(f.context(), f.placement(), physical.x(), physical.z()));
        var raw = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.raw());
        assertFalse(LogicalStrongholds.isStartChunk(f.context(), f.placement(), raw.x(), raw.z()), "unadjusted candidate must not remain a second start");
        assertTrue(f.biomes().samples.get() > 0 && f.biomes().samples.get() <= 57 * 57,
                "one lazy local candidate must perform at most the native112-block biome search");
        int samples = f.biomes().samples.get();
        for (int i = 0; i < 20; i++) assertTrue(LogicalStrongholds.isStartChunk(f.context(), f.placement(), physical.x(), physical.z()));
        assertEquals(samples, f.biomes().samples.get(), "repeated local placement must reuse the bounded adjustment cache");
    }

    @Test void cachedStartWindowsMatchPointQueriesAcrossSignedBoundariesAndFrames() {
        Fixture f = fixture(BigInteger.valueOf(37));
        var target = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.preferred());
        var raw = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.raw());
        var moved = f.context().generator().context(f.context().frame().moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ONE));
        for (int[] point : new int[][]{{target.x(), target.z()}, {raw.x(), raw.z()}, {-65, -65}, {-64, -64}, {-63, -63},
                {-1, -1}, {0, 0}, {1, 1}, {63, 63}, {64, 64}, {65, 65}}) {
            boolean expected = LogicalStrongholds.candidates(f.context(), f.placement(), point[0], point[1], 0).contains(new ChunkPos(point[0], point[1]));
            assertEquals(expected, LogicalStrongholds.isStartChunk(f.context(), f.placement(), point[0], point[1]));
            int x = point[0] - FrameConstants.SECTOR_CHUNKS, z = point[1] + FrameConstants.SECTOR_CHUNKS;
            assertEquals(expected, LogicalStrongholds.candidates(moved, f.placement(), x, z, 0).contains(new ChunkPos(x, z)));
            assertEquals(expected, LogicalStrongholds.isStartChunk(moved, f.placement(), x, z));
        }
        var origin = f.context().frame().origin();
        var alias = f.context().generator().context(new FrameState(new SimulationOrigin(new SpaceId("unbound:teststorage"), origin.sectorX(), origin.sectorZ()), BigInteger.ZERO));
        assertTrue(LogicalStrongholds.isStartChunk(alias, f.placement(), target.x(), target.z()), "storage aliases retain canonical generation geometry");
        int limit = PhysicalChunkPosition.LIMIT + GenerationChunkPosition.QUERY_HALO_CHUNKS;
        assertThrows(IllegalArgumentException.class, () -> LogicalStrongholds.isStartChunk(f.context(), f.placement(), limit, 0));
        assertThrows(IllegalArgumentException.class, () -> LogicalStrongholds.isStartChunk(f.context(), f.placement(), -limit - 1, 0));
    }

    @Test void nativeShouldGenerateDispatchesLogicalRingsAtAnEnormousFrame() {
        Fixture f = fixture(BigInteger.TEN.pow(100));
        var preferred = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.preferred());
        var raw = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.raw());
        // The production entrypoint must intercept before native consults a finite calculator list.
        // Frequency is1 and there is no exclusion zone, so this path does not otherwise need a calculator.
        assertTrue(f.context().call(() -> f.placement().shouldGenerate(null,preferred.x(),preferred.z())));
        assertFalse(f.context().call(() -> f.placement().shouldGenerate(null,raw.x(),raw.z())));
    }

    @Test void enormousOuterAdjustmentAndLocateCandidatesAreFrameIndependentAndLocal() {
        Fixture f = fixture(BigInteger.TEN.pow(100));
        Fixture independent = fixture(BigInteger.TEN.pow(100));
        var first = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.preferred());
        GenerationContext translated = independent.context().generator().context(independent.context().frame().moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ONE));
        var second = GenerationChunkGeometry.physical(translated.frame().origin(), SPACE, f.preferred());
        assertEquals(List.of(new ChunkPos(first.x(), first.z())), LogicalStrongholds.candidates(f.context(), f.placement(), first.x(), first.z(), 0));
        assertEquals(List.of(new ChunkPos(second.x(), second.z())), LogicalStrongholds.candidates(translated, independent.placement(), second.x(), second.z(), 0));
        assertTrue(LogicalStrongholds.isStartChunk(translated, independent.placement(), second.x(), second.z()));
        assertEquals(57 * 57, f.biomes().samples.get(), "huge ring query must adjust one local candidate once, not enumerate a ring");
        assertEquals(57 * 57, independent.biomes().samples.get(), "independent translated adapter must execute its own bounded native search");
    }

    @Test void missingPreferredBiomeRetainsRawOuterStartAfterBoundedNativeSearch() {
        Fixture f = fixture(BigInteger.valueOf(51));
        var placement = new ConcentricRingsStructurePlacement(32, 3, 128, RegistryEntryList.of(List.<RegistryEntry<Biome>>of()));
        var raw = GenerationChunkGeometry.physical(f.context().frame().origin(), SPACE, f.raw());
        assertEquals(List.of(new ChunkPos(raw.x(), raw.z())), LogicalStrongholds.candidates(f.context(), placement, raw.x(), raw.z(), 0));
        assertTrue(LogicalStrongholds.isStartChunk(f.context(), placement, raw.x(), raw.z()));
        assertEquals(57 * 57, f.biomes().samples.get(), "no-match fallback must still run the bounded native search once");
    }

    @Test void outerNativeReservoirSelectionIsStableAcrossIndependentFarFrames() {
        Fixture first = fixture(BigInteger.TEN.pow(30), true), second = fixture(BigInteger.TEN.pow(30), true);
        var translated = second.context().generator().context(second.context().frame().moved(BigInteger.ONE.negate(), BigInteger.ONE, BigInteger.ONE.negate()));
        var a = GenerationChunkGeometry.physical(first.context().frame().origin(), SPACE, first.raw());
        var b = GenerationChunkGeometry.physical(translated.frame().origin(), SPACE, second.raw());
        var resultA = LogicalStrongholds.candidates(first.context(), first.placement(), a.x(), a.z(), 8);
        var resultB = LogicalStrongholds.candidates(translated, second.placement(), b.x(), b.z(), 8);
        assertEquals(1, resultA.size()); assertEquals(1, resultB.size());
        assertEquals(GenerationChunkGeometry.logical(first.context().frame().origin(), SPACE, resultA.get(0).x, resultA.get(0).z),
                GenerationChunkGeometry.logical(translated.frame().origin(), SPACE, resultB.get(0).x, resultB.get(0).z));
        assertEquals(57 * 57, first.biomes().samples.get()); assertEquals(57 * 57, second.biomes().samples.get());
    }

    @Test void nativeOuterPlacementRemainsLocalAtASymbolicDiagonalChart() {
        ExactInteger ring=ExactInteger.pow2(ExactInteger.TEN.pow(100)).floorDivRem(192)[0];
        Fixture first=fixture(ring,false),independent=fixture(ring,false);
        var a=GenerationChunkGeometry.physical(first.context().frame().origin(),SPACE,first.preferred());
        assertTrue(first.context().call(()->first.placement().shouldGenerate(null,a.x(),a.z())));
        var translated=independent.context().generator().context(independent.context().frame().moved(BigInteger.ONE,BigInteger.ONE.negate(),BigInteger.ONE));
        var b=GenerationChunkGeometry.physical(translated.frame().origin(),SPACE,independent.preferred());
        assertEquals(List.of(new ChunkPos(a.x(),a.z())),LogicalStrongholds.candidates(first.context(),first.placement(),a.x(),a.z(),0));
        assertEquals(List.of(new ChunkPos(b.x(),b.z())),LogicalStrongholds.candidates(translated,independent.placement(),b.x(),b.z(),0));
        assertTrue(translated.call(()->independent.placement().shouldGenerate(null,b.x(),b.z())));
        var raw=GenerationChunkGeometry.physical(first.context().frame().origin(),SPACE,first.raw());
        assertEquals(LogicalStrongholds.candidates(first.context(),first.placement(),raw.x(),raw.z(),0).contains(new ChunkPos(raw.x(),raw.z())),
                LogicalStrongholds.isStartChunk(first.context(),first.placement(),raw.x(),raw.z()));
        assertFalse(LogicalStrongholds.isStartChunk(first.context(),first.placement(),raw.x(),raw.z()),"the moved symbolic candidate does not leave a second start");
        assertEquals(57*57,first.biomes().samples.get());assertEquals(57*57,independent.biomes().samples.get());
    }

    private record Fixture(GenerationContext context, ConcentricRingsStructurePlacement placement,
                           LogicalChunkKey raw, LogicalChunkKey preferred, PreferredBiomeSource biomes) { }

    private static Fixture fixture(BigInteger ring) {
        return fixture(ring, false);
    }

    private static Fixture fixture(BigInteger ring, boolean allPreferred) {
        return fixture(ExactInteger.of(ring),allPreferred);
    }

    private static Fixture fixture(ExactInteger ring, boolean allPreferred) {
        var sampling = new WorldgenSampling(0x5710_8a11L);
        var raw = new LogicalStrongholdRings(sampling.seed, SPACE, List.of()).candidate(ring, ExactInteger.ZERO);
        var preferred = new LogicalChunkKey(SPACE, raw.x().add(BigInteger.valueOf(6)), raw.z().subtract(BigInteger.valueOf(3)));
        var x = GridMath.split(preferred.x(), FrameConstants.SECTOR_CHUNKS);
        var z = GridMath.split(preferred.z(), FrameConstants.SECTOR_CHUNKS);
        var frame = new FrameState(new SimulationOrigin(SPACE, x.index(), z.index()), BigInteger.ZERO);
        var biomes = new PreferredBiomeSource(sampling, preferred, allPreferred);
        var generator = new LogicalChunkGenerator(biomes, sampling.settings, new Identifier(SPACE.value()));
        generator.initializeSampling(sampling.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), sampling.seed);
        var context = generator.context(frame);
        var placement = new ConcentricRingsStructurePlacement(32, 3, 128, RegistryEntryList.of(biomes.preferred));
        // Establish the fixture through actual native locateBiome before testing the production adapter.
        var local = GenerationChunkGeometry.physical(frame.origin(), SPACE, raw);
        var found = context.call(() -> biomes.locateBiome(local.x() * 16 + 8, 0, local.z() * 16 + 8,
                112, placement.getPreferredBiomes()::contains, Random.create(1), generator.noise(context).getMultiNoiseSampler()));
        assertNotNull(found, "native112-block preferred-biome search must actually find the moved fixture");
        var foundKey = GenerationChunkGeometry.logical(frame.origin(), SPACE, new ChunkPos(found.getFirst()).x, new ChunkPos(found.getFirst()).z);
        if (allPreferred) assertTrue(GenerationChunkGeometry.withinSquare(foundKey, raw, 7, 0));
        else assertEquals(preferred, foundKey);
        assertEquals(57 * 57, biomes.samples.get());
        biomes.samples.set(0);
        return new Fixture(context, placement, raw, preferred, biomes);
    }

    /** Overrides only biome lookup; locateBiome is vanilla's unmodified bounded reservoir search. */
    private static final class PreferredBiomeSource extends BiomeSource {
        final RegistryEntry<Biome> preferred, other;
        final LogicalChunkKey target;
        final boolean allPreferred;
        final AtomicInteger samples = new AtomicInteger();
        PreferredBiomeSource(WorldgenSampling sampling, LogicalChunkKey target, boolean allPreferred) {
            preferred = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
            other = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.DESERT);
            this.target = target;
            this.allPreferred = allPreferred;
        }
        @Override protected Codec<? extends BiomeSource> getCodec() { return Codec.unit(this); }
        @Override protected Stream<RegistryEntry<Biome>> biomeStream() { return Stream.of(preferred, other); }
        @Override public RegistryEntry<Biome> getBiome(int x, int y, int z, MultiNoiseUtil.MultiNoiseSampler sampler) {
            samples.incrementAndGet();
            assertEquals(0, y, "stronghold adjustment must use canonical sourceY0, independent of the live slab");
            assertTrue(Math.abs(x) <= FrameConstants.SECTOR_BLOCKS / 4 + 32 && Math.abs(z) <= FrameConstants.SECTOR_BLOCKS / 4 + 32,
                    "native biome sampler must only receive bounded chart coordinates");
            var generation = GenerationContext.current(); assertNotNull(generation);
            var logical = GenerationChunkGeometry.logical(generation.frame().origin(), SPACE, Math.floorDiv(x, 4), Math.floorDiv(z, 4));
            return allPreferred || target.equals(logical) ? preferred : other;
        }
    }
}
