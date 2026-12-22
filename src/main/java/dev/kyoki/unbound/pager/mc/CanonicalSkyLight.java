package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.worldgen.GenerationLightRestore;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.CanonicalLighting;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.storage.VersionedChunkStorage;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.LightingProvider;

/** Prepared SKY authority travels with the existing native chunk; save hooks only copy cached data. */
public final class CanonicalSkyLight {
    public static final String TAG = "unbound_sky_light";
    public static final String FRESH_BASELINE = "fresh_baseline";
    private CanonicalSkyLight() { }

    public interface Tracked {
        Proof unbound$skyLight();
        void unbound$skyLight(Proof proof);
        Object unbound$geometryToken();
        void unbound$geometryToken(Object token);
        CanonicalSavedLight.Lease unbound$savedLight();
        void unbound$savedLight(CanonicalSavedLight.Lease lease);
    }
    public interface GuardTracked {
        Guards unbound$skyGuards();
        ServerWorld unbound$skyWorld();
    }
    /** Guard sections belong to PRE_UPDATE; saved-light lease registration/retirement spans native lifecycle lanes. */
    public static final class Guards {
        private final Map<Long, Integer> sections = new HashMap<>();
        final Map<Long, CanonicalSavedLight.Lease> savedLights = new java.util.concurrent.ConcurrentHashMap<>();
    }

    public static final class Proof {
        private final LogicalSectionKey owner;
        private final int bottom, top;
        private final int[] floors;
        private final byte[] guard;
        private final NbtCompound cached;
        private Proof(LogicalSectionKey owner, int bottom, int top, int[] floors, byte[] guard, NbtCompound cached) {
            this.owner = owner; this.bottom = bottom; this.top = top;
            this.floors = floors.clone(); this.guard = guard.clone(); this.cached = cached.copy();
        }
        public LogicalSectionKey owner() { return owner; }
        public int bottomSection() { return bottom; }
        public int topSection() { return top; }
        public boolean layered() { return cached.getInt("format") == 2; }
        public int[] floors() { return floors.clone(); }
        public byte[] guard() { return guard.clone(); }
        public NbtCompound nbt() { return cached.copy(); }
        public NbtCompound witnesses() { return cached.getCompound("witnesses").copy(); }
        public boolean matches(FrameState frame, ChunkPos position, int bottom, int top) {
            return this.bottom == bottom && this.top == top && owner.equals(CanonicalSkyLight.owner(frame, position, bottom));
        }
    }

    /** Called from private asynchronous preparation, never from the native serializer. */
    public static Proof create(ServerWorld world, FrameState frame, ChunkPos position, int bottom, int top,
            int[] floors, ChunkNibbleArray guard, NbtCompound witnesses) throws IOException {
        return create(world, frame, position, bottom, top, floors, guard, witnesses, false);
    }

    static Proof create(ServerWorld world, FrameState frame, ChunkPos position, int bottom, int top,
            int[] floors, ChunkNibbleArray guard, NbtCompound witnesses, boolean layered) throws IOException {
        return create(values(world), frame, position, bottom, top, floors, guard.asByteArray(), witnesses, layered);
    }

    public static Proof create(PagedValueStore values, FrameState frame, ChunkPos position, int bottom, int top,
            int[] floors, byte[] guard, NbtCompound witnesses) throws IOException {
        return create(values, frame, position, bottom, top, floors, guard, witnesses, false);
    }

    private static Proof create(PagedValueStore values, FrameState frame, ChunkPos position, int bottom, int top,
            int[] floors, byte[] guard, NbtCompound witnesses, boolean layered) throws IOException {
        validate(bottom, top, floors, guard, layered);
        LogicalSectionKey owner = owner(frame, position, bottom);
        var data = new NbtCompound(); data.putInt("format", layered ? 2 : 1);
        data.putByteArray("owner", GameplayAddressPersistence.encode(values,
                GameplayPosition.blocks(owner.space(), owner.x(), owner.y(), owner.z())));
        data.putInt("bottom", bottom); data.putInt("top", top); data.putIntArray("floors", floors.clone());
        data.putByteArray("guard", guard.clone()); data.put("witnesses", witnesses.copy());
        return new Proof(owner, bottom, top, floors, guard, data);
    }

    public static Proof decode(PagedValueStore values, NbtCompound data) throws IOException {
        int format = data.getInt("format");
        if ((format != 1 && format != 2) || !data.contains("owner", NbtElement.BYTE_ARRAY_TYPE)
                || !data.contains("bottom", NbtElement.INT_TYPE) || !data.contains("top", NbtElement.INT_TYPE)
                || !data.contains("floors", NbtElement.INT_ARRAY_TYPE) || !data.contains("guard", NbtElement.BYTE_ARRAY_TYPE)
                || !data.contains("witnesses", NbtElement.COMPOUND_TYPE)) throw new IOException("Missing prepared SKY authority fields");
        int bottom = data.getInt("bottom"), top = data.getInt("top");
        int[] floors = data.getIntArray("floors"); byte[] guard = data.getByteArray("guard");
        try {
            validate(bottom, top, floors, guard, format == 2);
            var position = GameplayAddressPersistence.decode(values, data.getByteArray("owner"));
            if (position.x().fraction().signum() != 0 || position.y().fraction().signum() != 0 || position.z().fraction().signum() != 0)
                throw new IOException("Prepared SKY owner contains fractional section coordinates");
            var owner = new LogicalSectionKey(position.space(), position.x().absoluteBlock(), position.y().absoluteBlock(), position.z().absoluteBlock());
            return new Proof(owner, bottom, top, floors, guard, data);
        } catch (IllegalArgumentException | ArithmeticException invalid) { throw new IOException("Invalid prepared SKY authority", invalid); }
    }

    private static void validate(int bottom, int top, int[] floors, byte[] guard, boolean layered) {
        if (bottom >= top || floors.length != 256 || guard.length != ChunkNibbleArray.BYTES_LENGTH)
            throw new IllegalArgumentException("Prepared SKY authority has a different native window");
        int nativeTop = Math.multiplyExact(top, 16), lowest = Math.multiplyExact(bottom, 16);
        if (lowest < -2048 || Math.addExact(nativeTop, 31) > 2047)
            throw new IllegalArgumentException("Prepared SKY guard exceeds native packed positions");
        int upper = layered ? SkyIslandLight.groupTop(nativeTop - 1) : nativeTop + 33;
        for (int floor : floors) if (floor != Integer.MIN_VALUE && (floor <= nativeTop || floor > upper))
            throw new IllegalArgumentException("An immutable SKY floor must belong to an excluded upper owner");
    }

    private static LogicalSectionKey owner(FrameState frame, ChunkPos position, int bottom) {
        return LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), position.x, bottom, position.z);
    }
    public static void attach(Chunk chunk, Proof proof) {
        var tracked = (Tracked)unwrap(chunk); tracked.unbound$skyLight(proof);
        if (proof == null && tracked.unbound$savedLight() != null) tracked.unbound$savedLight().invalidate();
    }
    public static Proof attached(Chunk chunk) { return ((Tracked)unwrap(chunk)).unbound$skyLight(); }
    public static void transfer(Chunk from, Chunk to) { attach(to, attached(from)); }
    private static Chunk unwrap(Chunk chunk) { return chunk instanceof WrapperProtoChunk wrapper ? wrapper.getWrappedChunk() : chunk; }

    private static CanonicalLightInputs.State liveInput(ServerWorld world, int x, int z) {
        // This is vanilla's non-loading light-source query, unlike getWorldChunk which returns
        // null off the server thread. Its published holder futures are also used by native light.
        var source = world.getChunkManager().getChunk(x, z);
        if (!(source instanceof Chunk chunk) || !(unwrap(chunk) instanceof WorldChunk owner)) return null;
        var tracked = (Tracked)owner;
        return new CanonicalLightInputs.State(tracked.unbound$geometryToken(), tracked.unbound$skyLight() != null);
    }

    /** Called immediately after a real WorldChunk palette swap, before its native light check is queued. */
    public static void geometryChanged(WorldChunk chunk) {
        if (!(chunk.getWorld() instanceof ServerWorld world) || !enabled(world)) return;
        ((Tracked)chunk).unbound$geometryToken(new Object());
        attach(chunk, null);
        var center = chunk.getPos();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            var source = world.getChunkManager().getChunk(x, z);
            if (source instanceof Chunk nearby) attach(nearby, null);
        }
    }

    private static boolean enabled(ServerWorld world) {
        return UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()));
    }
    private static PagedValueStore values(ServerWorld world) {
        return new PagedValueStore(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey())
                .resolve(SectionStorageFormat.DIRECTORY).resolve("region").resolve("coordinates"));
    }

    /** The same fresh native LIGHT future supplies the authority; no second source or live solve. */
    public static CompletableFuture<Chunk> fresh(ServerLightingProvider lighting, Chunk chunk, GenerationContext context,
            Function<CanonicalLighting.Snapshot, CompletableFuture<Chunk>> original) {
        ServerWorld world = lighting instanceof GuardTracked tracked ? tracked.unbound$skyWorld() : null;
        // LIGHT also runs as a load task for a saved LIGHT/SPAWN proto. When
        // its stale arrays were discarded, bind new authority to this solve.
        boolean restoring = GenerationLightRestore.loading() && (chunk.isLightOn() || chunk.getStatus() == ChunkStatus.FULL);
        if (world == null || !enabled(world) || restoring || attached(chunk) != null)
            return original.apply(null);
        var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
        var io = (CanonicalIoAccess)(Object)worker;
        FrameState captured = context.frame();
        CanonicalLightInputs.Source live = (x, z) -> liveInput(world, x, z);
        var liveInputs = CanonicalLightInputs.capture(chunk.getPos(), live);
        boolean nativeBand = CanonicalLighting.nativeCompleteBand(lighting, context, chunk);
        boolean layered = CanonicalLighting.layeredSky(context, chunk);
        if (layered && !SkyIslandLight.openUpperGuard(chunk)) return original.apply(null);
        return io.unbound$captureSkyWitnesses(captured, chunk.getPos()).thenComposeAsync(witnesses -> {
            boolean projected = !layered && !CanonicalLighting.extensionOnly(context, chunk)
                    && CanonicalLighting.needsSourceLight(lighting, context, chunk);
            CanonicalLighting.Snapshot source = projected ? context.generator().canonicalLighting(chunk.getPos().x, chunk.getPos().z) : null;
            return original.apply(source).thenComposeAsync(ready -> {
                if (!current(world, captured)) { attach(ready, null); return CompletableFuture.completedFuture(ready); }
                try {
                    int[] floors = new int[256]; Arrays.fill(floors, Integer.MIN_VALUE);
                    var guard = new ChunkNibbleArray(new byte[ChunkNibbleArray.BYTES_LENGTH]);
                    if (world.getDimension().hasSkyLight()) {
                        if (layered) guard.clear(15);
                        else if (source != null) { floors = source.externalFloors(context, ready); guard = source.upperGuard(context, ready); }
                        else {
                            var vertical = dev.kyoki.unbound.spatial.VerticalTerrain.window(context.generator().verticalProfile(), captured.verticalOrigin(),
                                    ready.getBottomY(), ready.getTopY() + 32);
                            boolean closed = vertical.terrain(ready.getTopY() - 1) || vertical.below(ready.getTopY() - 1);
                            // A complete finite source has no excluded native roof. Amplified's
                            // upper extension is outside D26, not a roof above that source.
                            if (closed && !nativeBand) Arrays.fill(floors, ready.getTopY() + 33);
                            if (!closed) guard.clear(15);
                        }
                    }
                    Proof initial = create(world, captured, ready.getPos(), ready.getBottomSectionCoord(), ready.getTopSectionCoord(), floors, guard, witnesses, layered);
                    NbtCompound data = initial.nbt(); data.put(FRESH_BASELINE, captureFreshBaseline(ready, captured));
                    Proof proof = new Proof(initial.owner, initial.bottom, initial.top, initial.floors, initial.guard, data);
                    return guardFuture(lighting, ready, proof).thenCompose(unused -> io.unbound$validateSkyWitnesses(captured, ready.getPos(), witnesses))
                            .thenApply(valid -> {
                                boolean trusted = valid && current(world, captured) && liveInputs.unchanged(live);
                                attach(ready, trusted ? proof : null);
                                // Publish before the second validation: a concurrent real edit either
                                // changes a token here or sees this attached proof and invalidates it.
                                if (trusted && !liveInputs.unchanged(live)) attach(ready, null);
                                return ready;
                            });
                } catch (IOException failure) {
                    return CompletableFuture.failedFuture(new UncheckedIOException("Could not bind fresh LIGHT authority", failure));
                }
            }, context.executor(Util.getMainWorkerExecutor()));
        }, context.executor(Util.getMainWorkerExecutor()));
    }

    private static boolean current(ServerWorld world, FrameState captured) {
        var frame = RebaseEngine.of(world.getServer()).frameOf(world);
        return frame != null && frame.state().equals(captured);
    }

    private static CompletableFuture<Void> guardFuture(LightingProvider lighting, Chunk chunk, Proof proof) {
        if (!(lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?>)) return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<Void>();
        GenerationLightRestore.enqueuePreUpdate(lighting, chunk.getPos(), chunk.getBottomY(), () -> {
            try { install(lighting, chunk, proof); result.complete(null); }
            catch (Throwable failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    /** Own immutable palettes only; the prepared next section supplies the actual upper interface. */
    public static NbtCompound captureFreshBaseline(Chunk chunk, FrameState frame) throws IOException {
        CanonicalSkyBoundary.Proof boundary = CanonicalSkyBoundary.attached(chunk);
        if (boundary == null || !boundary.matches(frame, chunk.getPos(), chunk.getTopSectionCoord()))
            throw new IOException("Fresh LIGHT has no exact prepared upper boundary");
        var upper = CanonicalSkyBoundary.BLOCKS.parse(NbtOps.INSTANCE, boundary.blocks()).result()
                .orElseThrow(() -> new IOException("Prepared fresh upper palette is invalid"));
        BlockView view = new BlockView() {
            @Override public int getBottomY() { return chunk.getBottomY(); }
            @Override public int getHeight() { return chunk.getHeight() + 16; }
            @Override public BlockEntity getBlockEntity(BlockPos position) { return chunk.getBlockEntity(position); }
            @Override public BlockState getBlockState(BlockPos position) {
                if (position.getY() >= chunk.getTopY() && position.getY() < chunk.getTopY() + 16)
                    return upper.get(Math.floorMod(position.getX(), 16), position.getY() - chunk.getTopY(), Math.floorMod(position.getZ(), 16));
                return chunk.getBlockState(position);
            }
            @Override public FluidState getFluidState(BlockPos position) { return getBlockState(position).getFluidState(); }
        };
        var sections = new NbtList();
        for (int index = 0; index < chunk.countVerticalSections(); index++) {
            int y = chunk.sectionIndexToCoord(index); var section = chunk.getSection(index);
            NbtElement palette = CanonicalSkyBoundary.BLOCKS.encodeStart(NbtOps.INSTANCE, section.getBlockStateContainer()).result()
                    .orElseThrow(() -> new IOException("Could not capture fresh native block palette"));
            if (!(palette instanceof NbtCompound blocks)) throw new IOException("Fresh palette is not a compound");
            var entry = new NbtCompound(); entry.putInt("Y", y); entry.put("block_states", blocks);
            entry.putByteArray("sky_summary", NativeSkySectionSummary.summarize(view, chunk.getPos().getStartX(), y * 16, chunk.getPos().getStartZ(), section.isEmpty()));
            sections.add(entry);
        }
        var baseline = new NbtCompound(); baseline.put("sections", sections); return baseline;
    }

    public static void serialize(ServerWorld world, Chunk chunk, NbtCompound nbt) {
        if (!enabled(world)) return;
        Proof proof = attached(chunk);
        if (proof == null || !CanonicalLightInputs.capture(chunk.getPos(), (x, z) -> liveInput(world, x, z))
                .unchanged((x, z) -> liveInput(world, x, z))) {
            nbt.putBoolean("isLightOn", false);
            nbt.remove(TAG);
            return;
        }
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        if (!proof.matches(frame, chunk.getPos(), chunk.getBottomSectionCoord(), chunk.getTopSectionCoord())) {
            nbt.remove(TAG); nbt.putBoolean("isLightOn", false); return;
        }
        nbt.put(TAG, proof.nbt());
    }

    public static void restore(ServerWorld world, Chunk chunk, NbtCompound nbt) {
        if (!enabled(world)) return;
        if (!nbt.contains(TAG, NbtElement.COMPOUND_TYPE)) {
            if (chunk.getStatus() == ChunkStatus.FULL) throw new IllegalStateException("Saved FULL canonical chunk has no prepared SKY authority");
            return;
        }
        try {
            Proof proof = decode(values(world), nbt.getCompound(TAG));
            FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
            if (!proof.matches(frame, chunk.getPos(), chunk.getBottomSectionCoord(), chunk.getTopSectionCoord()))
                throw new IOException("Saved SKY authority belongs to another exact logical window");
            attach(chunk, proof);
        } catch (IOException invalid) { throw new UncheckedIOException("Saved canonical SKY requires private preparation before FULL admission", invalid); }
    }

    /** All provider changes execute before native edge repair on the existing PRE_UPDATE lane. */
    public static void enqueue(LightingProvider lighting, Chunk chunk, FrameState frame) {
        Proof proof = attached(chunk);
        if (proof == null || !(lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?>)) return;
        if (!proof.matches(frame, chunk.getPos(), chunk.getBottomSectionCoord(), chunk.getTopSectionCoord()))
            throw new IllegalStateException("Cannot install SKY authority captured in another frame");
        GenerationLightRestore.enqueuePreUpdate(lighting, chunk.getPos(), chunk.getBottomY(), () -> install(lighting, chunk, proof));
    }

    private static void install(LightingProvider lighting, Chunk chunk, Proof proof) {
        var sky = (ChunkLightProvider<?, ?>)lighting.get(LightType.SKY);
        if (proof.layered()) SkyIslandLight.installExcluded(unwrap(chunk), proof.floors());
        else NativeSkyCutoff.replace(unwrap(chunk), proof.floors());
        int guardY = proof.topSection() + 1;
        if (lighting instanceof GuardTracked tracked) {
            Integer previous = tracked.unbound$skyGuards().sections.put(chunk.getPos().toLong(), guardY);
            if (previous != null && previous != guardY) retire(sky, chunk.getPos(), previous);
        }
        var position = ChunkSectionPos.from(chunk.getPos(), guardY);
        sky.setSectionStatus(position, false);
        sky.enqueueSectionData(position.asLong(), new ChunkNibbleArray(proof.guard()));
        // Publish the guard before cached edge reconciliation reads effective SKY; its implicit
        // above-column15 override is independent of a present zero array below that guard.
        while (sky.hasUpdates()) sky.doLightUpdates();
    }

    public static void unloaded(LightingProvider lighting, ChunkPos position) {
        if (!(lighting instanceof GuardTracked tracked)) return;
        var lease = tracked.unbound$skyGuards().savedLights.remove(position.toLong());
        if (lease != null) lease.close();
        if (!(lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?> sky)) return;
        Integer guard = tracked.unbound$skyGuards().sections.remove(position.toLong());
        if (guard != null) retire(sky, position, guard);
    }
    private static void retire(ChunkLightProvider<?, ?> sky, ChunkPos position, int y) {
        var section = ChunkSectionPos.from(position, y); sky.enqueueSectionData(section.asLong(), null); sky.setSectionStatus(section, true);
    }
}
