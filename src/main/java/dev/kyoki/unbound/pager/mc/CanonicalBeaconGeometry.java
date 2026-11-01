package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.BeaconRay;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;

/** One saved-first geometry row at a time; generation stays off the server and native IO threads. */
final class CanonicalBeaconGeometry {
    private CanonicalBeaconGeometry() { }
    record Row(PalettedContainer<BlockState> states, CanonicalBeacon.Lease lease, int bottomY) { }
    static CompletableFuture<Row> row(LogicalChunkGenerator generator, CanonicalIoAccess io, FrameState frame,
            ChunkPos pos, ExactInteger sectionY, CanonicalBeacon.Lease previous, NbtCompound boundary) {
        return io.unbound$beaconBody(frame, pos, sectionY, previous).thenApplyAsync(body -> {
            try {
                var planned = BeaconRay.row(sectionY);
                if (!body.lease().usable(frame, pos)) return new Row(null, body.lease(), planned.bottomY());
                var states = resolve(body.geometry(), boundary, () -> {
                    var rowFrame = new FrameState(frame.origin(), planned.vertical().sector(), planned.vertical().pageOffset());
                    var generated = generator.unpublishedGeometry(rowFrame, pos, HeightLimitView.create(planned.bottomY(), 16));
                    return generated.getSection(0).getBlockStateContainer();
                });
                return new Row(body.lease().usable(frame, pos) ? states : null, body.lease(), planned.bottomY());
            } catch (RuntimeException | Error failure) { body.lease().close(); throw failure; }
        }, Util.getMainWorkerExecutor());
    }
    static PalettedContainer<BlockState> resolve(java.util.Optional<NbtCompound> saved, NbtCompound boundary,
            java.util.function.Supplier<PalettedContainer<BlockState>> generated) {
        if (saved.isPresent()) return decode(saved.orElseThrow().getCompound("block_states"));
        return boundary == null ? generated.get() : decode(boundary);
    }
    private static PalettedContainer<BlockState> decode(NbtCompound blocks) {
        return CanonicalSkyBoundary.BLOCKS.parse(NbtOps.INSTANCE, blocks).result()
                .orElseThrow(() -> new IllegalStateException("Saved beacon section has no valid native palette"));
    }

    /** The only prepared cells are native pyramid cells below the current body, expressed relative to the beacon. */
    static final class Base implements AutoCloseable {
        final FrameState frame;
        final BlockPos beacon;
        final BlockState[] states;
        final List<CanonicalBeacon.Lease> leases;
        Base(FrameState frame, BlockPos beacon, BlockState[] states, List<CanonicalBeacon.Lease> leases) {
            this.frame = frame; this.beacon = beacon.toImmutable(); this.states = states; this.leases = List.copyOf(leases);
        }
        boolean valid(FrameState current, BlockPos pos) {
            if (states == null || !frame.equals(current) || !beacon.equals(pos)) return false;
            for (var lease : leases) if (!lease.usable(current, lease.pos)) return false;
            return true;
        }
        boolean usable() {
            if (states == null) return false;
            for (var lease : leases) if (!lease.usable(frame, lease.pos)) return false;
            return true;
        }
        @Override public void close() { for (var lease : leases) lease.close(); }
    }
    static int index(int dx, int depth, int dz) {
        return depth < 1 || depth > 4 || Math.abs(dx) > depth || Math.abs(dz) > depth ? -1 : dx + 4 + (dz + 4) * 9 + (depth - 1) * 81;
    }
    static CompletableFuture<Base> base(ServerWorld world, LogicalChunkGenerator generator, CanonicalIoAccess io,
            FrameState frame, BlockPos beacon) {
        var rows = new LinkedHashMap<ChunkPos, CompletableFuture<Row>>();
        int bottomY = world.getBottomY();
        var sectionY = LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), beacon.getX() >> 4,
                Math.floorDiv(bottomY - 1, 16), beacon.getZ() >> 4).y();
        for (int depth = 1; depth <= 4; depth++) {
            if (beacon.getY() - depth >= bottomY) continue;
            for (int dx = -depth; dx <= depth; dx++) for (int dz = -depth; dz <= depth; dz++) {
                var pos = new ChunkPos((beacon.getX() + dx) >> 4, (beacon.getZ() + dz) >> 4);
                if (rows.containsKey(pos)) continue;
                NbtCompound boundary = null;
                var loaded = world.getChunkManager().getChunk(pos.x, pos.z);
                if (loaded instanceof Chunk chunk && chunk.getStatus() == ChunkStatus.FULL) {
                    var proof = CanonicalSkyBoundary.attached(chunk);
                    if (proof != null && proof.matchesWindow(frame, pos, chunk.getBottomSectionCoord(), chunk.getTopSectionCoord())) boundary = proof.lowerBlocks();
                }
                // A matching cached boundary is used only after IO proves there is no authoritative BODY to override it.
                rows.put(pos, row(generator, io, frame, pos, sectionY, null, boundary));
            }
        }
        return CompletableFuture.allOf(rows.values().toArray(CompletableFuture[]::new)).thenApply(unused -> {
            var states = new BlockState[4 * 81]; var leases = new ArrayList<CanonicalBeacon.Lease>();
            boolean known = true;
            for (var future : rows.values()) {
                var row = future.join(); leases.add(row.lease()); known &= row.states() != null;
            }
            if (!known) return new Base(frame, beacon, null, leases);
            for (int depth = 1; depth <= 4; depth++) {
                int y = beacon.getY() - depth; if (y >= bottomY) continue;
                for (int dx = -depth; dx <= depth; dx++) for (int dz = -depth; dz <= depth; dz++) {
                    int x = beacon.getX() + dx, z = beacon.getZ() + dz;
                    var row = rows.get(new ChunkPos(x >> 4, z >> 4)).join();
                    states[index(dx, depth, dz)] = row.states().get(x & 15, y & 15, z & 15);
                }
            }
            return new Base(frame, beacon, states, leases);
        }).whenComplete((base, failure) -> {
            if (failure != null) for (var future : rows.values()) future.thenAccept(row -> row.lease().close());
        });
    }
}
