package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.mixin.ChunkUnloadAccess;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.PlayerPositionAuthority;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.RebasePolicy;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.entity.Entity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.pager.mc.UnboundDimensions;

/**
 * Moves a live UNBOUND dimension to a different frame (origin sector and vertical slab) without changing anything logical.
 *
 * <p>Every step is a boundary named in {@link FaultInjector}. The one commit point is {@link LiveFrame#commit}: before it the world is
 * entirely the old frame, after it entirely the new one. Everything position-bearing on disk is stamped and translated on read
 * ({@link StorageTranslation}, {@link PlayerFrames}), so nothing stored needs rewriting; what is left is purely in-memory: park the
 * players, let vanilla unload and save every chunk, switch, purge the caches vanilla keys by physical position, put the players back.
 *
 * <p>Driven from the server thread: {@link #request} starts a job and {@link #tick} advances it once per world tick.
 */
public final class RebaseEngine {
    public static final RegistryKey<World> LIMBO = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound_limbo", "limbo"));
    /** Where parked players stand: on the barrier floor of the limbo dimension. */
    private static final double LIMBO_X = 0.5, LIMBO_Y = -63.0, LIMBO_Z = 0.5;
    // Native generation and IO complete on their own clocks, including during accelerated server ticks.
    private static final long DRAIN_TIMEOUT_SECONDS = 60;
    private static final long DRAIN_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(DRAIN_TIMEOUT_SECONDS);
    /** Keep every physical coordinate comfortably inside the +-30M vanilla envelope. */
    private static final double SAFE_HORIZONTAL = PhysicalPosition.HORIZONTAL_LIMIT - 2_048;

    public record Result(boolean ok, String message, FrameState before, FrameState after) { }

    private static final Map<MinecraftServer, RebaseEngine> ENGINES = new java.util.WeakHashMap<>();

    public static synchronized RebaseEngine of(MinecraftServer server) { return ENGINES.computeIfAbsent(server, RebaseEngine::new); }
    static synchronized void close(MinecraftServer server) { ENGINES.remove(server); }

    private final MinecraftServer server;
    private final Map<RegistryKey<World>, Job> jobs = new HashMap<>();
    private final Map<UUID, ServerPlayerEntity> awaitingReturn = new HashMap<>();
    private final Set<UUID> preparingReturn = new HashSet<>();
    private final Map<ServerWorld, Job> interrupted = new HashMap<>();
    private final Map<RegistryKey<World>, RebasePolicy> policies = new HashMap<>();
    private final Map<RegistryKey<World>, Path> framePaths = new java.util.concurrent.ConcurrentHashMap<>();
    private long rebases;
    private boolean autoEnabled = true;

    private RebaseEngine(MinecraftServer server) { this.server = server; }

    public long completedRebases() { return rebases; }

    /** The automatic trigger (threshold and vertical window) is on by default. Scripted tests switch it off so that only their own rebases happen. */
    public void setAutoEnabled(boolean enabled) { this.autoEnabled = enabled; }
    public boolean busy(ServerWorld world) { return jobs.containsKey(world.getRegistryKey()) || interrupted.containsKey(world); }
    public boolean anyBusy() { return !jobs.isEmpty() || !interrupted.isEmpty(); }

    private enum Step { PARKED, DRAINED, FLUSHED, COMMITTED, PURGED, FORCED, RESTORED }

    private static final class Job {
        final ServerWorld world;
        final Path dir;
        final LiveFrame frame;
        final RebaseJournal journal;
        final int dxBlocks, dzBlocks, dyPhysical;
        final CompletableFuture<Result> done = new CompletableFuture<>();
        final OldFrameWrites writes = new OldFrameWrites();
        final Map<UUID, ServerPlayerEntity> placed = new HashMap<>();
        Step reached = null;
        Throwable interruptedBy;
        int ticks, quiet, holderQuiet;
        long parkedAtNanos;
        Job(ServerWorld world, Path dir, LiveFrame frame, RebaseJournal journal, int dx, int dz, int dy) {
            this.world = world; this.dir = dir; this.frame = frame; this.journal = journal; this.dxBlocks = dx; this.dzBlocks = dz; this.dyPhysical = dy;
        }
        boolean committed() { return frame.state().equals(journal.to()); }
    }

    // ------------------------------------------------------------------ requesting

    public static Path dimensionDir(MinecraftServer server, RegistryKey<World> key) {
        return DimensionType.getSaveDirectory(key, server.getSavePath(WorldSavePath.ROOT).normalize()).toAbsolutePath().normalize();
    }

    /** Only the historical namespace can be identified without a live world. */
    public static boolean legacyDimension(RegistryKey<World> key) {
        return key.getValue().getNamespace().equals(UnboundDimensions.NAMESPACE);
    }

    /** Use the decoded generator, never its terrain salt or a global set of dimension names. */
    public static boolean isUnbound(RegistryKey<World> key, ChunkGenerator generator) {
        return legacyDimension(key) || generator instanceof LogicalChunkGenerator;
    }

    public static boolean isUnbound(World world) {
        if (world == null) return false;
        if (world instanceof ServerWorld server && server.getChunkManager() != null)
            return isUnbound(world.getRegistryKey(), server.getChunkManager().getChunkGenerator());
        return legacyDimension(world.getRegistryKey())
                || world instanceof DimensionMode.View view && view.unbound$mode().logical();
    }

    public static boolean supportsFrame(ServerWorld world, FrameState state) {
        if (!state.usesCompactDecimal()) return true;
        return world.getChunkManager().getChunkGenerator() instanceof dev.kyoki.unbound.worldgen.LogicalChunkGenerator generator
                && generator.coordinateIdentity() == dev.kyoki.unbound.spatial.CoordinateIdentity.COMPACT_NUMERIC;
    }

    public LiveFrame frameOf(ServerWorld world) {
        var key = world.getRegistryKey();
        var path = framePaths.get(key);
        if (path == null) path = framePaths.computeIfAbsent(key, id -> dimensionDir(server, id));
        return FrameRegistry.existingCanonical(path);
    }

    /** Move the origin by whole sectors. Positive sectors move the window toward +logical (physical coordinates shrink). */
    public CompletableFuture<Result> request(ServerWorld world, int sectorsX, int sectorsZ, int slabs) {
        FrameState none = null;
        try {
            if (!isUnbound(world)) return fail(none, "not an UNBOUND dimension: " + world.getRegistryKey().getValue());
            if (sectorsX == 0 && sectorsZ == 0 && slabs == 0) return fail(none, "nothing to do");
            if (jobs.containsKey(world.getRegistryKey())) return fail(none, "a rebase is already running in this dimension");
            ServerWorld limbo = server.getWorld(LIMBO);
            if (limbo == null) return fail(none, "the limbo dimension is missing (data pack unbound_limbo:limbo not loaded)");
            Path dir = dimensionDir(server, world.getRegistryKey());
            LiveFrame frame = FrameRegistry.existing(dir);
            if (frame == null) return fail(none, "no frame is open for " + dir);
            FrameState from = frame.state();
            FrameState to = from.moved(ExactInteger.of(sectorsX), ExactInteger.of(sectorsZ), ExactInteger.of(slabs));
            if (!supportsFrame(world, to)) return fail(from, "This dimension uses the legacy coordinate format.");
            int dx = Math.multiplyExact(sectorsX, LogicalAxis.SECTOR_BLOCKS), dz = Math.multiplyExact(sectorsZ, LogicalAxis.SECTOR_BLOCKS);
            int dy = Math.multiplyExact(-slabs, FrameConstants.Y_SECTOR_BLOCKS);

            List<PlayerReturn> returns = new ArrayList<>();
            List<GameplayPosition> exactPositions = new ArrayList<>();
            for (ServerPlayerEntity p : world.getPlayers()) {
                if (TeleportService.hasPending(p) || ownsReturn(p))
                    return fail(from, "an earlier transition still owns " + p.getName().getString());
                var exact = PlayerPositionAuthority.capture(p, from);
                var target = to.project(exact);
                double nx = target.x(), ny = target.y(), nz = target.z();
                if (Math.abs(nx) >= SAFE_HORIZONTAL || Math.abs(nz) >= SAFE_HORIZONTAL)
                    return fail(from, "that shift would put " + p.getName().getString() + " outside the vanilla coordinate envelope");
                if (dy != 0 && (ny < world.getBottomY() + 16 || ny > world.getTopY() - 16))
                    return fail(from, "that shift would put " + p.getName().getString() + " outside this dimension's vertical window");
                Vec3d v = p.getVelocity();
                returns.add(new PlayerReturn(p.getUuid(), new double[]{p.getX(), p.getY(), p.getZ()}, new double[]{nx, ny, nz}, p.getYaw(), p.getPitch(),
                        new double[]{v.x, v.y, v.z}, p.fallDistance));
                exactPositions.add(exact);
            }
            LongSet forced = world.getForcedChunks();
            List<Long> forcedFrom = new ArrayList<>(), forcedTo = new ArrayList<>();
            for (long l : forced) {
                ChunkPos c = new ChunkPos(l);
                long moved = chunkLong(c.x - dx / 16, c.z - dz / 16);
                if (Math.abs(c.x - dx / 16) >= PhysicalChunkPosition.LIMIT - 2 || Math.abs(c.z - dz / 16) >= PhysicalChunkPosition.LIMIT - 2) {
                    Unbound.LOGGER.warn("UNBOUND: forced chunk {} falls outside the physical window after the rebase and is released", c);
                    forcedFrom.add(l);
                    continue;
                }
                forcedFrom.add(l); forcedTo.add(moved);
            }
            if (hasJournal(dir)) return fail(from, "an earlier rebase journal still owns this dimension");
            for (int i = 0; i < returns.size(); i++)
                returns.set(i, returns.get(i).withExactPosition(dir, exactPositions.get(i)));
            RebaseJournal journal = new RebaseJournal(UUID.randomUUID().toString(), from, to, returns, forcedFrom, forcedTo);
            Job job = new Job(world, dir, frame, journal, dx, dz, dy);
            return start(job, limbo);
        } catch (IOException | RuntimeException e) {
            Unbound.LOGGER.error("UNBOUND: could not start a rebase", e);
            return fail(none, "could not start: " + e);
        }
    }

    /**
     * Select another logical working set when no player or forced ticket needs translating.
     * Existing chunks/entities still unload and flush under the OLD frame, through the normal journal transaction.
     * This is not a displacement of an occupied working set: no logical axis is narrowed into a physical delta.
     */
    public CompletableFuture<Result> requestUnoccupied(ServerWorld world, FrameState destination) {
        FrameState from = null;
        try {
            if (!isUnbound(world)) return fail(null, "not an UNBOUND dimension");
            if (jobs.containsKey(world.getRegistryKey())) return fail(null, "a rebase is already running");
            if (!world.getPlayers().isEmpty() || !world.getForcedChunks().isEmpty())
                return fail(null, "remote window selection requires no players or forced chunks");
            ServerWorld limbo = server.getWorld(LIMBO);
            if (limbo == null) return fail(null, "the limbo dimension is missing");
            Path dir = dimensionDir(server, world.getRegistryKey());
            LiveFrame frame = FrameRegistry.existing(dir);
            if (frame == null) return fail(null, "no frame is open");
            from = frame.state();
            if (!from.space().equals(destination.space())) return fail(from, "remote window belongs to another dimension");
            if (!supportsFrame(world, destination)) return fail(from, "This dimension uses the legacy coordinate format.");
            if (from.equals(destination)) return CompletableFuture.completedFuture(new Result(true, "already selected", from, from));
            RebaseJournal journal = new RebaseJournal(UUID.randomUUID().toString(), from, destination, List.of(), List.of(), List.of());
            return start(new Job(world, dir, frame, journal, 0, 0, 0), limbo);
        } catch (RuntimeException e) {
            return fail(from, "could not select remote window: " + e);
        }
    }

    private CompletableFuture<Result> start(Job job, ServerWorld limbo) {
        if (hasJournal(job.dir)) return fail(job.journal.from(), "an earlier rebase journal still owns this dimension");
        jobs.put(job.world.getRegistryKey(), job);
        Unbound.LOGGER.info("UNBOUND rebase {} of {} started: {} -> {}, {} player(s), {} forced chunk(s)", job.journal.id(),
                job.world.getRegistryKey().getValue(), job.journal.from(), job.journal.to(), job.journal.players().size(), job.journal.forcedFrom().size());
        try {
            job.journal.write(job.dir);
            FaultInjector.boundary("journal-written");
            park(job, limbo);
            job.reached = Step.PARKED;
            FaultInjector.boundary("players-parked");
            for (long l : job.journal.forcedFrom()) job.world.setChunkForced(ChunkPos.getPackedX(l), ChunkPos.getPackedZ(l), false);
            FaultInjector.boundary("forced-cleared");
            job.parkedAtNanos = System.nanoTime();
        } catch (Throwable t) {
            recoverInPlace(job, t);
        }
        return job.done;
    }

    private static long chunkLong(int x, int z) { return ChunkPos.toLong(x, z); }

    private static CompletableFuture<Result> fail(FrameState frame, String why) {
        return CompletableFuture.completedFuture(new Result(false, why, frame, frame));
    }

    // ------------------------------------------------------------------ ticking

    /** Advance this world's job by one tick, or look for an automatic rebase. Call once per world tick (END_WORLD_TICK). */
    public void tick(ServerWorld world) {
        Job job = jobs.get(world.getRegistryKey());
        if (job == null) {
            if (!interrupted.containsKey(world)) autoTrigger(world);
            return;
        }
        try {
            job.ticks++;
            if (job.reached == Step.PARKED) drain(job);
        } catch (Throwable t) {
            recoverInPlace(job, t);
        }
    }

    private void drain(Job job) throws IOException {
        ServerWorld w = job.world;
        boolean timedOut = System.nanoTime() - job.parkedAtNanos >= DRAIN_TIMEOUT_NANOS;
        int loaded = w.getChunkManager().getLoadedChunkCount();
        job.holderQuiet = loaded == 0 ? job.holderQuiet + 1 : 0;
        var storage = w.getChunkManager().threadedAnvilChunkStorage;
        // An empty holder map can still have hundreds of unload callbacks. The regular
        // tick may have exhausted its budget before it reached this parked world.
        boolean parked = job.holderQuiet >= 2 && !w.isSavingDisabled() && w.getPlayers().isEmpty();
        boolean queued = parked && storage.shouldDelayShutdown();
        if (queued) {
            long start = System.nanoTime();
            ((ChunkUnloadAccess) storage).unbound$progressUnloads(
                    () -> System.nanoTime() - start < TimeUnit.MILLISECONDS.toNanos(4));
        }
        int retired = EntityStorageCache.retireTracking(((ServerEntityAccess)w).unbound$entityManager(), parked && !queued);
        if (retired != 0) Unbound.LOGGER.info("UNBOUND rebase {}: hid {} tracked columns after holder drain",
                job.journal.id(), retired);
        boolean empty = loaded == 0 && retired == 0 && !w.iterateEntities().iterator().hasNext();
        job.quiet = empty ? job.quiet + 1 : 0;
        boolean ready = job.writes.ready(job.quiet >= 2 && parked && !queued, () -> storage.worker.completeAll(false));
        if (job.quiet < 2) {
            if (job.ticks % 100 == 0) Unbound.LOGGER.info("UNBOUND rebase {}: waiting for unload, {} chunk(s) loaded, queued={}, visible entities={}",
                    job.journal.id(), loaded, queued, w.iterateEntities().iterator().hasNext());
            if (timedOut) throw new IllegalStateException("the dimension did not unload within " + DRAIN_TIMEOUT_SECONDS + " seconds ("
                    + w.getChunkManager().getLoadedChunkCount() + " chunks still loaded)");
            return;
        }
        if (!ready) {
            if (timedOut) throw new IllegalStateException("the dimension still had chunk saves pending after " + DRAIN_TIMEOUT_SECONDS + " seconds");
            return;
        }
        // This is still the OLD frame. Flush entities, chunks and POIs synchronously,
        // then recheck for work admitted since the worker reported completion.
        w.save(null, true, false);
        ((PhysicalCache) w).unbound$flushPhysical();
        if (storage.shouldDelayShutdown() || EntityStorageCache.hasTracking(w) || w.iterateEntities().iterator().hasNext()) {
            if (timedOut) throw new IllegalStateException("the dimension still had chunk saves pending after " + DRAIN_TIMEOUT_SECONDS + " seconds");
            return;
        }
        job.reached = Step.DRAINED;
        FaultInjector.boundary("drained");
        w.save(null, true, false);
        ((PhysicalCache) w).unbound$flushPhysical();
        if (storage.shouldDelayShutdown() || EntityStorageCache.hasTracking(w) || w.iterateEntities().iterator().hasNext())
            throw new IllegalStateException("old-frame work returned during the final save");
        job.reached = Step.FLUSHED;
        FaultInjector.boundary("flushed");
        runAfterFlush(job);
    }

    private void runAfterFlush(Job job) throws IOException {
        if (job.reached == Step.FLUSHED) {
            job.frame.commit(job.journal.to());               // THE commit point
            job.reached = Step.COMMITTED;
            FaultInjector.boundary("committed");
        }
        if (job.reached == Step.COMMITTED) {
            LogicalBlockEvents.translateAfterCommit(job.world, job.journal.from(), job.frame.state());
            ((PhysicalCache) job.world).unbound$purgePhysicalCache();
            job.reached = Step.PURGED;
            FaultInjector.boundary("purged");
        }
        if (job.reached == Step.PURGED) {
            restoreForced(job, job.journal.forcedTo());
            job.world.save(null, true, false);
            job.reached = Step.FORCED;
            FaultInjector.boundary("forced-restored");
        }
        if (job.reached == Step.FORCED) {
            restorePlayers(job, true);
            job.reached = Step.RESTORED;
            FaultInjector.boundary("players-restored");
        }
        finish(job, true, "rebased");
    }

    private void finish(Job job, boolean ok, String message) throws IOException {
        RebaseJournal.delete(job.dir);
        reclaimUnownedPositions(job.dir, job.journal.players());
        jobs.remove(job.world.getRegistryKey());
        interrupted.remove(job.world);
        Unbound.LOGGER.info("UNBOUND rebase {} {}: {}", job.journal.id(), ok ? "finished" : "ended without moving", message);
        if (ok) rebases++;
        job.done.complete(new Result(ok, message, job.journal.from(), job.frame.state()));
        if (ok) {
            try { FaultInjector.boundary("journal-deleted"); } // everything is already durable and complete: a fault here changes nothing
            catch (RuntimeException e) { Unbound.LOGGER.info("UNBOUND: fault injected after the final step: {}", e.toString()); }
        }
    }

    /**
     * A step failed (or a test injected a fault). Before the commit point the answer is to undo: put the players back in the old frame.
     * After it, finish the remaining steps in the new frame. Both paths are the same ones restart recovery uses.
     */
    private void recoverInPlace(Job job, Throwable cause) {
        Unbound.LOGGER.error("UNBOUND: rebase {} interrupted at step {}: {}", job.journal.id(), job.reached, cause.toString());
        try {
            finishRecovery(job, cause);
        } catch (Throwable second) {
            Unbound.LOGGER.error("UNBOUND: in-place recovery failed; the journal stays for recovery", second);
            // Keep the journal authoritative. Movement after a failed retirement must not race its replay.
            if (hasJournal(job.dir)) deferRecovery(job, cause);
            jobs.remove(job.world.getRegistryKey());
            job.done.complete(new Result(false, "failed: " + cause + " / " + second, job.journal.from(), job.frame.state()));
        }
    }

    private void deferRecovery(Job job, Throwable cause) {
        job.interruptedBy = cause;
        interrupted.put(job.world, job);
        if (job.reached == Step.RESTORED) job.reached = Step.FORCED;
        for (PlayerReturn row : job.journal.players()) {
            var player = server.getPlayerManager().getPlayer(row.uuid());
            if (player != null) park(player, server.getWorld(LIMBO));
        }
    }

    private void finishRecovery(Job job, Throwable cause) throws IOException {
        if (job.committed()) {
            if (job.reached == null || job.reached.ordinal() < Step.COMMITTED.ordinal()) job.reached = Step.COMMITTED;
            runAfterFlush(job);
            return;
        }
        restoreForced(job, job.journal.forcedFrom());
        restorePlayers(job, false);
        finish(job, false, "rolled back after: " + cause);
    }

    // ------------------------------------------------------------------ steps

    private void park(Job job, ServerWorld limbo) {
        for (ServerPlayerEntity p : new ArrayList<>(job.world.getPlayers())) park(p, limbo);
    }

    public static void park(ServerPlayerEntity p, ServerWorld limbo) {
        if (limbo == null || p.getServerWorld() == limbo) return;
        if (!limbo.getRegistryKey().equals(LIMBO)) throw new IllegalArgumentException("Expected the parking dimension");
        // Only this private, flat barrier world needs a minimal watch radius. Apply it before
        // admitting the player so no distant tickets compete with retiring the old window.
        limbo.getChunkManager().applyViewDistance(2);
        p.stopRiding();
        p.closeHandledScreen();
        // A landing on the barrier would cancel active creative flight on the client.
        double y = p.getAbilities().flying ? LIMBO_Y + 2 : LIMBO_Y;
        p.teleport(limbo, LIMBO_X, y, LIMBO_Z, p.getYaw(), p.getPitch());
        p.setVelocity(Vec3d.ZERO);
        p.fallDistance = 0;
    }

    /** A matching native reconnect belongs to the active journal before it can enter a draining world. */
    boolean holdRebaseJoin(ServerPlayerEntity player) {
        for (Job job : jobs.values()) for (PlayerReturn row : job.journal.players()) {
            if (row.uuid().equals(player.getUuid())) {
                park(player, server.getWorld(LIMBO));
                return true;
            }
        }
        for (Job job : interrupted.values()) for (PlayerReturn row : job.journal.players()) {
            if (row.uuid().equals(player.getUuid())) {
                park(player, server.getWorld(LIMBO));
                return true;
            }
        }
        return false;
    }

    private void restorePlayers(Job job, boolean committed) throws IOException {
        var offline = new ArrayList<PlayerReturn>();
        var frame = job.frame.state();
        for (PlayerReturn r : job.journal.players()) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(r.uuid());
            if (p == null) {
                offline.add(resolveReturn(job.dir, frame, r, committed));
                continue;
            }
            var exact = exactReturn(job.dir, frame, r, committed);
            boolean firstPlacement = job.placed.get(r.uuid()) != p;
            if (firstPlacement || p.getServerWorld() != job.world) {
                place(p, job.world, r, frame, exact, frame.project(exact));
                if (committed && firstPlacement)
                    shiftPlayerMeta(p, job.world, job.dxBlocks, job.dzBlocks, job.dyPhysical);
                job.placed.put(r.uuid(), p);
            }
            TeleportService.persistPlayer(p, exact);
        }
        if (!offline.isEmpty()) PlayerReturns.load(job.dir).putAll(offline);
    }

    private static void place(ServerPlayerEntity p, ServerWorld world, PlayerReturn r, FrameState frame,
                              GameplayPosition exact, PhysicalPosition at) {
        p.teleport(world, at.x(), at.y(), at.z(), r.yaw(), r.pitch());
        PlayerPositionAuthority.bind(p, frame, exact);
        p.setVelocity(r.velocity()[0], r.velocity()[1], r.velocity()[2]);
        p.velocityModified = true;
        p.fallDistance = r.fallDistance();
    }

    private static boolean hasJournal(Path dir) {
        return Files.exists(dir.resolve(RebaseJournal.FILE));
    }

    private static GameplayPosition exactReturn(Path dir, FrameState frame, PlayerReturn row, boolean committed) throws IOException {
        return row.exactPosition(dir).orElseGet(() -> {
            var nativePose = row.at(committed);
            return frame.capture(nativePose[0], nativePose[1], nativePose[2]);
        });
    }

    private static PlayerReturn resolveReturn(Path dir, FrameState frame, PlayerReturn row, boolean committed) throws IOException {
        var resolved = row.resolved(committed);
        return row.exactAddress() == null ? resolved.withExactPosition(dir, exactReturn(dir, frame, row, committed)) : resolved;
    }

    private static void reclaimUnownedPositions(Path dir, List<PlayerReturn> rows) {
        try {
            if (rows.stream().noneMatch(PlayerReturn::hasPagedPosition) || hasJournal(dir) || !AtomicFiles.fsyncDir(dir)) return;
            var mailbox = PlayerReturns.load(dir);
            for (PlayerReturn row : rows) {
                var retained = mailbox.get(row.uuid());
                if (retained.isEmpty() || !Objects.equals(row.exactAddress(), retained.get().exactAddress()))
                    row.discardExactPosition(dir);
            }
        } catch (IOException | IllegalArgumentException cleanupFailure) {
            Unbound.LOGGER.warn("UNBOUND: could not reclaim retired player return pages", cleanupFailure);
        }
    }

    /** Spawn point and last death position are physical block positions in the rebased dimension. */
    private static void shiftPlayerMeta(ServerPlayerEntity p, ServerWorld world, int dx, int dz, int dy) {
        BlockPos spawn = p.getSpawnPointPosition();
        if (spawn != null && world.getRegistryKey().equals(p.getSpawnPointDimension())) {
            GameplayAnchors.projectedSpawn(p, world.getRegistryKey(), spawn.add(-dx, dy, -dz));
        }
        p.getLastDeathPos().ifPresent(g -> {
            if (g.getDimension().equals(world.getRegistryKey())) p.setLastDeathPos(Optional.of(net.minecraft.util.math.GlobalPos.create(g.getDimension(), g.getPos().add(-dx, dy, -dz))));
        });
    }

    private void restoreForced(Job job, List<Long> chunks) {
        for (long l : job.world.getForcedChunks().toLongArray()) job.world.setChunkForced(ChunkPos.getPackedX(l), ChunkPos.getPackedZ(l), false);
        for (long l : chunks) job.world.setChunkForced(ChunkPos.getPackedX(l), ChunkPos.getPackedZ(l), true);
    }

    // ------------------------------------------------------------------ automatic trigger

    private void autoTrigger(ServerWorld world) {
        if (!autoEnabled || !isUnbound(world) || world.getPlayers().isEmpty()) return;
        LiveFrame frame = frameOf(world);
        if (frame == null) return;
        RebasePolicy policy = policies.computeIfAbsent(world.getRegistryKey(), k -> new RebasePolicy(RebasePolicy.DEFAULT_THRESHOLD));
        for (ServerPlayerEntity p : world.getPlayers()) {
            int sx = 0, sz = 0, sy = 0;
            var plan = policy.plan(frame.state().origin(), new PhysicalPosition(p.getX(), p.getY(), p.getZ()));
            if (plan.isPresent()) { sx = plan.get().deltaX() / LogicalAxis.SECTOR_BLOCKS; sz = plan.get().deltaZ() / LogicalAxis.SECTOR_BLOCKS; }
            if (Math.abs(p.getY()) >= FrameConstants.Y_REBASE_THRESHOLD_BLOCKS) sy = (int) Math.round(p.getY() / FrameConstants.Y_SECTOR_BLOCKS);
            if (sx != 0 || sz != 0 || sy != 0) {
                request(world, sx, sz, sy).thenAccept(r -> {
                    if (!r.ok()) Unbound.LOGGER.warn("UNBOUND: automatic rebase refused: {}", r.message());
                });
                return;
            }
        }
    }

    // ------------------------------------------------------------------ restart recovery (world level)

    /**
     * Finish what a previous process left half done. Runs when the world loads, before its first tick: forced chunks are set to the
     * surviving frame's list and each parked player gets a {@link PlayerReturns} entry applied at login.
     */
    public static void recoverWorld(MinecraftServer server, ServerWorld world) {
        if (!isUnbound(world)) return;
        Path dir = dimensionDir(server, world.getRegistryKey());
        try {
            Optional<RebaseJournal> journal = RebaseJournal.read(dir);
            if (journal.isEmpty()) return;
            RebaseJournal j = journal.get();
            LiveFrame frame = FrameRegistry.existing(dir);
            boolean committed = RebaseRecovery.committed(j, frame.state());
            PlayerReturns returns = PlayerReturns.load(dir);
            // Promote old records while the two physical poses still have their owning frames.
            var resolved = new ArrayList<PlayerReturn>();
            for (PlayerReturn row : j.players()) resolved.add(resolveReturn(dir, frame.state(), row, committed));
            returns.putAll(resolved);
            for (long l : world.getForcedChunks().toLongArray()) world.setChunkForced(ChunkPos.getPackedX(l), ChunkPos.getPackedZ(l), false);
            for (long l : committed ? j.forcedTo() : j.forcedFrom()) world.setChunkForced(ChunkPos.getPackedX(l), ChunkPos.getPackedZ(l), true);
            RebaseJournal.delete(dir);
            Unbound.LOGGER.warn("UNBOUND recovery: finished interrupted rebase {} on the {} frame; {} player(s) will be returned at login",
                    j.id(), committed ? "NEW" : "OLD", j.players().size());
        } catch (IOException e) {
            throw new IllegalStateException("UNBOUND recovery failed for " + dir, e);
        }
    }

    /** Put a player back where an interrupted rebase parked them; false if there is nothing to return. */
    public static boolean applyReturn(MinecraftServer server, ServerPlayerEntity player) {
        return of(server).returnFromMailbox(player);
    }

    void retryReturns() {
        if (server.getTicks() % 20 != 0) return;
        for (Job job : List.copyOf(interrupted.values())) {
            try {
                finishRecovery(job, job.interruptedBy);
            } catch (IOException | RuntimeException unavailable) {
                deferRecovery(job, job.interruptedBy);
            }
        }
        for (ServerPlayerEntity player : List.copyOf(awaitingReturn.values())) {
            if (server.getPlayerManager().getPlayer(player.getUuid()) == player) returnFromMailbox(player);
            else awaitingReturn.remove(player.getUuid(), player);
        }
    }

    /** A return already claimed by the server may not be displaced by a new travel. */
    public boolean ownsReturn(ServerPlayerEntity player) {
        return awaitingReturn.containsKey(player.getUuid()) || preparingReturn.contains(player.getUuid());
    }

    private boolean returnFromMailbox(ServerPlayerEntity player) {
        UUID uuid = player.getUuid();
        if (preparingReturn.contains(uuid) || holdRebaseJoin(player)) return true;
        for (ServerWorld world : server.getWorlds()) {
            if (!isUnbound(world)) continue;
            Path dir = dimensionDir(server, world.getRegistryKey());
            boolean claimed = false;
            try {
                PlayerReturns returns = PlayerReturns.load(dir);
                var entry = returns.get(uuid);
                if (entry.isEmpty()) continue;
                claimed = true;
                awaitingReturn.put(uuid, player);
                if (busy(world)) {
                    park(player, server.getWorld(LIMBO));
                    return true;
                }
                var row = entry.get();
                var frame = frameOf(world).state();
                var exact = exactReturn(dir, frame, row, true);
                var target = projectReturn(world, frame, exact);
                if (target == null) {
                    prepareReturn(player, world, exact);
                    return true;
                }
                place(player, world, row, frame, exact, target);
                TeleportService.persistPlayer(player, exact);
                returns.acknowledge(uuid);
                awaitingReturn.remove(uuid);
                reclaimUnownedPositions(dir, List.of(row));
                Unbound.LOGGER.info("UNBOUND recovery: returned {} to {}", player.getName().getString(), target);
                return true;
            } catch (IOException | RuntimeException failure) {
                Unbound.LOGGER.error("UNBOUND: could not complete player return in " + dir, failure);
                if (claimed || player.getServerWorld().getRegistryKey().equals(LIMBO)) {
                    awaitingReturn.put(uuid, player);
                    park(player, server.getWorld(LIMBO));
                    return true;
                }
            }
        }
        awaitingReturn.remove(uuid, player);
        return false;
    }

    private static PhysicalPosition projectReturn(ServerWorld world, FrameState frame, GameplayPosition exact) {
        try {
            var target = frame.project(exact);
            return target.y() >= world.getBottomY() && target.y() < world.getTopY() ? target : null;
        } catch (IllegalArgumentException outside) {
            return null;
        }
    }

    private void prepareReturn(ServerPlayerEntity player, ServerWorld world, GameplayPosition exact) {
        UUID uuid = player.getUuid();
        park(player, server.getWorld(LIMBO));
        if (!world.getPlayers().isEmpty() || !world.getForcedChunks().isEmpty()) return;
        if (!preparingReturn.add(uuid)) return;
        TeleportService.prepareWindow(world, exact).whenCompleteAsync((result, failure) -> {
            preparingReturn.remove(uuid);
            if (failure == null && result.ok() && awaitingReturn.get(uuid) == player
                    && server.getPlayerManager().getPlayer(uuid) == player) returnFromMailbox(player);
        }, server);
    }

}
