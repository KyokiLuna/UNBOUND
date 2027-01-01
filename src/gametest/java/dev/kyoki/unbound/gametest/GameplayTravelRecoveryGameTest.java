package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FaultInjector;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PlayerReturns;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.frame.RebaseJournal;
import dev.kyoki.unbound.gameplay.EntityTransit;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.entity.EntityTrackingStatus;
import net.minecraft.world.storage.ChunkDataList;

/** Injected native transaction/save failures preserve durable exact travel intent until a real player save is verified. */
public class GameplayTravelRecoveryGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void nearbyTravelSavesOnlyPlayerSnapshot(TestContext c) {
        if (skip(c, "nearbyTravelSavesOnlyPlayerSnapshot", "single", "verify")) return;
        ServerWorld world = flat(c);
        ServerPlayerEntity[] connected = new ServerPlayerEntity[1];
        run(c, List.of(once(() -> {
            connected[0] = player(world.getServer(), world, "travel-save-scope", 4, 80, 4);
            connected[0].setNoGravity(true);
            var unrelated = new net.minecraft.world.PersistentState() {
                @Override public net.minecraft.nbt.NbtCompound writeNbt(net.minecraft.nbt.NbtCompound nbt) { return nbt; }
            };
            unrelated.markDirty();
            world.getPersistentStateManager().set("unbound_travel_save_scope_fixture", unrelated);
            try {
                c.assertTrue(!world.savingDisabled, "native world saving is enabled for the control");
                var target = TeleportService.position(connected[0]).offset(new dev.kyoki.unbound.spatial.PhysicalPosition(1, 0, 0));
                var travel = TeleportService.teleport(connected[0], target);
                c.assertTrue(travel.isDone() && travel.join().ok(), "nearby production travel completes without a frame transaction");
                c.assertTrue(unrelated.isDirty(), "saving the arrived player must not serialize unrelated world state");
                c.assertTrue(!TeleportService.hasPending(connected[0]), "the verified durable player snapshot clears travel intent");
                try {
                    var saved = NbtIo.readCompressed(world.getServer().getSavePath(WorldSavePath.PLAYERDATA)
                            .resolve(connected[0].getUuidAsString() + ".dat").toFile());
                    c.assertTrue(GameplayAnchors.decode(world.getServer(), saved.getCompound(GameplayAnchors.KEY)
                            .getByteArray("position")).equals(target), "the native player file contains the exact arrived address");
                } catch (java.io.IOException error) { throw new RuntimeException(error); }
            } finally {
                unrelated.setDirty(false);
                disconnect(world.getServer(), connected[0]);
            }
        })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalTravelRecoveryAtomic(TestContext c) {
        if (skip(c, "logicalTravelRecoveryAtomic", "single", "verify")) return;
        ServerWorld world = flat(c);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        GameplayPosition[] target = new GameplayPosition[1];
        CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> { p[0] = player(world.getServer(), world, "travel-recovery", 4, 80, 4); p[0].setNoGravity(true); }));
        for (int scenario = 0; scenario < 2; scenario++) {
            int fault = scenario;
            steps.add(once(() -> {
                BigInteger far = BigInteger.TEN.pow(12).multiply(BigInteger.valueOf(fault + 1));
                target[0] = GameplayPosition.blocks(state(world).space(), far.add(BigInteger.valueOf(67)), BigInteger.valueOf(80), far.negate());
                FaultInjector.arm(boundary -> {
                    if (boundary.equals("travel-placed") || (fault == 1 && (boundary.equals("forced-restored") || boundary.equals("players-restored"))))
                        throw new IllegalStateException("P5 travel recovery fixture " + boundary);
                });
                travel[0] = TeleportService.teleport(p[0], target[0]);
            }));
            steps.add(until(() -> travel[0].isDone()));
            steps.add(once(() -> {
                c.assertTrue(!travel[0].join().ok(), "injected travel/save failure remains failed evidence");
                c.assertTrue(TeleportService.hasPending(p[0]), "exact destination intent survives placement or post-commit recovery failure");
                if (p[0].getWorld() == world) c.assertTrue(TeleportService.position(p[0]).equals(target[0]), "a committed frame never reuses the source physical position");
                FaultInjector.disarm();
                c.assertTrue(TeleportService.recover(p[0]), "real travel recovery reads the retained intent");
            }));
            steps.add(until(() -> !TeleportService.hasPending(p[0])));
            steps.add(once(() -> {
                c.assertTrue(p[0].getWorld() == world && TeleportService.position(p[0]).equals(target[0]), "recovery arrives at exact logical destination");
                try {
                    var saved = NbtIo.readCompressed(world.getServer().getSavePath(WorldSavePath.PLAYERDATA).resolve(p[0].getUuidAsString() + ".dat").toFile());
                    c.assertTrue(GameplayAnchors.decode(saved.getCompound(GameplayAnchors.KEY).getByteArray("position")).equals(target[0]), "pending record is removed only after native player data contains the exact arrived position");
                } catch (java.io.IOException error) { throw new RuntimeException(error); }
            }));
        }
        // The empty-window commit can finish while the destination FULL requests are still pending.
        boolean[] leftDuringLanding = {false};
        steps.add(once(() -> {
            var far = BigInteger.TEN.pow(12).multiply(BigInteger.valueOf(3));
            target[0] = GameplayPosition.blocks(state(world).space(), far.negate(), BigInteger.valueOf(80), far)
                    .offset(new PhysicalPosition(-.25, .5, .125));
            FaultInjector.arm(boundary -> {
                if (!boundary.equals("journal-deleted")) return;
                leftDuringLanding[0] = p[0].getServerWorld().getRegistryKey().equals(RebaseEngine.LIMBO)
                        && TeleportService.hasPending(p[0]) && !travel[0].isDone();
                disconnect(world.getServer(), p[0]);
            });
            travel[0] = TeleportService.teleport(p[0], target[0]);
        }));
        steps.add(until(() -> travel[0].isDone()));
        steps.add(once(() -> {
            FaultInjector.disarm();
            c.assertTrue(leftDuringLanding[0] && !travel[0].join().ok() && TeleportService.hasPending(p[0]),
                    "disconnect during landing retains exact intent and rejects stale placement");
            p[0] = connect(world.getServer(), world, "travel-recovery");
            p[0].setNoGravity(true);
        }));
        steps.add(until(() -> !TeleportService.hasPending(p[0])));
        steps.add(once(() -> {
            c.assertTrue(p[0].getServerWorld() == world && TeleportService.position(p[0]).equals(target[0]),
                    "reconnect completes a prepared landing with the exact negative fractional target");
            disconnect(world.getServer(), p[0]);
        }));
        List<Step> guarded = new ArrayList<>();
        for (Step step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { FaultInjector.disarm(); throw failure; }
        });
        run(c, guarded);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "occupiedExactRebase", tickLimit = 12_000)
    public void logicalPlayerResidualSurvivesOccupiedRebase(TestContext c) {
        if (skip(c, "logicalPlayerResidualSurvivesOccupiedRebase", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("test_rebase_authority"));
        var server = world.getServer();
        var manager = server.getPlayerManager();
        var rebase = engine(world);
        var dimensionDir = RebaseEngine.dimensionDir(server, world.getRegistryKey());
        var oldFrame = FrameState.zero(state(world).space());
        var newFrame = oldFrame.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        // An empty frame selection changes no distant cells. Its origin is beyond native projection of the saved return.
        var awayFrame = newFrame.moved(ExactInteger.of(256), ExactInteger.ZERO, ExactInteger.ZERO);
        int threshold = FrameConstants.REBASE_THRESHOLD_BLOCKS;
        var wholeX = ExactInteger.of(threshold - 1);
        var base = GameplayPosition.blocks(oldFrame.space(), wholeX, ExactInteger.of(80), ExactInteger.of(8));
        var exactX = LogicalAxis.ofBlock(wholeX,
                ExactDecimal.parse("0.75000000000000011102230246251565404236316680908203125"));
        var start = new GameplayPosition(base.space(), exactX, base.y(), base.z()).offset(new PhysicalPosition(0, 0, .5));
        var crossed = start.offset(new PhysicalPosition(.5, 0, 0));
        var player = new ServerPlayerEntity[1];
        var playerId = new UUID[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] setup = new CompletableFuture[1];
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] rebaseResult = new CompletableFuture[1];
        String playerName = "RebaseResidual";
        int[] previousDistances = new int[2];
        boolean[] rolledBackFromPark = {false};
        boolean[] loggedOutWhileParked = {false};
        var entities = ((ServerEntityAccess)world).unbound$entityManager();
        var staleColumn = new ChunkPos(-153, 171);
        var stranded = new ArmorStandEntity[1];
        @SuppressWarnings("unchecked") var entityStorage = ((EntityTransit.Storage<Entity>)(Object)entities).unbound$transitStorage();
        var shiftedColumn = new ChunkPos(staleColumn.x - FrameConstants.SECTOR_CHUNKS, staleColumn.z);
        @SuppressWarnings("unchecked") CompletableFuture<ChunkDataList<Entity>>[] read = new CompletableFuture[1];
        boolean[] interruptedAfterCommit = {false};
        boolean[] joinedWhileParked = {false};
        long[] connectedAt = {0};
        Runnable restore = () -> {
            FaultInjector.disarm();
            rebase.setAutoEnabled(false);
            if (player[0] != null && manager.getPlayer(player[0].getUuid()) == player[0]) disconnect(server, player[0]);
            manager.setViewDistance(previousDistances[0]);
            manager.setSimulationDistance(previousDistances[1]);
        };
        List<Step> steps = List.of(
                once(() -> {
                    previousDistances[0] = manager.getViewDistance();
                    previousDistances[1] = manager.getSimulationDistance();
                    calm(server);
                    manager.setViewDistance(2);
                    manager.setSimulationDistance(2);
                    rebaseResult[0] = rebase.requestUnoccupied(world, oldFrame);
                }),
                waitForNative(c, world, "bounded old frame selection", () -> rebaseResult[0].isDone()),
                once(() -> {
                    var result = rebaseResult[0].join();
                    c.assertTrue(result.ok() && state(world).equals(oldFrame),
                            "select the old frame: " + result.message() + " (actual " + state(world) + ")");
                    player[0] = player(server, world, playerName, threshold - .25, 80, 8.5);
                    playerId[0] = player[0].getUuid();
                    player[0].changeGameMode(GameMode.SURVIVAL);
                    player[0].setNoGravity(true);
                    connectedAt[0] = c.getTick();
                }),
                // Let the deferred native JOIN handler finish before creating this session's exact travel save.
                until(() -> c.getTick() > connectedAt[0]),
                once(() -> setup[0] = TeleportService.teleport(player[0], start)),
                waitForNative(c, world, "exact placement", () -> setup[0].isDone()),
                once(() -> {
                    var result = setup[0].join();
                    c.assertTrue(result.ok(), "ordinary exact placement in the selected frame: " + result.message());
                    c.assertTrue(player[0].getX() == threshold - .25 && TeleportService.position(player[0]).equals(start),
                            "the native placement rounds X while preserving the exact fraction");
                    world.getChunk((threshold - 1) >> 4, 0);
                    world.getChunk(threshold >> 4, 0);
                    moveResidualX(c, player[0], .5, threshold + .25, crossed);
                    FaultInjector.arm(boundary -> {
                        if (!boundary.equals("players-parked")) return;
                        checkOccupiedJournal(c, world, player[0], oldFrame, newFrame, crossed);
                        rolledBackFromPark[0] = true;
                        throw new IllegalStateException("D35 occupied rebase fixture before the frame commit");
                    });
                    rebaseResult[0] = rebase.request(world, 1, 0, 0);
                }),
                waitForNative(c, world, "old frame rollback", () -> rebaseResult[0].isDone()),
                once(() -> {
                    FaultInjector.disarm();
                    c.assertTrue(rolledBackFromPark[0] && !rebaseResult[0].join().ok() && state(world).equals(oldFrame),
                            "a native occupied rebase rolls back to its old frame after parking the player");
                    c.assertTrue(player[0].getWorld() == world && TeleportService.position(player[0]).equals(crossed),
                            "old-frame rollback restores the original connected player with the exact moved position");
                    moveResidualX(c, player[0], -.5, threshold - .25, start);
                    FaultInjector.arm(boundary -> {
                        if (boundary.equals("players-parked")) {
                            checkOccupiedJournal(c, world, player[0], oldFrame, newFrame, crossed);
                            var departed = player[0];
                            disconnect(server, departed);
                            c.assertTrue(manager.getPlayer(departed.getUuid()) == null, "native logout removes the parked player");
                            player[0] = null;
                            loggedOutWhileParked[0] = true;
                            // Replay a completed promotion delivered after demotion, far from
                            // player tickets. No holder remains to send a second demotion.
                            entities.updateTrackingStatus(staleColumn, EntityTrackingStatus.HIDDEN);
                            entities.updateTrackingStatus(staleColumn, EntityTrackingStatus.TRACKED);
                            stranded[0] = new ArmorStandEntity(world, staleColumn.getStartX() + .5,
                                    80, staleColumn.getStartZ() + .5);
                            c.assertTrue(entities.addEntity(stranded[0])
                                    && entities.getLookup().get(stranded[0].getUuid()) == stranded[0],
                                    "late tracking exposes a real entity during occupied drain");
                        } else if (boundary.equals("drained")) {
                            c.assertTrue(state(world).equals(oldFrame) && !entities.has(stranded[0].getUuid())
                                    && stranded[0].getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK,
                                    "the native manager saves and unloads the stranded member before commit");
                            System.out.println("UNBOUND_PARKED_TRACKING: late promotion drained under the old frame");
                        } else if (boundary.equals("committed")) {
                            c.assertTrue(loggedOutWhileParked[0] && state(world).equals(newFrame),
                                    "the actual automatic rebase committed the new journal frame after logout");
                            interruptedAfterCommit[0] = true;
                            throw new IllegalStateException("D35 occupied rebase fixture after the frame commit");
                        }
                    });
                    moveResidualX(c, player[0], .5, threshold + .25, crossed);
                    rebase.setAutoEnabled(true);
                }),
                waitForNative(c, world, "automatic frame commit and recovery",
                        () -> loggedOutWhileParked[0] && !rebase.busy(world)),
                () -> {
                    FaultInjector.disarm();
                    rebase.setAutoEnabled(false);
                    c.assertTrue(interruptedAfterCommit[0] && state(world).equals(newFrame) && world.getPlayers().isEmpty(),
                            "new-frame roll-forward finishes without the disconnected player");
                    c.assertTrue(RebaseJournal.read(dimensionDir).isEmpty(),
                            "the completed rebase no longer has a journal");
                    var queued = PlayerReturns.load(dimensionDir).get(playerId[0]).orElseThrow();
                    c.assertTrue(queued.exactPosition(dimensionDir).orElseThrow().equals(crossed),
                            "the offline return retains its exact position after the active journal is removed");
                    read[0] = entityStorage.readChunkData(shiftedColumn);
                    return true;
                },
                waitForNative(c, world, "old-frame entity read in the new frame", () -> read[0].isDone()),
                once(() -> {
                    var matches = read[0].join().stream().filter(e -> e.getUuid().equals(stranded[0].getUuid())).toList();
                    c.assertTrue(matches.size() == 1 && matches.get(0) instanceof ArmorStandEntity
                            && matches.get(0).getX() == shiftedColumn.getStartX() + .5 && matches.get(0).getY() == 80
                            && matches.get(0).getZ() == shiftedColumn.getStartZ() + .5,
                            "the parked member survives the committed frame change at its exact position");
                    System.out.println("UNBOUND_PARKED_TRACKING: saved UUID and shifted position verified");
                    rebaseResult[0] = rebase.requestUnoccupied(world, awayFrame);
                }),
                waitForNative(c, world, "a later empty frame selection", () -> rebaseResult[0].isDone()),
                once(() -> {
                    c.assertTrue(rebaseResult[0].join().ok() && state(world).equals(awayFrame) && world.getPlayers().isEmpty(),
                            "a later frame commits while the traveler is still offline");
                    try {
                        awayFrame.project(crossed);
                        c.assertTrue(false, "the later frame must require asynchronous window preparation for this return");
                    } catch (IllegalArgumentException outside) {
                        // The exact return is outside this frame's native envelope.
                    }
                    player[0] = connect(server, world, playerName);
                    joinedWhileParked[0] = player[0].getWorld().getRegistryKey().equals(RebaseEngine.LIMBO);
                    connectedAt[0] = c.getTick();
                }),
                waitForNative(c, world, "native login returns the parked player",
                        () -> c.getTick() > connectedAt[0] && player[0].getWorld() == world && !rebase.busy(world)),
                () -> {
                    double shifted = threshold + .25 - FrameConstants.SECTOR_BLOCKS;
                    c.assertTrue(joinedWhileParked[0] && player[0].getUuid().equals(playerId[0]) && state(world).equals(newFrame)
                            && player[0].getX() == shifted && TeleportService.position(player[0]).equals(crossed),
                            "native login reselects the correct frame and returns the same UUID at its exact logical address");
                    var saveFile = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(playerId[0] + ".dat").toFile();
                    var saved = NbtIo.readCompressed(saveFile).getCompound(GameplayAnchors.KEY);
                    c.assertTrue(GameplayAnchors.decode(server, saved.getByteArray("position")).equals(crossed)
                            && PlayerReturns.load(dimensionDir).get(playerId[0]).isEmpty(),
                            "the exact logged-in position is durable before the queued return is acknowledged");
                    moveResidualX(c, player[0], .5, shifted + .5, crossed.offset(new PhysicalPosition(.5, 0, 0)));
                    System.out.println("UNBOUND_NATIVE_REBASE_RESIDUAL: old rollback, automatic commit, parked logout and exact remote rejoin");
                    restore.run();
                    return true;
                });
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    private static void checkOccupiedJournal(TestContext c, ServerWorld world, ServerPlayerEntity player,
                                             FrameState oldFrame, FrameState newFrame, GameplayPosition expected) {
        try {
            var dimensionDir = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey());
            var journal = RebaseJournal.read(dimensionDir).orElseThrow();
            c.assertTrue(journal.from().equals(oldFrame) && journal.to().equals(newFrame)
                    && state(world).equals(oldFrame), "the durable journal belongs to the occupied transition");
            c.assertTrue(journal.players().size() == 1 && player.getWorld().getRegistryKey().equals(RebaseEngine.LIMBO),
                    "the occupied rebase has one genuinely parked player");
            var row = journal.players().get(0);
            c.assertTrue(row.uuid().equals(player.getUuid()) && row.exactPosition(dimensionDir).orElseThrow().equals(expected),
                    "the actual active journal persists the moved exact position, including its sub-ULP residual");
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read the actual occupied rebase journal", failure);
        }
    }

    private static void moveResidualX(TestContext c, ServerPlayerEntity player, double dx, double nativeX,
                                      GameplayPosition exact) {
        player.move(MovementType.SELF, new Vec3d(dx, 0, 0));
        c.assertTrue(player.getX() == nativeX && TeleportService.position(player).equals(exact),
                "accepted native X movement preserves the exact residual across ordinary movement: " + exact.displayX());
    }

    private static Step waitForNative(TestContext c, ServerWorld world, String stage, BooleanSupplier complete) {
        int[] ticks = {0};
        return () -> {
            if (complete.getAsBoolean()) return true;
            c.assertTrue(++ticks[0] < 1800, "timed out waiting for " + stage);
            DimensionTicketProbe.pumpNativeTick(world, complete);
            return complete.getAsBoolean();
        };
    }
}
