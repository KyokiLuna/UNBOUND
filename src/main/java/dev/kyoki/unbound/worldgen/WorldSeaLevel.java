package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.SeaLevelProjection;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;

/** Native World has a fixed logical sea plane (63), independently of generator fluid levels. */
public final class WorldSeaLevel {
    private static final int NATIVE_SEA_LEVEL = 63;
    private WorldSeaLevel() { }

    public static int view(World world, int nativeSeaLevel) {
        var context = context(world);
        return context == null ? nativeSeaLevel : SeaLevelProjection.project(context.frame().verticalOrigin(),
                nativeSeaLevel, world.getBottomY(), world.getTopY());
    }

    /** Null keeps the unmodified native default method, including every client/foreign view. */
    public static Boolean skyVisibleAllowingSea(WorldView view, BlockPos pos) {
        World world = view instanceof World candidate ? candidate : view instanceof ChunkRegion region ? region.toServerWorld() : null;
        var context = context(world);
        return context == null ? null : skyAboveWindow(view, pos, context.frame().verticalOrigin());
    }

    static Boolean skyAboveWindow(WorldView view, BlockPos pos, VerticalOrigin origin) {
        if (!SeaLevelProjection.atOrAbove(origin, NATIVE_SEA_LEVEL, view.getTopY())) return null;
        // The sea plane is above this view. Its authoritative SKY boundary is the first row above
        // the body, not a BlockPos made from a saturated sea value (which can wrap packed Y in
        // legacy 4064-height worlds). Native dimension bounds keep this boundary packed-safe.
        int top = view.getTopY();
        var cursor = new BlockPos.Mutable(pos.getX(), top, pos.getZ());
        if (!view.isSkyVisible(cursor)) return false;
        cursor.move(net.minecraft.util.math.Direction.DOWN);
        // Actual World returns VOID_AIR below its physical body. Do not walk an arbitrary
        // out-of-height integer distance through those known empty positions.
        int stop = Math.max(pos.getY(), Math.subtractExact(view.getBottomY(), 1));
        while (cursor.getY() > stop) {
            var state = view.getBlockState(cursor);
            if (state.getOpacity(view, cursor) > 0 && !state.isLiquid()) return false;
            cursor.move(net.minecraft.util.math.Direction.DOWN);
        }
        return true;
    }

    private static GenerationContext context(World world) {
        if (!(world instanceof ServerWorld server) || server.getChunkManager() == null
                || !(server.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)
                || !generator.owns(world)) return null;
        return generator.capture();
    }
}
