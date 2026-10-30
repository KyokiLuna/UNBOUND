package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.FrameConstants;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.VegetationPatchFeature;
import net.minecraft.world.gen.feature.VegetationPatchFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.junit.jupiter.api.Test;

/** Actual vanilla vegetation loops must attach their chance/column/provider draws to the same logical positions. */
class GenerationVegetationOrderTest {
    @Test void nativeInputSetAndOrdinaryVanillaIdentityArePreserved() {
        Set<BlockPos> input = new HashSet<>(List.of(new BlockPos(4, -3, 2), new BlockPos(-1, -2, 7), new BlockPos(4, -4, 3)));
        assertNull(GenerationContext.current());
        assertSame(input, GenerationPositionOrder.canonical(input), "ordinary vanilla must keep its original set");
        var sampling = new WorldgenSampling(0xcafe_71aeL);
        var generation = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        Set<BlockPos> ordered = generation.call(() -> GenerationPositionOrder.canonical(input));
        assertNotSame(input, ordered);
        assertEquals(input, ordered);
        assertEquals(List.of(new BlockPos(-1, -2, 7), new BlockPos(4, -4, 3), new BlockPos(4, -3, 2)), new ArrayList<>(ordered));
        ordered.remove(new BlockPos(-1, -2, 7));
        assertEquals(3, input.size(), "canonical iteration must never mutate a feature's selected ground positions");
    }

    @Test void dryAndWaterloggedNativeLoopsKeepCompleteCaveVineStatesAcrossFrames() throws Exception {
        var sampling = new WorldgenSampling(0xcafe_71aeL);
        var frame = WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO);
        var a = sampling.logical.context(frame);
        var b = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        for (VegetationPatchFeature feature : List.of((VegetationPatchFeature) Feature.VEGETATION_PATCH,
                (VegetationPatchFeature) Feature.WATERLOGGED_VEGETATION_PATCH)) {
            var first = vines(sampling, a, feature, 0);
            var second = vines(sampling, b, feature, -FrameConstants.SECTOR_BLOCKS);
            assertTrue(first.values().stream().filter(state -> state.isOf(Blocks.CAVE_VINES) || state.isOf(Blocks.CAVE_VINES_PLANT)).count() >= 5,
                    "fixture must execute real vanilla column heights and berry/age providers");
            List<String> different = new ArrayList<>();
            Set<BlockPos> positions = new HashSet<>(first.keySet()); positions.addAll(second.keySet());
            for (BlockPos pos : positions) {
                BlockState x = first.getOrDefault(pos, Blocks.AIR.getDefaultState()), y = second.getOrDefault(pos, Blocks.AIR.getDefaultState());
                if (x != y) different.add(pos + ": " + x + " vs " + y);
            }
            assertTrue(different.isEmpty(), feature.getClass().getSimpleName() + " changed " + different.size()
                    + " actual vine states after frame translation; sample=" + different.stream().limit(8).toList());
        }
    }

    private static Map<BlockPos, BlockState> vines(WorldgenSampling sampling, GenerationContext generation,
            VegetationPatchFeature feature, int shift) throws Exception {
        // Keep the exact native .08 probability, nested cave_vine_in_moss, and its height/berry/age providers.
        var patch = sampling.lookup.getWrapperOrThrow(RegistryKeys.CONFIGURED_FEATURE).getOrThrow(
                RegistryKey.of(RegistryKeys.CONFIGURED_FEATURE, new Identifier("minecraft", "moss_patch_ceiling")));
        var config = (VegetationPatchFeatureConfig) patch.value().config();
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        Set<BlockPos> ground = new HashSet<>();
        // A native ceiling patch radius4..7 can produce more than96 positions. HashSet then grows to
        // capacity256, where a one-sector physical translation changes its bucket traversal.
        for (int x = 0; x < 12; x++) for (int z = 0; z < 12; z++) {
            int y = -1 - Math.floorMod(x * 3 + z * 5, 4);
            BlockPos pos = new BlockPos(shift + x, y, z - shift);
            ground.add(pos); blocks.put(pos, Blocks.MOSS_BLOCK.getDefaultState());
        }
        StructureWorldAccess world = (StructureWorldAccess) Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> blocks.getOrDefault((BlockPos) args[0], Blocks.AIR.getDefaultState());
                    case "setBlockState" -> { blocks.put(((BlockPos) args[0]).toImmutable(), (BlockState) args[1]); yield true; }
                    case "isValidForSetBlock" -> true;
                    case "getBottomY" -> -64;
                    case "getHeight" -> 384;
                    case "getTopY" -> 320;
                    default -> throw new UnsupportedOperationException("Unexpected native vegetation operation: " + method);
                });
        Random random = Random.create(0x701a_71aeL);
        var context = new FeatureContext<>(Optional.empty(), world, sampling.logical, random, new BlockPos(shift, -2, -shift), config);
        Method generate = VegetationPatchFeature.class.getDeclaredMethod("generateVegetation", FeatureContext.class,
                StructureWorldAccess.class, VegetationPatchFeatureConfig.class, Random.class, Set.class, int.class, int.class);
        generate.setAccessible(true);
        generation.run(() -> {
            try { generate.invoke(feature, context, world, config, random, ground, 3, 3); }
            catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
        });
        Map<BlockPos, BlockState> normalized = new HashMap<>();
        blocks.forEach((pos, state) -> normalized.put(pos.add(-shift, 0, shift), state));
        return normalized;
    }
}
