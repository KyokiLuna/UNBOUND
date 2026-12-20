package dev.kyoki.unbound.gametest;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.RebaseEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTestState;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** Shared plumbing for the rebase GameTests: the flat test dimension, mock players, and a tick-driven script runner. */
final class RebaseHarness {
    static final RegistryKey<World> FLAT = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "testflat"));

    private RebaseHarness() { }

    static String phase() { return System.getProperty("unbound.test.phase", "single"); }

    /**
     * True (and the test is completed) when this test should not run in this server lifetime. {@code phases} lists the lifetimes it belongs to
     * (empty = all). Dev convenience: -PunboundOnly=a,b restricts a run to the named tests; the gate never sets it.
     */
    static boolean skip(TestContext context, String name, String... phases) {
        String only = System.getProperty("unbound.test.only", "");
        boolean named = only.isBlank() || java.util.Arrays.asList(only.split(",")).contains(name);
        boolean inPhase = phases.length == 0 || java.util.Arrays.asList(phases).contains(phase());
        if (named && inPhase) return false;
        // Vanilla reports complete() as PASS. The runner removes these no-op entries from its evidence archive.
        System.out.println("UNBOUND_GAME_TEST_SKIPPED:" + name);
        context.complete();
        return true;
    }

    static final RegistryKey<World> TALL = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "testtall"));

    static ServerWorld tall(TestContext context) {
        ServerWorld w = context.getWorld().getServer().getWorld(TALL);
        context.assertTrue(w != null, "dimension unbound:testtall must exist (test datapack / SaveLoadingMixin)");
        return w;
    }

    static ServerWorld flat(TestContext context) {
        ServerWorld w = context.getWorld().getServer().getWorld(FLAT);
        context.assertTrue(w != null, "dimension unbound:testflat must exist (test datapack / SaveLoadingMixin)");
        calm(w.getServer());
        return w;
    }

    /** The rebase invariant is about stored state, so ambient randomness is switched off in every lifetime: no random ticks, mob spawning, fire or weather. */
    static void calm(net.minecraft.server.MinecraftServer server) {
        var rules = server.getGameRules();
        rules.get(net.minecraft.world.GameRules.RANDOM_TICK_SPEED).set(0, server);
        rules.get(net.minecraft.world.GameRules.DO_MOB_SPAWNING).set(false, server);
        rules.get(net.minecraft.world.GameRules.DO_FIRE_TICK).set(false, server);
        rules.get(net.minecraft.world.GameRules.DO_WEATHER_CYCLE).set(false, server);
        rules.get(net.minecraft.world.GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
    }

    static RebaseEngine engine(ServerWorld w) { return RebaseEngine.of(w.getServer()); }

    static LiveFrame frame(ServerWorld w) {
        LiveFrame f = engine(w).frameOf(w);
        if (f == null) throw new IllegalStateException("no frame for " + w.getRegistryKey().getValue());
        return f;
    }

    static FrameState state(ServerWorld w) { return frame(w).state(); }

    /** A connected-looking survival player standing in {@code world} at the given physical spot. */
    static ServerPlayerEntity player(MinecraftServer server, ServerWorld world, String name, double x, double y, double z) {
        return player(server, world, name, x, y, z, new ClientConnection(NetworkSide.SERVERBOUND));
    }

    static ServerPlayerEntity player(MinecraftServer server, ServerWorld world, String name,
                                     double x, double y, double z, ClientConnection connection) {
        ServerPlayerEntity p = new ServerPlayerEntity(server, world, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        server.getPlayerManager().onPlayerConnect(connection, p);
        if (!Double.isNaN(x)) p.teleport(world, x, y, z, 0f, 0f);
        return p;
    }

    /** Connect a player and leave them wherever their saved data (and any recovery) puts them. */
    static ServerPlayerEntity connect(MinecraftServer server, ServerWorld world, String name) {
        return player(server, world, name, Double.NaN, 0, 0);
    }

    static void forgetPlayer(MinecraftServer server, String name) throws java.io.IOException {
        UUID id = UUID.nameUUIDFromBytes(name.getBytes());
        java.nio.file.Path dir = server.getSavePath(net.minecraft.util.WorldSavePath.PLAYERDATA);
        java.nio.file.Files.deleteIfExists(dir.resolve(id + ".dat"));
        java.nio.file.Files.deleteIfExists(dir.resolve(id + ".dat_old"));
    }

    static void disconnect(MinecraftServer server, ServerPlayerEntity p) {
        server.getPlayerManager().remove(p);
    }

    /** One unit of a tick-driven script: return true when finished, false to be called again next tick. */
    interface Step { boolean run() throws Exception; }

    static Step once(Runnable r) { return () -> { r.run(); return true; }; }

    /** A step list that is only built when it is reached, so it can depend on what earlier steps found out. */
    static Step lazy(java.util.function.Supplier<List<Step>> build) {
        List<Step>[] inner = new List[1];
        int[] at = {0};
        return () -> {
            if (inner[0] == null) inner[0] = build.get();
            while (at[0] < inner[0].size()) {
                if (!inner[0].get(at[0]).run()) return false;
                at[0]++;
            }
            return true;
        };
    }

    static Step until(BooleanSupplier ready) { return ready::getAsBoolean; }

    static Step await(CompletableFuture<?> f) { return f::isDone; }

    // The GameTest runner starts every test at once, but they all rebase the same worlds.
    // Native completion releases admission; a slow generation step must retain exclusive ownership.
    private static final Object LOCK_GUARD = new Object();
    private static GameTestState lockOwner;
    private static long lockTouched;

    private static boolean acquire(GameTestState me) {
        synchronized (LOCK_GUARD) {
            if (lockOwner == null || lockOwner == me || lockOwner.isCompleted()) {
                lockOwner = me; lockTouched = System.nanoTime(); return true;
            }
            return false;
        }
    }

    private static void touch(GameTestState me) { synchronized (LOCK_GUARD) { if (lockOwner == me) lockTouched = System.nanoTime(); } }

    /** After a failed test: nothing may stay forced or connected, or every later test waits for a world that never empties. */
    private static void cleanup(net.minecraft.server.MinecraftServer server) {
        for (var key : java.util.List.of(FLAT, TALL)) {
            ServerWorld w = server.getWorld(key);
            if (w == null) continue;
            for (long l : w.getForcedChunks().toLongArray()) w.setChunkForced(net.minecraft.util.math.ChunkPos.getPackedX(l), net.minecraft.util.math.ChunkPos.getPackedZ(l), false);
        }
        for (ServerPlayerEntity p : new java.util.ArrayList<>(server.getPlayerManager().getPlayerList())) {
            try { disconnect(server, p); } catch (RuntimeException ignored) { }
        }
    }

    private static void release(GameTestState me) { synchronized (LOCK_GUARD) { if (lockOwner == me) lockOwner = null; } }

    private static GameTestState nativeState(TestContext context) {
        try {
            // TestContext:60 owns the state whose isCompleted():174 includes native failures/timeouts.
            var field = TestContext.class.getDeclaredField("test");
            field.setAccessible(true);
            return (GameTestState) field.get(context);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot identify the native GameTest fixture owner", failure);
        }
    }

    /** Runs the steps in order, one tick at a time per waiting step; a thrown exception fails the test, finishing completes it. */
    static void run(TestContext context, List<Step> steps) { run(context, steps, true); }

    /** {@code manual}: the automatic rebase trigger is off while this test holds the lock, so only the test's own rebases happen. */
    static void run(TestContext context, List<Step> steps, boolean manual) {
        boolean rebaseFixture = !Boolean.getBoolean("unbound.perf.nativeControl");
        boolean[] started = {false};
        List<Step> queue = new ArrayList<>(steps);
        int[] index = {0};
        Runnable[] tick = new Runnable[1];
        GameTestState me = nativeState(context);
        tick[0] = () -> {
            try {
                if (!acquire(me)) { context.runAtTick(context.getTick() + 1, () -> tick[0].run()); return; }
                if (!started[0]) { started[0] = true; if (rebaseFixture) RebaseEngine.of(context.getWorld().getServer()).setAutoEnabled(!manual); }
                touch(me);
                while (index[0] < queue.size()) {
                    // A fresh Runnable each time: the runner keys tasks by identity and drops a re-added one.
                    if (!queue.get(index[0]).run()) { context.runAtTick(context.getTick() + 1, () -> tick[0].run()); return; }
                    index[0]++;
                }
            } catch (RuntimeException e) {
                if (rebaseFixture) {
                    RebaseEngine.of(context.getWorld().getServer()).setAutoEnabled(true);
                    cleanup(context.getWorld().getServer());
                }
                release(me);
                throw e;
            } catch (Exception e) {
                if (rebaseFixture) RebaseEngine.of(context.getWorld().getServer()).setAutoEnabled(true);
                release(me);
                throw new RuntimeException(e);
            }
            if (rebaseFixture) RebaseEngine.of(context.getWorld().getServer()).setAutoEnabled(true);
            release(me);
            context.complete();
        };
        tick[0].run();
    }
}
