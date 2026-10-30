package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.FrameConstants;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.gen.feature.TreeFeature;
import net.minecraft.world.gen.treedecorator.TreeDecorator;
import net.minecraft.util.math.random.Random;
import org.junit.jupiter.api.Test;

/** Native leaf propagation beside an older tree must retain every distance value after a frame translation. */
class GenerationTreeOrderTest {
    @Test void nativeLeafDistancePropagationIsIdenticalAcrossTranslatedHashLayouts() throws Exception {
        var sampling = new WorldgenSampling(0x1ea7L);
        var frame = WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO);
        var a = sampling.logical.context(frame);
        var b = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        var first = propagate(a, 0);
        var second = propagate(b, -FrameConstants.SECTOR_BLOCKS);
        List<String> different = new ArrayList<>();
        first.forEach((pos, state) -> {
            if (state != second.get(pos)) different.add(pos + ": " + state + " vs " + second.get(pos));
        });
        assertTrue(different.isEmpty(), "native TreeFeature changed " + different.size() + " actual leaf states; sample="
                + different.stream().limit(8).toList());
    }

    @Test void orderedBucketsKeepHashMembershipIteratorRemovalAndIndependentClones() {
        var context = context();
        HashSet<BlockPos> positions = context.call(GenerationPositionOrder::positions);
        var a = new BlockPos(1, 65, 9); var b = new BlockPos(1, 64, 2); var c = new BlockPos(-1, 66, 4);
        assertTrue(positions.add(a)); assertTrue(positions.add(b)); assertTrue(positions.add(c)); assertFalse(positions.add(a));
        assertEquals(List.of(c, b, a), new ArrayList<>(positions));
        assertArrayEquals(new BlockPos[]{c, b, a}, positions.toArray(new BlockPos[0]));
        assertEquals(List.of(c, b, a), positions.stream().toList());
        var iterator = positions.iterator(); assertEquals(c, iterator.next()); iterator.remove();
        assertFalse(positions.contains(c)); assertEquals(2, positions.size());
        assertThrows(IllegalStateException.class, iterator::remove);
        @SuppressWarnings("unchecked") HashSet<BlockPos> copy = (HashSet<BlockPos>) positions.clone();
        positions.remove(a); assertTrue(copy.contains(a));
        assertTrue(copy.removeIf(pos -> pos.getY() == 64)); assertFalse(copy.contains(b));
        positions.clear(); assertTrue(positions.isEmpty()); assertEquals(0, positions.toArray().length);
    }

    @Test void actualDecoratorCollectionCopiesRetainTranslationInvariantEqualHeightOrder() {
        var context = context();
        HashSet<BlockPos> a = context.call(GenerationPositionOrder::positions), b = context.call(GenerationPositionOrder::positions);
        List<BlockPos> points = List.of(new BlockPos(3, 66, 7), new BlockPos(-2, 65, 5), new BlockPos(1, 65, -8), new BlockPos(5, 65, 2));
        points.forEach(a::add);
        int dx = FrameConstants.SECTOR_BLOCKS, dy = FrameConstants.Y_SECTOR_BLOCKS;
        for (int i = points.size() - 1; i >= 0; i--) b.add(points.get(i).add(dx, -dy, -dx));
        var first = new TreeDecorator.Generator(null, (pos, state) -> { }, Random.create(1), a, a, a);
        var second = new TreeDecorator.Generator(null, (pos, state) -> { }, Random.create(1), b, b, b);
        var actual = second.getLogPositions().stream().map(pos -> pos.add(-dx, dy, dx)).toList();
        assertEquals(first.getLogPositions(), actual);
        assertEquals(first.getLeavesPositions(), second.getLeavesPositions().stream().map(pos -> pos.add(-dx, dy, dx)).toList());
        assertEquals(first.getRootPositions(), second.getRootPositions().stream().map(pos -> pos.add(-dx, dy, dx)).toList());
    }

    @Test void ordinaryVanillaStillReceivesTheNativeHashSetType() {
        assertNull(GenerationContext.current());
        assertEquals(HashSet.class, GenerationPositionOrder.positions().getClass());
    }

    private static GenerationContext context() {
        var sampling = new WorldgenSampling(0x1ea7L);
        return sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
    }

    private static Map<BlockPos, BlockState> propagate(GenerationContext context, int shift) throws Exception {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        // Existing leaves carry their distance from an older trunk immediately outside the owner box.
        // A newly placed canopy overwrites a circle with distance7, exactly as a foliage placer does.
        for (int x = 0; x <= 10; x++) for (int y = 64; y <= 68; y++) for (int z = 0; z <= 10; z++) {
            int distance = Math.min(7, Math.abs(x + 1) + Math.abs(y - 66) + Math.abs(z));
            if ((x - 7) * (x - 7) + (z - 6) * (z - 6) <= 16) distance = 7;
            blocks.put(new BlockPos(x + shift, y, z - shift), Blocks.OAK_LEAVES.getDefaultState().with(Properties.DISTANCE_1_7, distance));
        }
        Set<BlockPos> trunks = new HashSet<>();
        for (int y = 64; y <= 67; y++) {
            BlockPos log = new BlockPos(7 + shift, y, 6 - shift);
            trunks.add(log); blocks.put(log, Blocks.OAK_LOG.getDefaultState());
        }
        WorldAccess world = (WorldAccess) Proxy.newProxyInstance(WorldAccess.class.getClassLoader(), new Class<?>[]{WorldAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> blocks.getOrDefault((BlockPos) args[0], Blocks.AIR.getDefaultState());
                    case "setBlockState" -> { blocks.put(((BlockPos) args[0]).toImmutable(), (BlockState) args[1]); yield true; }
                    default -> throw new UnsupportedOperationException("Unexpected native leaf operation: " + method);
                });
        Method update = TreeFeature.class.getDeclaredMethod("placeLogsAndLeaves", WorldAccess.class, BlockBox.class, Set.class, Set.class, Set.class);
        update.setAccessible(true);
        context.run(() -> {
            try { update.invoke(null, world, new BlockBox(shift, 64, -shift, 10 + shift, 68, 10 - shift), trunks, Set.of(), Set.of()); }
            catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
        });
        Map<BlockPos, BlockState> normalized = new HashMap<>();
        blocks.forEach((pos, state) -> normalized.put(pos.add(-shift, 0, shift), state));
        return normalized;
    }
}
