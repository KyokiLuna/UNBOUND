package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WorldSeaLevelTest {
    @BeforeAll static void bootstrap() { net.minecraft.SharedConstants.createGameVersion(); net.minecraft.Bootstrap.initialize(); }

    @Test void seaAboveLegacyWindowUsesAuthoritativePackedSafeSkyBoundaryAndNativeOpacityRules() {
        var belowSea = new VerticalOrigin(ExactInteger.pow2(ExactInteger.TEN.pow(100)).negate());
        for (int[] window : new int[][]{{-768, 768}, {-2032, 2032}}) {
            var queried = new ArrayList<BlockPos>();
            var pos = new BlockPos(3, window[0] + 10, 7);
            for (boolean visible : new boolean[]{false, true}) for (boolean stone : new boolean[]{false, true}) {
                queried.clear();
                var view = view(window[0], window[1], 63, visible, stone, queried, true);
                assertEquals(visible && !stone, WorldSeaLevel.skyAboveWindow(view, pos, belowSea));
                assertEquals(List.of(new BlockPos(3, window[1], 7)), queried,
                        "far sea must never enter a packed native BlockPos");
            }
        }
        // Independently invoke the real native default method with a finite, packed-safe sea above
        // a shorter view. The guard preserves its water/opacity decision without scanning absent rows.
        for (boolean visible : new boolean[]{false, true}) for (boolean stone : new boolean[]{false, true}) {
            var nativeView = view(-128, 256, 319, visible, stone, new ArrayList<>(), false);
            var pos = new BlockPos(3, 32, 7);
            boolean expected = nativeView.isSkyVisibleAllowingSea(pos);
            var boundedView = view(-128, 256, 319, visible, stone, new ArrayList<>(), true);
            assertEquals(expected, WorldSeaLevel.skyAboveWindow(boundedView, pos, VerticalOrigin.zero().shiftedPages(-1)));
        }
    }

    @Test void inWindowBelowWindowAndUnownedViewsRetainTheNativeDefaultPath() {
        var view = view(-2032, 2032, 63, true, false, new ArrayList<>(), true);
        assertNull(WorldSeaLevel.skyAboveWindow(view, new BlockPos(0, 0, 0), VerticalOrigin.zero()));
        assertNull(WorldSeaLevel.skyAboveWindow(view, new BlockPos(0, 0, 0), new VerticalOrigin(ExactInteger.pow2(ExactInteger.TEN.pow(100)))));
        assertNull(WorldSeaLevel.skyVisibleAllowingSea(view, new BlockPos(0, 0, 0)), "foreign view is not claimed by a logical server");
        assertEquals(63, WorldSeaLevel.view(null, 63), "worldless/native fallback keeps the original getter value");
        assertTrue(view.isSkyVisibleAllowingSea(new BlockPos(0, 80, 0)), "native above-sea default still executes");
    }

    @Test void exactTopPlaneKeepsNativeTopRowOpacityAndBelowBottomQueriesStayBounded() {
        // Logical63 is physical319 after a -256 page shift: equality with the view top is
        // deliberately covered independently of the symbolic out-of-window case.
        var frame = VerticalOrigin.zero().shiftedPages(-1);
        for (boolean sky : new boolean[]{false, true}) for (boolean stone : new boolean[]{false, true}) {
            var queried = new ArrayList<BlockPos>();
            var bounded = view(-128, 319, 319, sky, stone, queried, true);
            var nativeView = view(-128, 319, 319, sky, stone, new ArrayList<>(), false);
            var pos = new BlockPos(3, 32, 7);
            assertEquals(nativeView.isSkyVisibleAllowingSea(pos), WorldSeaLevel.skyAboveWindow(bounded, pos, frame));
            assertEquals(List.of(new BlockPos(3, 319, 7)), queried);

            queried.clear();
            assertEquals(sky && !stone, WorldSeaLevel.skyAboveWindow(bounded, new BlockPos(3, Integer.MIN_VALUE, 7), frame),
                    "below-body VOID_AIR needs no unbounded scan");
            assertEquals(List.of(new BlockPos(3, 319, 7)), queried);
        }
    }

    private static WorldView view(int bottom, int top, int sea, boolean sky, boolean stone, List<BlockPos> queried, boolean bodyOnly) {
        return (WorldView)Proxy.newProxyInstance(WorldView.class.getClassLoader(), new Class<?>[]{WorldView.class}, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "getBottomY" -> bottom;
                case "getTopY" -> top;
                case "getHeight" -> top - bottom;
                case "getSeaLevel" -> sea;
                case "isSkyVisible" -> {
                    var pos = ((BlockPos)args[0]).toImmutable(); queried.add(pos);
                    assertEquals(pos, BlockPos.fromLong(pos.asLong()), "native SKY query must retain packed-Y identity");
                    yield sky;
                }
                case "getBlockState" -> {
                    var pos = (BlockPos)args[0];
                    if (bodyOnly) assertTrue(pos.getY() >= bottom && pos.getY() < top, "guard scans only the loaded body");
                    yield (pos.getY() == 64 || pos.getY() == top - 1) && stone ? Blocks.STONE.getDefaultState()
                            : pos.getY() >= top ? Blocks.AIR.getDefaultState() : Blocks.WATER.getDefaultState();
                }
                default -> {
                    if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
                    throw new AssertionError("Unexpected sea-view world work: " + method.getName());
                }
            };
        });
    }
}
