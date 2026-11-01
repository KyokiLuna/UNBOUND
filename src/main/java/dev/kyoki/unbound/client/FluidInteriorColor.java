package dev.kyoki.unbound.client;

import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.impl.client.rendering.fluid.FluidRenderHandlerRegistryImpl;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;

/** Avoids computing a color that the native renderer's six hidden faces cannot use. */
public final class FluidInteriorColor {
    private static final Direction[] NEIGHBORS = Direction.values();
    private static final String DEFAULT_WATER_HANDLER = FluidRenderHandlerRegistryImpl.class.getName() + "$1";

    private FluidInteriorColor() { }

    public static int waterColor(BlockRenderView world, BlockPos pos, FluidState rendered) {
        return enclosed(world, pos, rendered) ? 0 : BiomeColors.getWaterColor(world, pos);
    }

    /** Called only at the renderer's Fabric tint callback; direct API color queries stay native. */
    public static int handlerColor(FluidRenderHandler handler, BlockRenderView world, BlockPos pos, FluidState rendered) {
        var type = handler.getClass();
        if (type.getName().equals(DEFAULT_WATER_HANDLER)
                && type.getClassLoader() == FluidRenderHandlerRegistryImpl.class.getClassLoader()
                && enclosed(world, pos, rendered)) return 0;
        return handler.getFluidColor(world, pos, rendered);
    }

    private static boolean enclosed(BlockRenderView world, BlockPos pos, FluidState rendered) {
        var fluid = rendered.getFluid();
        for (var direction : NEIGHBORS) {
            var neighbor = world.getBlockState(pos.offset(direction)).getFluidState().getFluid();
            // FluidRenderer.isSameFluid compares the neighbor against the rendered fluid.
            if (!neighbor.matchesType(fluid)) return false;
        }
        // Keep native face tests and their original return, including Fabric's return cleanup.
        return true;
    }
}
