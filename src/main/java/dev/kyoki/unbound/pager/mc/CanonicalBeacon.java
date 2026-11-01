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
    public record Body(java.util.Optional<net.minecraft.nbt.NbtCompound> geometry, Lease lease) { }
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
    static Result testPage(PalettedContainer<BlockState> blocks, int x, int z) { return testPage(blocks, x, z, 0, 0, 0); }
    static Result testPage(PalettedContainer<BlockState> blocks, int x, int z, int startX, int bottomY, int startZ) {
        BlockView view = new BlockView() {
            @Override public BlockEntity getBlockEntity(BlockPos pos) { throw new UncertainGeometry(); }
            @Override public BlockState getBlockState(BlockPos pos) {
                int localX = pos.getX() - startX, localY = pos.getY() - bottomY, localZ = pos.getZ() - startZ;
                if (localX < 0 || localX >= 16 || localY < 0 || localY >= 16 || localZ < 0 || localZ >= 16) throw new UncertainGeometry();
                return blocks.get(localX, localY, localZ);
            }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public int getHeight() { return 16; }
            @Override public int getBottomY() { return bottomY; }
        };
        try {
            for (int y = 0; y < 16; y++) {
                var state = blocks.get(x, y, z);
                if (state.getBlock() instanceof Stainable || state.isOf(Blocks.BEDROCK)) continue;
                // Arbitrary custom position/neighbor-dependent opacity cannot be proved from one saved page.
                if (!state.getBlock().getClass().getName().startsWith("net.minecraft.")) return Result.UNKNOWN;
                if (state.getOpacity(view, new BlockPos(startX + x, bottomY + y, startZ + z)) >= 15) return Result.BLOCKED;
            }
            return Result.PENDING;
        } catch (UncertainGeometry unknown) { return Result.UNKNOWN; }
    }
    private static final class UncertainGeometry extends RuntimeException { }

    private static BlockEntity loadedBeacon(net.minecraft.world.World world, int x, int y, int z) {
        var loaded = world.getChunkManager().getChunk(x >> 4, z >> 4);
        return loaded == null ? null : loaded.getBlockEntity(new BlockPos(x, y, z));
    }
    /** Native updateLevel still evaluates every actual base block and its normal four layers. */
    public static int baseBottom(net.minecraft.world.World world, int x, int y, int z) {
        var beacon = loadedBeacon(world, x, y, z);
        if (beacon instanceof Tracked tracked && tracked.unbound$beacon().baseAvailable(world.isClient)) return world.getBottomY() - 4;
        return world.getBottomY();
    }
    public static BlockState baseState(net.minecraft.world.World world, BlockPos position, int x, int y, int z) {
        if (position.getY() >= world.getBottomY()) return world.getBlockState(position);
        var beacon = loadedBeacon(world, x, y, z);
        if (beacon instanceof Tracked tracked) {
            BlockState state = tracked.unbound$beacon().baseState(world.isClient, position.getX() - x, y - position.getY(), position.getZ() - z);
            if (state != null) return state;
        }
        return world.getBlockState(position);
    }

    /** State belongs to the retained block entity, never to a global world/chunk cache. */
    public static final class State {
        private enum Phase { SAVED, PROCEDURAL, COMPLETE }
        private Phase phase = Phase.SAVED;
        private Lease lease;
        private ExactInteger cursor;
        private CompletableFuture<Read> pending;
        private CompletableFuture<CanonicalBeaconGeometry.Base> pendingBase;
        private CanonicalBeaconGeometry.Base base;
        private BlockState[] clientBase;
        private boolean baseNeeded;
        private boolean enabled, open, clientOpen = true, publishedOpen = true;
        private boolean retryAfterFailure, failureLogged;
        private long failedTick;
        public boolean allows() { return !enabled || open && lease != null && lease.valid && (!baseNeeded || base != null && base.usable()); }
        public boolean clientAllows() { return clientOpen; }
        public void clientValue(boolean present, boolean value) { clientOpen = !present || value; }
        public boolean enabled() { return enabled; }
        boolean baseAvailable(boolean client) { return client ? clientBase != null : base != null && base.usable(); }
        BlockState baseState(boolean client, int dx, int depth, int dz) {
            int index = CanonicalBeaconGeometry.index(dx, depth, dz);
            BlockState[] states = client ? clientBase : base != null && base.usable() ? base.states : null;
            return index < 0 || states == null ? null : states[index];
        }
        public void writeBase(net.minecraft.nbt.NbtCompound nbt) {
            if (base == null || !base.usable()) return;
            var list = new net.minecraft.nbt.NbtList();
            for (int i = 0; i < base.states.length; i++) if (base.states[i] != null) {
                var entry = new net.minecraft.nbt.NbtCompound(); entry.putInt("offset", i);
                entry.put("state", BlockState.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, base.states[i]).result()
                        .orElseThrow(() -> new IllegalStateException("Could not encode native beacon base state")));
                list.add(entry);
            }
            nbt.put("unbound_beacon_base", list);
        }
        public void readBase(net.minecraft.nbt.NbtCompound nbt) {
            clientBase = null;
            if (!nbt.contains("unbound_beacon_base", net.minecraft.nbt.NbtElement.LIST_TYPE)) return;
            var states = new BlockState[4 * 81];
            for (var value : nbt.getList("unbound_beacon_base", net.minecraft.nbt.NbtElement.COMPOUND_TYPE)) {
                var entry = (net.minecraft.nbt.NbtCompound)value; int index = entry.getInt("offset");
                if (index < 0 || index >= states.length || states[index] != null
                        || CanonicalBeaconGeometry.index(index % 9 - 4, index / 81 + 1, index % 81 / 9 - 4) != index) { clientOpen = false; return; }
                if (!entry.contains("state", net.minecraft.nbt.NbtElement.COMPOUND_TYPE)) { clientOpen = false; return; }
                var state = BlockState.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, entry.get("state")).result();
                if (state.isEmpty()) { clientOpen = false; return; }
                states[index] = state.orElseThrow();
            }
            clientBase = states;
        }
        public void close() {
            if (lease != null) lease.close();
            if (pending != null) pending.thenAccept(read -> read.lease().close());
            if (base != null) base.close();
            if (pendingBase != null) pendingBase.thenAccept(CanonicalBeaconGeometry.Base::close);
            pending = null; pendingBase = null; base = null; lease = null; cursor = null; open = false; phase = Phase.SAVED;
        }
        private void failed(ServerWorld world, BeaconBlockEntity beacon, java.util.concurrent.CompletionException failure) {
            close(); retryAfterFailure = true; failedTick = world.getTime();
            if (!failureLogged) {
                failureLogged = true;
                Unbound.LOGGER.warn("Beacon exterior authority unavailable at {} in {}; beam remains closed, retrying on the native 80-tick cadence",
                        beacon.getPos(), world.getRegistryKey().getValue(), failure.getCause());
            }
        }
        public void tick(ServerWorld world, BeaconBlockEntity beacon) {
            if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
            enabled = true;
            var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
            var pos = new ChunkPos(beacon.getPos());
            var generator = world.getChunkManager().getChunkGenerator();
            if (!(generator instanceof LogicalChunkGenerator logical)) return;
            baseNeeded = beacon.getPos().getY() - 4 < world.getBottomY();
            if (lease != null && !lease.usable(frame, pos) || base != null && !base.valid(frame, beacon.getPos())) close();
            if (pendingBase != null && pendingBase.isDone()) {
                try {
                    var ready = pendingBase.join();
                    if (beacon.isRemoved() || !ready.valid(frame, beacon.getPos())) ready.close();
                    else base = ready;
                    retryAfterFailure = false; failureLogged = false;
                } catch (java.util.concurrent.CompletionException failure) { failed(world, beacon, failure); }
                pendingBase = null;
            }
            if (pending != null && pending.isDone()) {
                try {
                    var read = pending.join(); retryAfterFailure = false; failureLogged = false;
                    if (beacon.isRemoved() || !read.lease().usable(frame, pos)) read.lease().close();
                    else {
                        lease = read.lease(); cursor = read.page().next();
                        if (phase == Phase.SAVED && read.page().result() == Result.OPEN) {
                            cursor = dev.kyoki.unbound.spatial.LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, world.getTopSectionCoord(), pos.z).y();
                            cursor = dev.kyoki.unbound.spatial.BeaconRay.first(logical.verticalProfile(), logical.generationBand().getBottomY(), cursor);
                            phase = Phase.PROCEDURAL;
                        } else if (read.page().result() != Result.PENDING) { open = read.page().result() == Result.OPEN; phase = Phase.COMPLETE; }
                    }
                } catch (java.util.concurrent.CompletionException failure) { failed(world, beacon, failure); }
                pending = null;
            }
            boolean retryReady = !retryAfterFailure || world.getTime() != failedTick && world.getTime() % 80L == 0L;
            var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
            var io = (CanonicalIoAccess)(Object)worker;
            if (baseNeeded && base == null && pendingBase == null && retryReady)
                pendingBase = CanonicalBeaconGeometry.base(world, logical, io, frame, beacon.getPos());
            if (retryReady && pending == null && phase != Phase.COMPLETE) {
                if (phase == Phase.SAVED) pending = io.unbound$beaconStep(frame, pos, beacon.getPos().getX() & 15,
                        beacon.getPos().getZ() & 15, world.getTopSectionCoord(), cursor, lease);
                else if (dev.kyoki.unbound.spatial.BeaconRay.openAbove(logical.verticalProfile(), logical.generationBand().getTopY(), cursor)) {
                    open = true; phase = Phase.COMPLETE;
                } else {
                    ExactInteger section = cursor; int localX = beacon.getPos().getX() & 15, localZ = beacon.getPos().getZ() & 15;
                    pending = CanonicalBeaconGeometry.row(logical, io, frame, pos, section, lease, null).thenApply(row ->
                            new Read(new Page(row.states() == null ? Result.UNKNOWN : testPage(row.states(), localX, localZ, pos.getStartX(), row.bottomY(), pos.getStartZ()), section.add(ExactInteger.ONE)), row.lease()));
                }
            }
            if (publishedOpen != allows()) { publishedOpen = allows(); world.getChunkManager().markForUpdate(beacon.getPos()); }
        }
    }
}
