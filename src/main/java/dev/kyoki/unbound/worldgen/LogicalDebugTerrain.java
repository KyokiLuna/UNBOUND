package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.DebugGalleryAddress;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.DebugChunkGenerator;

/** Restores the real native debug gallery after projection, with a mineable floor and no bedrock. */
public final class LogicalDebugTerrain {
    private LogicalDebugTerrain() { }

    public static void apply(GenerationContext context, Chunk chunk) {
        if (!context.generator().preset().equals("debug_all_block_states")) return;
        var floor = DebugGalleryAddress.row(context.frame().verticalOrigin(), 60, chunk.getBottomY(), chunk.getTopY());
        var gallery = DebugGalleryAddress.row(context.frame().verticalOrigin(), 70, chunk.getBottomY(), chunk.getTopY());
        if (floor.isEmpty() && gallery.isEmpty()) return;
        int startX = chunk.getPos().getStartX(), startZ = chunk.getPos().getStartZ();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int px = startX + x, pz = startZ + z;
            if (floor.isPresent()) set(chunk, new BlockPos(px, floor.getAsInt(), pz), Blocks.GLASS.getDefaultState());
            if (gallery.isPresent()) set(chunk, new BlockPos(px, gallery.getAsInt(), pz), galleryState(context.frame().origin(), px, pz));
        }
        chunk.setNeedsSaving(true);
    }

    public static BlockState galleryState(SimulationOrigin origin, int physicalX, int physicalZ) {
        var column = DebugGalleryAddress.column(origin, physicalX, physicalZ, Bounds.MAXIMUM);
        if (column.isEmpty()) return Blocks.AIR.getDefaultState();
        var state = DebugChunkGenerator.getBlockState(column.get().x(), column.get().z());
        return state.isOf(Blocks.BEDROCK) ? Blocks.DEEPSLATE.getDefaultState() : state;
    }

    private static final class Bounds {
        private static final int MAXIMUM = maximum();
        private static int maximum() {
            int count = Registries.BLOCK.stream().mapToInt(block -> block.getStateManager().getStates().size()).sum();
            int x = (int) Math.ceil(Math.sqrt(count)), z = (int) Math.ceil(count / (double) x);
            return Math.addExact(Math.multiplyExact(Math.max(x, z), 2), 1);
        }
    }

    private static void set(Chunk chunk, BlockPos pos, BlockState state) {
        var previous = chunk.setBlockState(pos, state, false);
        if (previous != null && previous.hasBlockEntity()) chunk.removeBlockEntity(pos);
        if (!state.hasBlockEntity()) return;
        // ChunkRegion.setBlockState:270-296 stores default block entities as DUMMY during proto generation.
        if (chunk.getStatus().getChunkType() == ChunkStatus.ChunkType.LEVELCHUNK) {
            var entity = ((BlockEntityProvider)state.getBlock()).createBlockEntity(pos, state);
            if (entity != null) chunk.setBlockEntity(entity);
        } else {
            var nbt = new NbtCompound();
            nbt.putInt("x", pos.getX()); nbt.putInt("y", pos.getY()); nbt.putInt("z", pos.getZ()); nbt.putString("id", "DUMMY");
            chunk.addPendingBlockEntityNbt(nbt);
        }
    }
}
