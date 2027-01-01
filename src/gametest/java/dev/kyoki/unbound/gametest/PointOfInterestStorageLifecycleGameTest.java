package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.PortalPreload;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.WorldView;
import net.minecraft.world.poi.PointOfInterestStorage;
import net.minecraft.world.poi.PointOfInterestTypes;

/** Reuses the actual POI object and physical slot across a journaled, unoccupied remote transition. */
public final class PointOfInterestStorageLifecycleGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void portalSearchPreload(TestContext c) {
        if (skip(c, "portalSearchPreload", "single", "verify")) return;
        ServerWorld world = flat(c);
        var storage = world.getPointOfInterestStorage();
        var center = new BlockPos(-16897, 80, 22416);
        int[] loads = {0};
        WorldView observed = (WorldView) Proxy.newProxyInstance(WorldView.class.getClassLoader(),
                new Class<?>[]{WorldView.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getChunk")) loads[0]++;
                    try { return method.invoke(world, arguments); }
                    catch (InvocationTargetException failure) { throw failure.getCause(); }
                });
        // The outer timeout includes all earlier serialized GameTests. Charge
        // both requests to the same deadline once we own the fixture.
        long[] deadline = {0};
        long[] start = {0};
        boolean[] valid = {true};
        @SuppressWarnings("unchecked") CompletableFuture<Void>[] requests = new CompletableFuture[2];
        run(c, List.of(
                once(() -> {
                    deadline[0] = c.getTick() + 6000;
                    requests[0] = PortalPreload.prepare(world, center, false, () -> {
                        if (!valid[0]) throw new IllegalStateException("fixture changed frame");
                    });
                    c.assertTrue(!requests[0].isDone(), "a 289-column search cannot run inline on the portal tick");
                    valid[0] = false;
                }),
                until(() -> {
                    c.assertTrue(c.getTick() <= deadline[0], "portal preload exceeded 6000 active ticks");
                    return requests[0].isDone();
                }),
                once(() -> {
                    c.assertTrue(requests[0].isCompletedExceptionally(), "a stale portal owner cannot publish readiness");
                    storage.preloadChunks(observed, center, 0);
                    c.assertTrue(loads[0] == 1, "cancelled work must leave the center eligible for vanilla preload");
                    start[0] = c.getTick();
                    requests[1] = PortalPreload.prepare(world, center, false, () ->
                            c.assertTrue(world.getServer().isOnThread(), "portal readiness runs on the server thread"));
                }),
                until(() -> {
                    c.assertTrue(c.getTick() <= deadline[0], "portal preload exceeded 6000 active ticks");
                    return requests[1].isDone();
                }),
                once(() -> {
                    requests[1].join();
                    long elapsed = c.getTick() - start[0];
                    c.assertTrue(elapsed > 1, "a cold search must span multiple server ticks");
                    loads[0] = 0;
                    storage.preloadChunks(observed, center, 128);
                    c.assertTrue(loads[0] == 0, "the full vanilla search footprint is ready");
                    storage.preloadChunks(observed, center.add(9 * 16, 0, 0), 0);
                    c.assertTrue(loads[0] == 1, "the POI query fringe must not preload extra chunks");
                    System.out.println("UNBOUND_PORTAL_PRELOAD: acquired=" + (deadline[0] - 6000) + " ticks=" + elapsed + " synchronous misses=0 fringe=1");
                })
        ));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void poiRemoteFramePurgeClearsDerivedCaches(TestContext c) {
        if (skip(c, "poiRemoteFramePurgeClearsDerivedCaches", "single", "verify")) return;
        ServerWorld world = flat(c);
        FrameState[] original = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        PointOfInterestStorage storage = world.getPointOfInterestStorage();
        BlockPos home = new BlockPos(160, 80, 160);
        ChunkSectionPos section = ChunkSectionPos.from(home);
        int[] loads = {0};
        int[] removedDistance = {0};
        // Instrument only calls into the genuine WorldView; every requested native chunk still loads normally.
        WorldView observedWorld = (WorldView) Proxy.newProxyInstance(WorldView.class.getClassLoader(),
                new Class<?>[]{WorldView.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getChunk")) loads[0]++;
                    try { return method.invoke(world, arguments); }
                    catch (InvocationTargetException failure) { throw failure.getCause(); }
                });
        run(c, List.of(
                once(() -> {
                    original[0] = state(world);
                    c.assertTrue(world.getPlayers().isEmpty() && world.getForcedChunks().isEmpty(),
                            "remote POI regression owns an unoccupied source window");
                    c.assertTrue(storage.getType(home).isEmpty(), "the source physical slot starts without a HOME");
                    var type = world.getRegistryManager().get(RegistryKeys.POINT_OF_INTEREST_TYPE).entryOf(PointOfInterestTypes.HOME);
                    storage.add(home, type);
                    c.assertTrue(storage.getPosition(entry -> entry.matchesKey(PointOfInterestTypes.HOME),
                                    (entry, position) -> position.equals(home), home, 1).filter(home::equals).isPresent(),
                            "native HOME reservation makes the source POI occupied");
                    c.assertTrue(storage.getDistanceFromNearestOccupied(section) == 0,
                            "native village-distance propagation really records the source section");
                    // The native propagator saturates a previously visited empty section at level6;
                    // an untouched empty destination defaults to7. Capture the real remove oracle.
                    storage.remove(home);
                    c.assertTrue(storage.getType(home).isEmpty(), "native removal actually clears the oracle HOME");
                    removedDistance[0] = storage.getDistanceFromNearestOccupied(section);
                    storage.add(home, type);
                    c.assertTrue(storage.getPosition(entry -> entry.matchesKey(PointOfInterestTypes.HOME),
                                    (entry, position) -> position.equals(home), home, 1).filter(home::equals).isPresent(),
                            "reinstall the actual occupied source HOME after the native removal oracle");
                    c.assertTrue(storage.getDistanceFromNearestOccupied(section) == 0, "the restored source is occupied before travel");
                    storage.preloadChunks(observedWorld, home, 0);
                    c.assertTrue(loads[0] == 1, "native POI preload really records this physical chunk once");
                    move[0] = engine(world).requestUnoccupied(world,
                            original[0].moved(ExactInteger.of(8192), ExactInteger.of(-8192), ExactInteger.ZERO));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "journaled remote transition completes its real cache purge");
                    c.assertTrue(world.getPointOfInterestStorage() == storage,
                            "the world reuses the same native POI storage object");
                    c.assertTrue(storage.getType(home).isEmpty(),
                            "the same physical slot resolves absent POI data in the destination logical window");
                    int distance = storage.getDistanceFromNearestOccupied(section);
                    loads[0] = 0;
                    storage.preloadChunks(observedWorld, home, 0);
                    int preloadLoads = loads[0];
                    System.out.println("UNBOUND_POI_REMOTE_CACHE: distance=" + distance + " preloadLoads=" + preloadLoads);
                    c.assertTrue(distance == 7 && preloadLoads == 1,
                            "remote purge must clear village-distance and preload state: distance=" + distance
                                    + " (expected7), preloadLoads=" + preloadLoads + " (expected1)");
                    move[0] = engine(world).requestUnoccupied(world, original[0]);
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "return to the original logical POI window");
                    c.assertTrue(storage.hasTypeAt(PointOfInterestTypes.HOME, home),
                            "the real source HOME survived flush, remote transition and reload");
                    c.assertTrue(storage.getDistanceFromNearestOccupied(section) == 0,
                            "native reload reindexes the original occupied HOME");
                    storage.remove(home);
                    c.assertTrue(storage.getDistanceFromNearestOccupied(section) == removedDistance[0],
                            "post-return removal matches the fresh native propagator oracle");
                })
        ));
    }
}
