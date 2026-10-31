package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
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
