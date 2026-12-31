package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.feature.HugeFungusFeatureConfig;
import net.minecraft.world.gen.feature.TreeConfiguredFeatures;
import org.junit.jupiter.api.Test;

class HugeFungusTest {
    @Test void compareBothNativeFungiWithIndependentStorageAcrossEdgesAndHeightLimit() {
        var lookup = WorldgenSampling.registries();
        var settings = lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.NETHER);
        var generator = new NoiseChunkGenerator(new FixedBiomeSource(lookup.getWrapperOrThrow(RegistryKeys.BIOME)
                .getOrThrow(BiomeKeys.CRIMSON_FOREST)), settings);
        assertEquals(128, generator.getWorldHeight());
        for (var key : List.of(TreeConfiguredFeatures.CRIMSON_FUNGUS, TreeConfiguredFeatures.WARPED_FUNGUS)) {
            var feature = lookup.getWrapperOrThrow(RegistryKeys.CONFIGURED_FEATURE).getOrThrow(key).value();
            var config = (HugeFungusFeatureConfig)feature.config();
            int stems = 0, caps = 0, lights = 0, tips = 0, edges = 0, tallest = 0, writes = 0;
            for (int seed = 0; seed < 256; seed++) {
                int y = seed < 240 ? 1 : seed < 248 ? 125 : 40;
                var origin = new BlockPos((seed & 1) * 15, y, (seed & 2) == 0 ? 0 : 15);
                var floor = seed >= 248 ? Blocks.NETHERRACK.getDefaultState() : config.validBaseBlock;
                OreContribution.Host host = (x, h, z) -> h == y - 1 && x == origin.getX() && z == origin.getZ()
                        ? floor : h == y + 2 && x == origin.getX() && z == origin.getZ()
                        ? Blocks.RED_MUSHROOM.getDefaultState() : Blocks.AIR.getDefaultState();
                var expected = new HashMap<BlockPos, BlockState>();
                var overlay = new OreWrites(host);
                var reference = new Xoroshiro128PlusPlusRandom(seed);
                var random = new Xoroshiro128PlusPlusRandom(seed);
                boolean grew = feature.generate(region(host, expected, null), generator, reference, origin);
                assertEquals(seed < 240, grew);
                assertEquals(grew, feature.generate(region(host, null, overlay), generator, random, origin));
                assertEquals(reference.nextLong(), random.nextLong());
                var frozen = overlay.freeze(0);
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int ox = dx * 16, oz = dz * 16, column = OreContribution.column(dx, dz);
                    var actual = new HashMap<BlockPos, BlockState>();
                    var merger = new NetherVines(-16, 128, h -> true,
                            (x, h, z) -> actual.getOrDefault(new BlockPos(x + ox, h, z + oz), host.at(x + ox, h, z + oz)),
                            (x, h, z, state) -> assertNull(actual.put(new BlockPos(x + ox, h, z + oz), state)));
                    for (int i = frozen.start(column); i < frozen.end(column); i++) {
                        var pos = new BlockPos(ox + frozen.x(i), frozen.y(i), oz + frozen.z(i));
                        assertSame(host.at(pos.getX(), pos.getY(), pos.getZ()), frozen.host(i));
                        if (frozen.vine(i)) i = merger.publish(frozen, column, 0, i) - 1;
                        else assertNull(actual.put(pos, frozen.state(i)));
                    }
                    for (var entry : actual.entrySet()) {
                        var pos = entry.getKey();
                        var state = entry.getValue();
                        assertSame(expected.remove(pos), state);
                        assertTrue(Math.abs(pos.getX() - origin.getX()) <= 4 && Math.abs(pos.getZ() - origin.getZ()) <= 4);
                        assertTrue(pos.getY() >= y - 11 && pos.getY() <= y + 26);
                        tallest = Math.max(tallest, pos.getY() - y);
                        if (state == config.stemState) stems++;
                        if (state == config.hatState) caps++;
                        if (state == config.decorationState) lights++;
                        if (state.isOf(Blocks.WEEPING_VINES)) {
                            assertTrue(state.get(net.minecraft.block.AbstractPlantStemBlock.AGE) >= 23);
                            tips++;
                        }
                        if (dx != 0 || dz != 0) edges++;
                        writes++;
                    }
                }
                assertTrue(expected.isEmpty(), expected::toString);
            }
            System.out.println("UNBOUND_FUNGUS " + key.getValue() + " writes=" + writes + " edges=" + edges
                    + " stems=" + stems + " caps=" + caps + " lights=" + lights + " tips=" + tips + " tallest=" + tallest);
            assertTrue(stems > 0 && caps > 0 && lights > 0 && edges > 0);
            assertEquals(key == TreeConfiguredFeatures.CRIMSON_FUNGUS, tips > 0);
            assertEquals(26, tallest);
        }
    }

    @SuppressWarnings("unchecked")
    private static StructureWorldAccess region(OreContribution.Host host, HashMap<BlockPos, BlockState> expected, OreWrites overlay) {
        var type = StructureWorldAccess.class;
        return (StructureWorldAccess)Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, args);
            var pos = (BlockPos)args[0];
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (args.length == 4 && args[1] instanceof BlockState state) {
                if (overlay == null) expected.put(pos.toImmutable(), state);
                else overlay.setFeature(x, y, z, state, true);
                return true;
            }
            var state = overlay == null ? expected.getOrDefault(pos, host.at(x, y, z)) : overlay.read(x, y, z);
            if (method.getReturnType() == BlockState.class) return state;
            if (args.length == 2 && args[1] instanceof Predicate<?> predicate)
                return ((Predicate<BlockState>)predicate).test(state);
            throw new AssertionError(method);
        });
    }
}
