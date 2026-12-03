package dev.kyoki.unbound.gameplay;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

/** A dry supported landing and a usable apron on at least one side of a Nether portal. */
final class NetherArrivalSafety {
    // A full Nether lava stream drops one level per horizontal step, not the four-block pathfinding depth.
    static final int SPILL_REACH = 7;
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    private NetherArrivalSafety() { }

    static boolean usable(ServerWorld world, Entity entity, Vec3d landing, Direction.Axis axis, boolean prospective) {
        var feet = BlockPos.ofFloored(landing);
        if (!standingSpace(world, entity, landing, prospective) || exposed(world, entity, landing)) return false;
        // Test the actual normal-side movement, not a landing embedded in the frame or above a drop.
        Direction normal = Direction.from(axis, Direction.AxisDirection.POSITIVE).rotateYClockwise();
        for (int side = 1; side >= -1; side -= 2) {
            var apron = feet.offset(normal, side);
            var step = new Vec3d(axis == Direction.Axis.X ? landing.x : apron.getX() + 0.5,
                    feet.getY(), axis == Direction.Axis.Z ? landing.z : apron.getZ() + 0.5);
            if (standingSpace(world, entity, step, prospective) && !exposed(world, entity, step)) return true;
        }
        return false;
    }

    private static boolean standingSpace(ServerWorld world, Entity entity, Vec3d position, boolean prospective) {
        var box = entity.getDimensions(entity.getPose()).getBoxAt(position);
        var pos = BlockPos.ofFloored(position);
        if (pos.getY() <= world.getBottomY() || box.maxY >= world.getTopY()) return false;
        if (!prospective && !world.isSpaceEmpty(entity, box)) return false;
        // The prospective site has already passed exact footprint clearance and gets an obsidian floor.
        return prospective || stable(world, pos.down(), world.getBlockState(pos.down()), Direction.UP);
    }

    private static boolean exposed(ServerWorld world, Entity entity, Vec3d position) {
        Box body = entity.getDimensions(entity.getPose()).getBoxAt(position);
        var min = BlockPos.ofFloored(body.minX, body.minY, body.minZ);
        var max = BlockPos.ofFloored(Math.nextDown(body.maxX), Math.nextDown(body.maxY), Math.nextDown(body.maxZ));
        var column = new Box(body.minX, body.minY, body.minZ, body.maxX, world.getTopY(), body.maxZ);
        if (!world.getEntitiesByClass(FallingBlockEntity.class, column, falling -> true).isEmpty()) return true;
        var reached = new LongOpenHashSet();
        var pending = new LongArrayFIFOQueue();
        for (var block : BlockPos.iterate(min, max)) {
            long packed = block.asLong();
            if (reached.add(packed)) pending.enqueue(packed);
        }
        var cursor = new BlockPos.Mutable();
        while (!pending.isEmpty()) {
            long packed = pending.dequeueLong();
            cursor.set(packed);
            BlockState state = world.getBlockState(cursor);
            if (state.getFluidState().isIn(FluidTags.LAVA) || state.isIn(BlockTags.FIRE) || state.isOf(Blocks.MAGMA_BLOCK))
                return true;
            if (state.getBlock() instanceof FallingBlock && FallingBlock.canFallThrough(world.getBlockState(cursor.down())))
                return true;
            // Ordinary full solids seal the route. Non-full collision is conservatively treated as permeable.
            if (state.blocksMovement() && state.isFullCube(world, cursor)) continue;
            int x = cursor.getX(), y = cursor.getY(), z = cursor.getZ();
            // Heightmap rules out all source blocks in the empty sky, independent of native window height.
            if (y + 1 < world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z))
                enqueue(reached, pending, BlockPos.offset(packed, Direction.UP));
            for (Direction side : HORIZONTAL) {
                int dx = x + side.getOffsetX(), dz = z + side.getOffsetZ();
                int horizontal = Math.max(0, Math.max(min.getX() - dx, dx - max.getX()))
                        + Math.max(0, Math.max(min.getZ() - dz, dz - max.getZ()));
                if (horizontal <= SPILL_REACH) enqueue(reached, pending, BlockPos.offset(packed, side));
            }
        }
        return false;
    }

    static boolean stable(ServerWorld world, BlockPos pos, BlockState state, Direction side) {
        return state.isSideSolidFullSquare(world, pos, side) && !state.isOf(Blocks.MAGMA_BLOCK)
                && state.getFluidState().isEmpty()
                && (!(state.getBlock() instanceof FallingBlock) || !FallingBlock.canFallThrough(world.getBlockState(pos.down())));
    }

    private static void enqueue(LongOpenHashSet reached, LongArrayFIFOQueue pending, long packed) {
        if (reached.add(packed)) pending.enqueue(packed);
    }
}
