package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.FrameConstants;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BeehiveBlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.TestableWorld;
import net.minecraft.world.gen.treedecorator.BeehiveTreeDecorator;
import net.minecraft.world.gen.treedecorator.TreeDecorator;
import org.junit.jupiter.api.Test;

/** Execute the actual native decorator, including its placed nest and resident-bee block-entity data. */
class GenerationDecoratorRandomTest {
    @Test void nativeBeeNestShuffleUsesTheCapturedGenerationRandomAndRetainsCompleteStateAcrossFrames() {
        var sampling = new WorldgenSampling(0xbee_123L);
        var frame = WorldgenSampling.tileFrame(BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var first = sampling.logical.context(frame);
        var second = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ONE));
        var a = decorate(first, 0, 0, 0);
        // Native candidate construction yields three possible nest positions. Its first bounded draw must
        // shuffle those candidates; unseeded Collections.shuffle instead makes the first draw bee-count(2).
        assertEquals(3, a.bounds().get(0), "native decorator ignored the captured RNG when shuffling three nest candidates");
        var b = decorate(second, -FrameConstants.SECTOR_BLOCKS, -FrameConstants.Y_SECTOR_BLOCKS, FrameConstants.SECTOR_BLOCKS);
        assertEquals(a, b, "actual nest position, facing, resident bees and RNG continuation must survive frame translation");
        assertEquals(1, a.blocks().size());
        assertTrue(a.blocks().values().iterator().next().isOf(Blocks.BEE_NEST));
        assertEquals(1, a.entities().size());
        int bees = a.entities().values().iterator().next().getList("Bees", NbtElement.COMPOUND_TYPE).size();
        assertTrue(bees == 2 || bees == 3, "fixture must execute native resident-bee creation");
    }

    @Test void ordinaryNativeDecoratorKeepsItsOriginalRandomConsumption() {
        new WorldgenSampling(0xbee_123L); // bootstrap real block/block-entity registries
        assertNull(GenerationContext.current());
        var snapshot = decorate(null, 0, 0, 0);
        assertEquals(2, snapshot.bounds().get(0), "ordinary vanilla must retain its original global shuffle and bee-count draw");
    }

    private record Snapshot(Map<BlockPos, BlockState> blocks, Map<BlockPos, NbtCompound> entities, List<Integer> bounds, long nextRandom) { }

    private static Snapshot decorate(GenerationContext context, int dx, int dy, int dz) {
        Map<BlockPos, BlockState> input = new HashMap<>(), writes = new HashMap<>();
        Map<BlockPos, BeehiveBlockEntity> entities = new HashMap<>();
        Set<BlockPos> logs = context == null ? new java.util.HashSet<>() : context.call(GenerationPositionOrder::positions);
        for (int y = 64; y <= 68; y++) {
            var pos = new BlockPos(4 + dx, y + dy, 12 + dz);
            logs.add(pos); input.put(pos, Blocks.OAK_LOG.getDefaultState());
        }
        var leaf = new BlockPos(4 + dx, 69 + dy, 12 + dz);
        input.put(leaf, Blocks.OAK_LEAVES.getDefaultState());
        List<Integer> bounds = new ArrayList<>();
        Random delegate = Random.create(0x571a_beeL);
        Random random = (Random) Proxy.newProxyInstance(Random.class.getClassLoader(), new Class<?>[]{Random.class}, (proxy, method, args) -> {
            if (method.getName().equals("nextInt") && args != null && args.length == 1) bounds.add((Integer) args[0]);
            return method.invoke(delegate, args);
        });
        TestableWorld world = (TestableWorld) Proxy.newProxyInstance(TestableWorld.class.getClassLoader(), new Class<?>[]{TestableWorld.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "testBlockState" -> {
                        @SuppressWarnings("unchecked") Predicate<BlockState> predicate = (Predicate<BlockState>) args[1];
                        yield predicate.test(input.getOrDefault((BlockPos) args[0], Blocks.AIR.getDefaultState()));
                    }
                    case "getBlockEntity" -> java.util.Optional.ofNullable(entities.get((BlockPos) args[0]));
                    default -> throw new UnsupportedOperationException("Unexpected native decorator operation: " + method);
                });
        Runnable generate = () -> new BeehiveTreeDecorator(1).generate(new TreeDecorator.Generator(world, (pos, state) -> {
            var immutable = pos.toImmutable(); writes.put(immutable, state); input.put(immutable, state);
            assertTrue(state.isOf(Blocks.BEE_NEST)); entities.put(immutable, new BeehiveBlockEntity(immutable, state));
        }, random, logs, Set.of(leaf), Set.of()));
        if (context == null) generate.run(); else context.run(generate);
        Map<BlockPos, BlockState> normalizedBlocks = new HashMap<>();
        writes.forEach((pos, state) -> normalizedBlocks.put(pos.add(-dx, -dy, -dz), state));
        Map<BlockPos, NbtCompound> normalizedEntities = new HashMap<>();
        entities.forEach((pos, entity) -> {
            var nbt = entity.createNbtWithIdentifyingData();
            nbt.putInt("x", pos.getX() - dx); nbt.putInt("y", pos.getY() - dy); nbt.putInt("z", pos.getZ() - dz);
            normalizedEntities.put(pos.add(-dx, -dy, -dz), nbt);
        });
        return new Snapshot(Map.copyOf(normalizedBlocks), Map.copyOf(normalizedEntities), List.copyOf(bounds), random.nextLong());
    }
}
