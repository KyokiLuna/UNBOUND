package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.map.MapState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FilledMapItem.class)
public abstract class MapGameplayMixin {
    @Inject(method = "getMapState(Ljava/lang/Integer;Lnet/minecraft/world/World;)Lnet/minecraft/item/map/MapState;", at = @At("RETURN"))
    private static void unbound$projectMap(Integer id, World world, CallbackInfoReturnable<MapState> ci) {
        if (world instanceof ServerWorld server) LogicalMaps.project(server, ci.getReturnValue());
    }
    @Inject(method = "updateColors", at = @At("HEAD"), cancellable = true)
    private void unbound$localColors(World world, Entity entity, MapState state, CallbackInfo ci) {
        if (!LogicalMaps.canSample(world, entity, state)) ci.cancel();
    }

    @Redirect(method = "updateColors", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/WorldChunk;sampleHeightmap(Lnet/minecraft/world/Heightmap$Type;II)I"))
    private int unbound$clipSurface(WorldChunk chunk, Heightmap.Type type, int x, int z, World world, Entity entity, MapState state) {
        int top = chunk.sampleHeightmap(type, x, z);
        LogicalMap chart = (LogicalMap)state;
        return chart.unbound$center() == null ? top : chart.unbound$altitude().limit(top);
    }

    // Vanilla scans down through clear blocks. Stop on a clear sentinel just below the first eligible row.
    @Redirect(method = "updateColors", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getBottomY()I"))
    private int unbound$scanBottom(World owner, World world, Entity entity, MapState state) {
        LogicalMap chart = (LogicalMap)state;
        return chart.unbound$center() == null ? owner.getBottomY() : chart.unbound$altitude().floor() - 1;
    }

    @Redirect(method = "updateColors", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/WorldChunk;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;"))
    private BlockState unbound$sampleInBand(WorldChunk chunk, BlockPos at, World world, Entity entity, MapState state) {
        LogicalMap chart = (LogicalMap)state;
        if (chart.unbound$center() != null && at.getY() < chart.unbound$altitude().floor()) return Blocks.AIR.getDefaultState();
        return chunk.getBlockState(at);
    }

    // Keep the native update radius, but draw actual terrain instead of the Nether's noise pattern.
    @Redirect(method = "updateColors", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/dimension/DimensionType;hasCeiling()Z"))
    private boolean unbound$sampleCeiling(DimensionType type, World world, Entity entity, MapState state) {
        return ((LogicalMap)state).unbound$center() == null && type.hasCeiling();
    }
}
