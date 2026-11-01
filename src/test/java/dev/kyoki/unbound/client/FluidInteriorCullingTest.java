package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.fabricmc.fabric.impl.client.rendering.fluid.FluidRenderHandlerRegistryImpl;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.FluidRenderer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FluidInteriorCullingTest {
    private static final BlockPos POS = new BlockPos(-21, -67, 35);

    @BeforeAll static void bootstrap() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
    }

    @Test void enclosedWaterDoesNotRequestColorOrEmitVertices() {
        var water = Blocks.WATER.getDefaultState();
        var colors = new AtomicInteger();
        var vertices = new AtomicInteger();
        var view = view(water, neighbors(water), colors, new ColorQuery());

        assertDoesNotThrow(() -> new FluidRenderer().render(view, POS, noVertices(vertices), water, water.getFluidState()),
                "the actual native renderer has no visible faces and must not fetch an unused biome color");
        assertEquals(0, colors.get());
        assertEquals(0, vertices.get());
    }

    @Test void nativePredicatesHideStillFlowingAndWaterloggedNeighborsWithoutSprites() {
        var still = Blocks.WATER.getDefaultState();
        var flowing = still.with(FluidBlock.LEVEL, 6);
        var waterlogged = Blocks.OAK_SLAB.getDefaultState().with(SlabBlock.WATERLOGGED, true);
        for (var center : new BlockState[]{still, flowing}) {
            var adjacent = neighbors(still);
            adjacent.put(Direction.UP, flowing);
            adjacent.put(Direction.NORTH, waterlogged);
            adjacent.put(Direction.WEST, flowing);
            var vertices = new AtomicInteger();
            var view = view(center, adjacent, new AtomicInteger(), null);
            for (var direction : Direction.values()) {
                assertFalse(FluidRenderer.shouldRenderSide(view, POS, center.getFluidState(), center, direction,
                        adjacent.get(direction).getFluidState()), direction.toString());
            }
            assertDoesNotThrow(() -> new FluidRenderer().render(view, POS, noVertices(vertices), center, center.getFluidState()),
                    "enclosed native rendering exits before dereferencing any unloaded sprites");
            assertEquals(0, vertices.get());
        }
    }

    @Test void oneMissingOrDifferentFluidFaceKeepsTheNativeColorPath() {
        var still = Blocks.WATER.getDefaultState();
        for (var center : new BlockState[]{still, still.with(FluidBlock.LEVEL, 6)}) {
            for (var direction : Direction.values()) {
                for (var different : new BlockState[]{Blocks.AIR.getDefaultState(), Blocks.LAVA.getDefaultState()}) {
                    var adjacent = neighbors(still);
                    adjacent.put(direction, different);
                    var colors = new AtomicInteger();
                    var vertices = new AtomicInteger();
                    var expected = new ColorQuery();
                    var view = view(center, adjacent, colors, expected);
                    assertTrue(FluidRenderer.shouldRenderSide(view, POS, center.getFluidState(), center, direction,
                            different.getFluidState()), direction + " " + different);
                    assertSame(expected, assertThrows(ColorQuery.class,
                            () -> new FluidRenderer().render(view, POS, noVertices(vertices), center, center.getFluidState())),
                            "a potentially visible face must keep the actual native color/render path");
                    assertEquals(1, colors.get());
                    assertEquals(0, vertices.get());
                }
            }
        }
    }

    @Test void nativeMatchingLavaFacesAlsoProduceNoGeometry() {
        var lava = Blocks.LAVA.getDefaultState();
        var adjacent = neighbors(lava);
        adjacent.put(Direction.EAST, lava.with(FluidBlock.LEVEL, 4));
        var vertices = new AtomicInteger();
        var view = view(lava, adjacent, new AtomicInteger(), null);
        for (var direction : Direction.values()) {
            assertFalse(FluidRenderer.shouldRenderSide(view, POS, lava.getFluidState(), lava, direction,
                    adjacent.get(direction).getFluidState()));
        }
        assertDoesNotThrow(() -> new FluidRenderer().render(view, POS, noVertices(vertices), lava, lava.getFluidState()));
        assertEquals(0, vertices.get());
    }

    @Test void renderedFluidArgumentControlsCullingEvenWhenTheViewCenterDiffers() {
        var water = Blocks.WATER.getDefaultState();
        var lava = Blocks.LAVA.getDefaultState();
        var expected = new ColorQuery();
        var colors = new AtomicInteger();
        var view = view(lava, neighbors(lava), colors, expected);
        assertSame(expected, assertThrows(ColorQuery.class,
                () -> new FluidRenderer().render(view, POS, noVertices(new AtomicInteger()), water, water.getFluidState())),
                "native visibility compares neighbors with its supplied FluidState, not a new center-world lookup");
        assertEquals(1, colors.get());
    }

    @Test void initializedFabricDefaultHandlerAlsoSkipsItsUnusedInteriorColor() throws ReflectiveOperationException {
        var water = Blocks.WATER.getDefaultState();
        var colors = new AtomicInteger();
        var vertices = new AtomicInteger();
        var view = view(water, neighbors(water), colors, null);
        withWaterHandler(nativeWaterHandler(), renderer ->
                renderer.render(view, POS, noVertices(vertices), water, water.getFluidState()));
        assertEquals(0, colors.get(), "Fabric's actual resource-loaded default handler must also avoid the unused lookup");
        assertEquals(0, vertices.get());
    }

    @Test void customFabricCallbacksStillExecuteForEnclosedNativeRendering() throws ReflectiveOperationException {
        var water = Blocks.WATER.getDefaultState();
        var renders = new AtomicInteger();
        var tints = new AtomicInteger();
        var colors = new AtomicInteger();
        var vertices = new AtomicInteger();
        var view = view(water, neighbors(water), colors, new ColorQuery());
        var custom = new FluidRenderHandler() {
            @Override public Sprite[] getFluidSprites(BlockRenderView world, BlockPos pos, FluidState state) {
                return new Sprite[3];
            }
            @Override public int getFluidColor(BlockRenderView world, BlockPos pos, FluidState state) {
                tints.incrementAndGet();
                return 0x00ff00;
            }
            @Override public void renderFluid(BlockPos pos, BlockRenderView world, VertexConsumer consumer,
                    BlockState block, FluidState fluid) {
                renders.incrementAndGet();
                FluidRenderHandler.super.renderFluid(pos, world, consumer, block, fluid);
            }
        };
        withWaterHandler(custom, renderer ->
                renderer.render(view, POS, noVertices(vertices), water, water.getFluidState()));
        assertEquals(1, renders.get(), "the Fabric dispatcher must still invoke a custom renderer");
        assertEquals(1, tints.get(), "custom callbacks retain their native invocation even when their result is unused");
        assertEquals(0, colors.get());
        assertEquals(0, vertices.get());
    }

    @Test void defaultHandlerColorApiOutsideRenderingKeepsItsNativeColor() throws ReflectiveOperationException {
        var water = Blocks.WATER.getDefaultState();
        var colors = new AtomicInteger();
        var expected = new ColorQuery();
        var view = view(water, neighbors(water), colors, expected);
        var handler = nativeWaterHandler();
        assertSame(expected, assertThrows(ColorQuery.class,
                () -> handler.getFluidColor(view, POS, water.getFluidState())),
                "an unrelated API color caller must never receive the renderer's unused zero tint");
        assertEquals(1, colors.get());
    }

    private static FluidRenderHandler nativeWaterHandler() throws ReflectiveOperationException {
        // The pinned Fabric default implementation captures the three resource-loaded sprites.
        var type = Class.forName(FluidRenderHandlerRegistryImpl.class.getName() + "$1");
        var constructor = type.getDeclaredConstructor(FluidRenderHandlerRegistryImpl.class, Sprite[].class);
        constructor.setAccessible(true);
        return (FluidRenderHandler) constructor.newInstance(FluidRenderHandlerRegistry.INSTANCE, new Sprite[3]);
    }

    private static void withWaterHandler(FluidRenderHandler handler, Consumer<FluidRenderer> rendering)
            throws ReflectiveOperationException {
        var registry = (FluidRenderHandlerRegistryImpl) FluidRenderHandlerRegistry.INSTANCE;
        var oldHandler = registry.getOverride(Fluids.WATER);
        var field = FluidRenderHandlerRegistryImpl.class.getDeclaredField("fluidRenderer");
        field.setAccessible(true);
        var oldRenderer = field.get(registry);
        var renderer = new FluidRenderer();
        try {
            field.set(registry, renderer);
            registry.register(Fluids.WATER, handler);
            rendering.accept(renderer);
        } finally {
            registry.register(Fluids.WATER, oldHandler);
            field.set(registry, oldRenderer);
        }
    }

    private static EnumMap<Direction, BlockState> neighbors(BlockState state) {
        var result = new EnumMap<Direction, BlockState>(Direction.class);
        for (var direction : Direction.values()) result.put(direction, state);
        return result;
    }

    private static BlockRenderView view(BlockState center, Map<Direction, BlockState> adjacent,
            AtomicInteger colors, ColorQuery rejectedColor) {
        return (BlockRenderView) Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(),
                new Class<?>[]{BlockRenderView.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> {
                        var pos = (BlockPos) args[0];
                        if (POS.equals(pos)) yield center;
                        BlockState state = null;
                        for (var direction : Direction.values()) {
                            if (POS.offset(direction).equals(pos)) state = adjacent.get(direction);
                        }
                        if (state == null) throw new AssertionError("Unexpected native fluid block query " + pos);
                        yield state;
                    }
                    case "getColor" -> {
                        colors.incrementAndGet();
                        if (rejectedColor != null) throw rejectedColor;
                        yield 0x3f76e4;
                    }
                    default -> throw new AssertionError("Unexpected native fluid world query " + method.getName());
                });
    }

    private static VertexConsumer noVertices(AtomicInteger calls) {
        return (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    calls.incrementAndGet();
                    throw new AssertionError("Enclosed fluid emitted vertex data through " + method.getName());
                });
    }

    private static final class ColorQuery extends RuntimeException { }
}
