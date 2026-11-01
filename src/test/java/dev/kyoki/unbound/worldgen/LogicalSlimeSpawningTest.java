package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Difficulty;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import org.junit.jupiter.api.Test;

class LogicalSlimeSpawningTest {
    @Test void actualNativePredicatePreservesHeightBandsRandomDrawsAndPhysicalGeometryAcrossFrames() {
        var sampling = new WorldgenSampling(71); var base = FrameState.zero(WorldgenSampling.SPACE);
        ChunkPos chunk = slimeChunk(sampling.seed); var supportQueries = new ArrayList<BlockPos>();
        for (boolean swamp : new boolean[]{false, true}) {
            var world = world(sampling, swamp, supportQueries);
            for (int logicalY : new int[]{-100, 39, 40, 50, 51, 60, 69, 70, 100}) {
                var logicalPos = chunk.getBlockPos(3, logicalY, 5); var expectedDraws = new ArrayList<String>();
                boolean expected = SlimeEntity.canSpawn(EntityType.SLIME, world, SpawnReason.NATURAL, logicalPos, zeroRandom(expectedDraws));
                for (int page : new int[]{-1, 0, 1}) for (int horizontal : new int[]{-1, 0, 1}) {
                    var frame = base.moved(BigInteger.valueOf(horizontal), BigInteger.valueOf(-horizontal), BigInteger.ZERO).movedPages(page);
                    var context = sampling.logical.context(frame);
                    var physical = logicalPos.add(-horizontal * FrameConstants.SECTOR_BLOCKS, -page * 256, horizontal * FrameConstants.SECTOR_BLOCKS);
                    var actualDraws = new ArrayList<String>(); supportQueries.clear();
                    boolean actual = LogicalSlimeSpawning.inContext(context, false, world, physical,
                            () -> SlimeEntity.canSpawn(EntityType.SLIME, world, SpawnReason.NATURAL, physical, zeroRandom(actualDraws)));
                    assertEquals(expected, actual, swamp + " logical=" + logicalPos + " frame=" + frame);
                    assertEquals(expectedDraws, actualDraws, "native branch order and caller RNG consumption remain unchanged");
                    assertTrue(supportQueries.stream().allMatch(pos -> pos.equals(physical.down())), "only original physical support geometry is queried");
                    assertNull(GenerationContext.current());
                }
            }
        }
    }

    @Test void symbolicAltitudesAndPrivateCanonicalYRemainDistinctWithoutLeakingScope() {
        var sampling = new WorldgenSampling(71); var huge = ExactInteger.parse("2^(10^100)");
        var chunk = slimeChunk(sampling.seed); var pos = chunk.getBlockPos(3, 60, 5);
        var swamp = world(sampling, true, new ArrayList<>());
        for (var sector : new ExactInteger[]{huge, huge.negate()}) {
            var context = sampling.logical.context(new FrameState(SimulationOrigin.zero(WorldgenSampling.SPACE), sector));
            boolean runtime = LogicalSlimeSpawning.inContext(context, false, swamp, pos,
                    () -> SlimeEntity.canSpawn(EntityType.SLIME, swamp, SpawnReason.NATURAL, pos, zeroRandom(new ArrayList<>())));
            assertEquals(sector.signum() < 0, runtime, "only negative logical strata are below the underground cutoff");
            assertTrue(LogicalSlimeSpawning.inContext(context, true, swamp, pos,
                    () -> SlimeEntity.canSpawn(EntityType.SLIME, swamp, SpawnReason.NATURAL, pos, zeroRandom(new ArrayList<>()))),
                    "a private canonical source must not add the physical frame's Y again");
            var failure = new IllegalStateException("native predicate failure");
            assertSame(failure, assertThrows(IllegalStateException.class, () -> LogicalSlimeSpawning.inContext(context, false, swamp, pos, () -> { throw failure; })));
            assertNull(GenerationContext.current());
            assertTrue(SlimeEntity.canSpawn(EntityType.SLIME, swamp, SpawnReason.NATURAL, pos, zeroRandom(new ArrayList<>())), "unscoped/native controls survive an exceptional logical call");
        }
    }

    @Test void exactLogicalChunkSeedsKeepNativeInnerValuesAndSymbolicFrameIdentity() {
        var sampling = new WorldgenSampling(71); var base = FrameState.zero(WorldgenSampling.SPACE);
        for (long seed : new long[]{Long.MIN_VALUE, 71, Long.MAX_VALUE}) for (int x : new int[]{-97, -1, 0, 37}) for (int z : new int[]{-71, 0, 83}) {
            var nativeRandom = ChunkRandom.getSlimeRandom(x, z, seed, 987234911L);
            var context = sampling.logical.context(base.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
            var logicalRandom = LogicalSlimeSpawning.slimeRandom(context, x - FrameConstants.SECTOR_CHUNKS, z + FrameConstants.SECTOR_CHUNKS, seed, 987234911L);
            for (int draw = 0; draw < 8; draw++) assertEquals(nativeRandom.nextLong(), logicalRandom.nextLong(), "native signed-int overflow and RNG identity remain exact in the original chart");
        }
        var huge = ExactInteger.parse("2^(10^100)");
        var far = new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, huge.negate(), huge), huge.negate());
        var first = sampling.logical.context(far); var second = sampling.logical.context(far.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        for (int x : new int[]{-17, 0, 37}) for (int z : new int[]{-31, 0, 29}) {
            var a = LogicalSlimeSpawning.slimeRandom(first, x, z, sampling.seed, 987234911L);
            var b = LogicalSlimeSpawning.slimeRandom(second, x - FrameConstants.SECTOR_CHUNKS, z + FrameConstants.SECTOR_CHUNKS, sampling.seed, 987234911L);
            var expected = Random.create(first.columnSeed(sampling.seed, 0x534c494d4543484bL ^ 987234911L, x * 16, z * 16));
            for (int draw = 0; draw < 8; draw++) { long value = expected.nextLong(); assertEquals(value, a.nextLong()); assertEquals(value, b.nextLong()); }
        }
    }

    private static ChunkPos slimeChunk(long seed) {
        for (int z = -16; z <= 16; z++) for (int x = -16; x <= 16; x++)
            if (ChunkRandom.getSlimeRandom(x, z, seed, 987234911L).nextInt(10) == 0) return new ChunkPos(x, z);
        throw new AssertionError("native fixture has no slime chunk");
    }

    @SuppressWarnings("unchecked")
    private static StructureWorldAccess world(WorldgenSampling sampling, boolean swamp, List<BlockPos> supports) {
        Biome biome = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(swamp ? BiomeKeys.SWAMP : BiomeKeys.PLAINS).value();
        RegistryEntry<Biome> entry = (RegistryEntry<Biome>)Proxy.newProxyInstance(RegistryEntry.class.getClassLoader(), new Class<?>[]{RegistryEntry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isIn" -> swamp && BiomeTags.ALLOWS_SURFACE_SLIME_SPAWNS.equals(args[0]);
                    case "value" -> biome;
                    default -> throw new AssertionError("Unexpected native biome query " + method.getName());
                });
        return (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(), new Class<?>[]{StructureWorldAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDifficulty" -> Difficulty.NORMAL;
                    case "getBiome" -> entry;
                    case "getMoonSize" -> 1.0f;
                    case "getLightLevel" -> 0;
                    case "getSeed" -> sampling.seed;
                    case "getBlockState" -> { supports.add(((BlockPos)args[0]).toImmutable()); yield Blocks.STONE.getDefaultState(); }
                    default -> throw new AssertionError("Unexpected native slime world query " + method.getName());
                });
    }

    private static Random zeroRandom(List<String> calls) {
        return (Random)Proxy.newProxyInstance(Random.class.getClassLoader(), new Class<?>[]{Random.class}, (proxy, method, args) -> switch (method.getName()) {
            case "nextFloat" -> { calls.add("float"); yield 0.0f; }
            case "nextInt" -> { calls.add("int:" + args[0]); yield 0; }
            default -> throw new AssertionError("Unexpected native slime RNG query " + method.getName());
        });
    }
}
