package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.Stainable;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.storage.VersionedChunkStorage;

/** Saved exterior beacon geometry. Unknown procedural rays are never certified as empty. */
public final class CanonicalBeacon {
    public static final String TAG = "unbound_beacon_open";
    private CanonicalBeacon() { }
    public enum Result { OPEN, BLOCKED, PENDING, UNKNOWN }
    public record Page(Result result, ExactInteger next) { }
    public record Read(Page page, Lease lease) { }
    public interface Tracked { State unbound$beacon(); }

    /** Membership belongs to the native IO owner; callers observe only an immutable key and volatile validity. */
    public static final class Lease implements AutoCloseable {
        final FrameState frame;
        final ChunkPos pos;
        final LogicalChunkKey owner;
        private final Consumer<Lease> release;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile boolean valid = true;
        Lease(FrameState frame, ChunkPos pos, LogicalChunkKey owner, Consumer<Lease> release) {
            this.frame = frame; this.pos = pos; this.owner = owner; this.release = release;
        }
        public boolean usable(FrameState current, ChunkPos position) {
            return valid && !closed.get() && frame.equals(current) && pos.equals(position);
        }
        void invalidate() { valid = false; }
        @Override public void close() { if (closed.compareAndSet(false, true)) release.accept(this); }
    }

    public static boolean voidAbove(VerticalTerrain.Profile profile, int sourceTop, FrameState frame, int physicalTop) {
        return (profile == VerticalTerrain.Profile.OVERWORLD || profile == VerticalTerrain.Profile.END)
                && frame.originYBlocks().add(ExactInteger.of(physicalTop)).compareTo(ExactInteger.of(sourceTop)) >= 0;
    }

    /** One independently decoded saved palette, using precisely native beacon's pass/block rule. */
    static Result testPage(PalettedContainer<BlockState> blocks, int x, int z) {
        BlockView view = new BlockView() {
            @Override public BlockEntity getBlockEntity(BlockPos pos) { throw new UncertainGeometry(); }
            @Override public BlockState getBlockState(BlockPos pos) {
                if (pos.getX() < 0 || pos.getX() >= 16 || pos.getY() < 0 || pos.getY() >= 16 || pos.getZ() < 0 || pos.getZ() >= 16)
                    throw new UncertainGeometry();
                return blocks.get(pos.getX(), pos.getY(), pos.getZ());
            }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public int getHeight() { return 16; }
            @Override public int getBottomY() { return 0; }
        };
        try {
            for (int y = 0; y < 16; y++) {
                var state = blocks.get(x, y, z);
                if (state.getBlock() instanceof Stainable || state.isOf(Blocks.BEDROCK)) continue;
                // Arbitrary custom position/neighbor-dependent opacity cannot be proved from one saved page.
                if (!state.getBlock().getClass().getName().startsWith("net.minecraft.")) return Result.UNKNOWN;
                if (state.getOpacity(view, new BlockPos(x, y, z)) >= 15) return Result.BLOCKED;
            }
            return Result.PENDING;
        } catch (UncertainGeometry unknown) { return Result.UNKNOWN; }
    }
    private static final class UncertainGeometry extends RuntimeException { }

    /** State belongs to the retained block entity, never to a global world/chunk cache. */
    public static final class State {
        private Lease lease;
        private ExactInteger cursor;
        private CompletableFuture<Read> pending;
        private boolean enabled, open, clientOpen = true, publishedOpen = true;
        private boolean retryAfterFailure, failureLogged;
        private long failedTick;
        public boolean allows() { return !enabled || open && (lease == null || lease.valid); }
        public boolean clientAllows() { return clientOpen; }
        public void clientValue(boolean present, boolean value) { clientOpen = !present || value; }
        public boolean enabled() { return enabled; }
        public void close() {
            if (lease != null) lease.close();
            if (pending != null) pending.thenAccept(read -> read.lease().close());
            pending = null; lease = null; cursor = null; open = false;
        }

        public void tick(ServerWorld world, BeaconBlockEntity beacon) {
            if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
            enabled = true;
            var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
            var pos = new ChunkPos(beacon.getPos());
            if (lease != null && !lease.usable(frame, pos)) close();
            if (pending != null && pending.isDone()) {
                try {
                    var read = pending.join();
                    retryAfterFailure = false; failureLogged = false;
                    if (beacon.isRemoved() || !read.lease().usable(frame, pos)) read.lease().close();
                    else {
                        lease = read.lease(); cursor = read.page().next();
                        open = read.page().result() == Result.OPEN;
                        // Only PENDING continues. BLOCKED/UNKNOWN retain their lease until an exact owner write.
                        if (read.page().result() != Result.PENDING) cursor = null;
                    }
                } catch (java.util.concurrent.CompletionException failure) {
                    close(); retryAfterFailure = true; failedTick = world.getTime();
                    if (!failureLogged) {
                        failureLogged = true;
                        Unbound.LOGGER.warn("Beacon exterior authority unavailable at {} in {}; beam remains closed, retrying on the native 80-tick cadence",
                                beacon.getPos(), world.getRegistryKey().getValue(), failure.getCause());
                    }
                }
                pending = null;
            }
            var generator = world.getChunkManager().getChunkGenerator();
            boolean finite = generator instanceof LogicalChunkGenerator logical
                    && voidAbove(logical.verticalProfile(), logical.generationBand().getTopY(), frame, world.getTopY());
            boolean retryReady = !retryAfterFailure || world.getTime() != failedTick && world.getTime() % 80L == 0L;
            if (finite && retryReady && pending == null && (lease == null || cursor != null)) {
                var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
                pending = ((CanonicalIoAccess)(Object)worker).unbound$beaconStep(frame, pos,
                        beacon.getPos().getX() & 15, beacon.getPos().getZ() & 15, world.getTopSectionCoord(), cursor, lease);
            }
            if (publishedOpen != allows()) {
                publishedOpen = allows(); world.getChunkManager().markForUpdate(beacon.getPos());
            }
        }
    }
}
