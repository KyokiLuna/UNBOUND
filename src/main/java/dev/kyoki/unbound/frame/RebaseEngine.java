package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.RebasePolicy;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.IOException;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final Map<RegistryKey<World>, RebasePolicy> policies = new HashMap<>();
    private final Map<RegistryKey<World>, Path> framePaths = new java.util.concurrent.ConcurrentHashMap<>();
    private long rebases;
    private boolean autoEnabled = true;

    private RebaseEngine(MinecraftServer server) { this.server = server; }

    public long completedRebases() { return rebases; }

    /** The automatic trigger (threshold and vertical window) is on by default. Scripted tests switch it off so that only their own rebases happen. */
    public void setAutoEnabled(boolean enabled) { this.autoEnabled = enabled; }
    public boolean busy(ServerWorld world) { return jobs.containsKey(world.getRegistryKey()); }
    public boolean anyBusy() { return !jobs.isEmpty(); }

    private enum Step { PARKED, DRAINED, FLUSHED, COMMITTED, PURGED, FORCED, RESTORED }

    private static final class Job {
        final ServerWorld world;
        final Path dir;
        final LiveFrame frame;
        final RebaseJournal journal;
        final int dxBlocks, dzBlocks, dyPhysical;
        final CompletableFuture<Result> done = new CompletableFuture<>();
        final List<UUID> parked = new ArrayList<>();
        Step reached = null;
        int ticks, quiet;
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

    public static boolean isUnbound(RegistryKey<World> key) { return key.getValue().getNamespace().equals("unbound"); }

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
            if (!isUnbound(world.getRegistryKey())) return fail(none, "not an UNBOUND dimension: " + world.getRegistryKey().getValue());
            if (sectorsX == 0 && sectorsZ == 0 && slabs == 0) return fail(none, "nothing to do");
            if (jobs.containsKey(world.getRegistryKey())) return fail(none, "a rebase is already running in this dimension");
            ServerWorld limbo = server.getWorld(LIMBO);
            if (limbo == null) return fail(none, "the limbo dimension is missing (data pack unbound_limbo:limbo not loaded)");
            Path dir = dimensionDir(server, world.getRegistryKey());
            LiveFrame frame = FrameRegistry.existing(dir);
            if (frame == null) return fail(none, "no frame is open for " + dir);
            FrameState from = frame.state();
            FrameState to = from.moved(ExactInteger.of(sectorsX), ExactInteger.of(sectorsZ), ExactInteger.of(slabs));
            int dx = Math.multiplyExact(sectorsX, LogicalAxis.SECTOR_BLOCKS), dz = Math.multiplyExact(sectorsZ, LogicalAxis.SECTOR_BLOCKS);
            int dy = Math.multiplyExact(-slabs, FrameConstants.Y_SECTOR_BLOCKS);

            List<PlayerReturn> returns = new ArrayList<>();
            for (ServerPlayerEntity p : world.getPlayers()) {
                double nx = p.getX() - dx, nz = p.getZ() - dz, ny = p.getY() + dy;
                if (Math.abs(nx) >= SAFE_HORIZONTAL || Math.abs(nz) >= SAFE_HORIZONTAL)
                    return fail(from, "that shift would put " + p.getName().getString() + " outside the vanilla coordinate envelope");
                if (dy != 0 && (ny < world.getBottomY() + 16 || ny > world.getTopY() - 16))
                    return fail(from, "that shift would put " + p.getName().getString() + " outside this dimension's vertical window");
                Vec3d v = p.getVelocity();
                returns.add(new PlayerReturn(p.getUuid(), new double[]{p.getX(), p.getY(), p.getZ()}, new double[]{nx, ny, nz}, p.getYaw(), p.getPitch(),
                        new double[]{v.x, v.y, v.z}, p.fallDistance));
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
            RebaseJournal journal = new RebaseJournal(UUID.randomUUID().toString(), from, to, returns, forcedFrom, forcedTo);
            Job job = new Job(world, dir, frame, journal, dx, dz, dy);
            return start(job, limbo);
        } catch (RuntimeException e) {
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
            if (!isUnbound(world.getRegistryKey())) return fail(null, "not an UNBOUND dimension");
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
            if (from.equals(destination)) return CompletableFuture.completedFuture(new Result(true, "already selected", from, from));
            RebaseJournal journal = new RebaseJournal(UUID.randomUUID().toString(), from, destination, List.of(), List.of(), List.of());
            return start(new Job(world, dir, frame, journal, 0, 0, 0), limbo);
        } catch (RuntimeException e) {
            return fail(from, "could not select remote window: " + e);
        }
    }

    private CompletableFuture<Result> start(Job job, ServerWorld limbo) {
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
        if (job == null) { autoTrigger(world); return; }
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
        boolean empty = w.getChunkManager().getLoadedChunkCount() == 0 && !w.iterateEntities().iterator().hasNext();
        job.quiet = empty ? job.quiet + 1 : 0;
        if (job.quiet < 2) {
            if (job.ticks % 100 == 0) Unbound.LOGGER.info("UNBOUND rebase {}: waiting for unload, {} chunk(s) loaded", job.journal.id(), w.getChunkManager().getLoadedChunkCount());
            if (timedOut) throw new IllegalStateException("the dimension did not unload within " + DRAIN_TIMEOUT_SECONDS + " seconds ("
                    + w.getChunkManager().getLoadedChunkCount() + " chunks still loaded)");
            return;
        }
        // "No chunk is loaded" is not "nothing is still being saved": an unloading chunk's save is queued behind its saving future and runs on a later tick, and
        // a save that runs after the commit would be keyed by the NEW frame (the wrong logical chunk). Vanilla's own shutdown test says whether such work remains;
        // flush every tick until it reports none.
        w.save(null, true, false);
        ((PhysicalCache) w).unbound$flushPhysical();
        if (w.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown()) {
            if (timedOut) throw new IllegalStateException("the dimension still had chunk saves pending after " + DRAIN_TIMEOUT_SECONDS + " seconds");
            return;
        }
        job.reached = Step.DRAINED;
        FaultInjector.boundary("drained");
        w.save(null, true, false);
        ((PhysicalCache) w).unbound$flushPhysical();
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

    private void finish(Job job, boolean ok, String message) {
        try {
            RebaseJournal.delete(job.dir);
        } catch (IOException e) {
            Unbound.LOGGER.error("UNBOUND: could not delete the rebase journal (recovery will find a finished rebase)", e);
        }
        jobs.remove(job.world.getRegistryKey());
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
            if (job.committed()) {
                if (job.reached == null || job.reached.ordinal() < Step.COMMITTED.ordinal()) job.reached = Step.COMMITTED;
                runAfterFlush(job);
                return;
            }
            restoreForced(job, job.journal.forcedFrom());
            restorePlayers(job, false);
            finish(job, false, "rolled back after: " + cause);
        } catch (Throwable second) {
            Unbound.LOGGER.error("UNBOUND: in-place recovery failed; the journal stays and restart recovery will finish the job", second);
            jobs.remove(job.world.getRegistryKey());
            job.done.complete(new Result(false, "failed: " + cause + " / " + second, job.journal.from(), job.frame.state()));
        }
    }

    // ------------------------------------------------------------------ steps

    private void park(Job job, ServerWorld limbo) {
        for (ServerPlayerEntity p : new ArrayList<>(job.world.getPlayers())) {
            p.stopRiding();
            p.closeHandledScreen();
            p.teleport(limbo, LIMBO_X, LIMBO_Y, LIMBO_Z, p.getYaw(), p.getPitch());
            p.setVelocity(Vec3d.ZERO);
            p.fallDistance = 0;
            job.parked.add(p.getUuid());
        }
    }

    private void restorePlayers(Job job, boolean committed) {
        for (PlayerReturn r : job.journal.players()) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(r.uuid());
            if (p == null) continue; // left while parked; their file is stamped and PlayerReturns/translation cover the next login
            place(p, job.world, r, committed, job.dxBlocks, job.dzBlocks, job.dyPhysical);
        }
    }

    static void place(ServerPlayerEntity p, ServerWorld world, PlayerReturn r, boolean committed, int dx, int dz, int dy) {
        double[] at = r.at(committed);
        p.teleport(world, at[0], at[1], at[2], r.yaw(), r.pitch());
        p.setVelocity(r.velocity()[0], r.velocity()[1], r.velocity()[2]);
        p.velocityModified = true;
        p.fallDistance = r.fallDistance();
        if (committed) shiftPlayerMeta(p, world, dx, dz, dy);
    }

    /** Spawn point and last death position are physical block positions in the rebased dimension. */
    private static void shiftPlayerMeta(ServerPlayerEntity p, ServerWorld world, int dx, int dz, int dy) {
        BlockPos spawn = p.getSpawnPointPosition();
        if (spawn != null && world.getRegistryKey().equals(p.getSpawnPointDimension())) {
            p.setSpawnPoint(world.getRegistryKey(), spawn.add(-dx, dy, -dz), p.getSpawnAngle(), p.isSpawnForced(), false);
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
        if (!autoEnabled || !isUnbound(world.getRegistryKey()) || world.getPlayers().isEmpty()) return;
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
        if (!isUnbound(world.getRegistryKey())) return;
        Path dir = dimensionDir(server, world.getRegistryKey());
        try {
            Optional<RebaseJournal> journal = RebaseJournal.read(dir);
            if (journal.isEmpty()) return;
            RebaseJournal j = journal.get();
            LiveFrame frame = FrameRegistry.existing(dir);
            boolean committed = RebaseRecovery.committed(j, frame.state());
            PlayerReturns returns = PlayerReturns.load(dir);
            // Resolve now, while the journal still says which side of the commit point we are on: the entry keeps one position.
            for (PlayerReturn r : j.players()) {
                double[] at = r.at(committed);
                returns.put(new PlayerReturn(r.uuid(), at, at, r.yaw(), r.pitch(), r.velocity(), r.fallDistance()));
            }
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
        for (ServerWorld world : server.getWorlds()) {
            if (!isUnbound(world.getRegistryKey())) continue;
            Path dir = dimensionDir(server, world.getRegistryKey());
            try {
                PlayerReturns returns = PlayerReturns.load(dir);
                Optional<PlayerReturn> r = returns.take(player.getUuid());
                if (r.isEmpty()) continue;
                place(player, world, r.get(), true, 0, 0, 0);
                Unbound.LOGGER.warn("UNBOUND recovery: returned {} to {}", player.getName().getString(), java.util.Arrays.toString(r.get().to()));
                return true;
            } catch (IOException e) {
                Unbound.LOGGER.error("UNBOUND: could not read player returns for " + dir, e);
            }
        }
        return false;
    }

}
