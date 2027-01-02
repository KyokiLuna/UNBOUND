package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;
import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.OreFeatureConfig.Target;
import net.minecraft.world.gen.feature.util.FeatureContext;
import net.minecraft.world.tick.SimpleTickScheduler;
import org.junit.jupiter.api.Test;

/** Runs in a separate Fabric JVM per probe. No exposure draws, so every read starts a target loop. */
public class OreCallbackTest {
    private static List<Target> expected;
    private static boolean veto;
    private static int calls;

    public static Iterator<Target> intercept(List<Target> list, Iterator<Target> iterator) {
        assertSame(expected, list);
        assertFalse(iterator instanceof OreTargetCursor, "a mod may retain the returned iterator");
        calls++;
        return veto ? Collections.emptyIterator() : iterator;
    }

    @Test void foreignHandlerCanObserveOrRejectEveryPlacement() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME)
                .getOrThrow(BiomeKeys.PLAINS).value());
        var feature = new OreFeature(OreFeatureConfig.CODEC);
        assertFalse(OreFeatureHooks.canReplace(), "extra handlers must keep the original operations");
        var iron = Blocks.IRON_ORE.getDefaultState();
        var first = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.STONE), iron);
        var miss = OreFeatureConfig.createTarget(new BlockMatchRuleTest(Blocks.DIRT), iron);
        var pair = ImmutableList.of(miss, first);
        for (boolean privateWorld : new boolean[]{true, false}) {
            for (var targets : List.of(ImmutableList.of(first), pair, new ArrayList<>(pair))) {
                var config = new OreFeatureConfig(targets, 16);
                expected = config.targets;
                int seen = 0;
                long next = 0;
                for (int pass = 0; pass < 3; pass++) {
                    var section = new CountingSection(biomes);
                    var random = Random.create(42);
                    var placement = new FeatureContext<>(Optional.empty(), world(biomes, section, privateWorld),
                            null, random, new BlockPos(8, 8, 8), config);
                    veto = pass == 1;
                    calls = 0;
                    assertEquals(!veto, feature.generate(placement));
                    assertTrue(section.reads > 0);
                    assertEquals(section.reads, calls);
                    assertEquals(veto ? 0 : calls, section.writes);
                    assertEquals(0, section.locks);
                    if (pass == 0) {
                        seen = calls;
                        next = random.nextLong();
                    } else {
                        assertEquals(seen, calls);
                        assertEquals(next, random.nextLong());
                    }
                }
            }
        }
    }

    private static final class CountingSection extends ChunkSection {
        int reads, writes, locks;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        @Override public void lock() { super.lock(); locks++; }
        @Override public void unlock() { super.unlock(); locks--; }
        @Override public BlockState getBlockState(int x, int y, int z) {
            assertEquals(1, locks);
            reads++;
            return Blocks.STONE.getDefaultState();
        }
        @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) {
            assertEquals(1, locks);
            assertFalse(lock);
            assertTrue(state.isOf(Blocks.IRON_ORE));
            writes++;
            return Blocks.STONE.getDefaultState();
        }
    }

    private static StructureWorldAccess world(Registry<Biome> biomes, ChunkSection section, boolean privateWorld) {
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new SimpleTickScheduler<>(), new SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
        Class<?>[] interfaces = privateWorld ? new Class<?>[]{StructureWorldAccess.class, PrivatePatchRegion.class}
                : new Class<?>[]{StructureWorldAccess.class};
        return (StructureWorldAccess) Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                interfaces, (proxy, method, args) -> switch (method.getName()) {
                    case "getBottomY" -> 0;
                    case "getHeight", "getTopY" -> 16;
                    case "isValidForSetBlock" -> !chunk.isOutOfHeightLimit((BlockPos)args[0]);
                    case "getChunk" -> {
                        assertEquals(0, args[0]);
                        assertEquals(0, args[1]);
                        yield chunk;
                    }
                    default -> {
                        if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
                        throw new AssertionError(method);
                    }
                });
    }
}
