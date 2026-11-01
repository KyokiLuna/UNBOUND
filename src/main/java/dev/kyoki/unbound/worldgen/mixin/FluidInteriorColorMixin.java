package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.client.FluidInteriorColor;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.FluidRenderer;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = FluidRenderer.class, priority = 1100)
public abstract class FluidInteriorColorMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/color/world/BiomeColors;getWaterColor(Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/util/math/BlockPos;)I"))
    private int unbound$skipUnusedInteriorColor(BlockRenderView colorWorld, BlockPos colorPos,
            BlockRenderView world, BlockPos pos, VertexConsumer vertices, BlockState blockState, FluidState fluidState) {
        return FluidInteriorColor.waterColor(colorWorld, colorPos, fluidState);
    }

    // Mixin 0.8.5 merges all methods before preparing injections. A single descriptor selector
    // includes Fabric's sole (I)I tint callback; wildcard selectors exclude merged methods.
    // Priority must exceed Fabric's 1000 to inject into its merged callback, without naming it.
    @Dynamic("Fabric's merged default-tint callback")
    @Redirect(method = "(I)I", remap = false, at = @At(value = "INVOKE",
            target = "Lnet/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderHandler;getFluidColor", remap = false),
            require = 1, expect = 1)
    private int unbound$skipUnusedDefaultHandlerColor(FluidRenderHandler handler, BlockRenderView world,
            BlockPos pos, FluidState fluidState) {
        return FluidInteriorColor.handlerColor(handler, world, pos, fluidState);
    }
}
