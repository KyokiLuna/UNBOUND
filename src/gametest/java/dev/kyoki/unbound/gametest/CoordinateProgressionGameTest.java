package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

public final class CoordinateProgressionGameTest implements FabricGameTest {
    private static final int WALK_Y = 80;
    private static final int WALK_Z = 8;

    /** Explicitly enter each frame, then let native movement cross two boundaries within it. */
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "namedChartProgression", tickLimit = 12_000)
    public void logicalNamedChartWalkingProgression(TestContext c) {
        if (skip(c, "logicalNamedChartWalkingProgression", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("d35_progression"));
        var server = world.getServer();
        var manager = server.getPlayerManager();
        var rebase = engine(world);
        int threshold = FrameConstants.REBASE_THRESHOLD_BLOCKS;
        int sectorBlocks = FrameConstants.SECTOR_BLOCKS;
        var traveler = new ServerPlayerEntity[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        var beforeCrossing = new long[1];
        var joinedAt = new long[1];
        var previousDistances = new int[2];
        Runnable restore = () -> {
            rebase.setAutoEnabled(false);
            if (traveler[0] != null && manager.getPlayer(traveler[0].getUuid()) == traveler[0]) disconnect(server, traveler[0]);
            manager.setViewDistance(previousDistances[0]);
            manager.setSimulationDistance(previousDistances[1]);
        };

        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            previousDistances[0] = manager.getViewDistance();
            previousDistances[1] = manager.getSimulationDistance();
            calm(server);
            manager.setViewDistance(2);
            manager.setSimulationDistance(2);
            traveler[0] = player(server, world, "ProgressionWalk", .5, WALK_Y, WALK_Z + .5);
            traveler[0].changeGameMode(GameMode.SURVIVAL);
            traveler[0].setNoGravity(true);
            joinedAt[0] = c.getTick();
        }));
        // Native login recovery runs at end of server tick. Finish it before deliberate fixture travel.
        steps.add(until(() -> c.getTick() > joinedAt[0]));
        record Chart(String label, ExactInteger origin) { }
        for (var chart : List.of(new Chart("finite", ExactInteger.of(1L << 31)),
                new Chart("TREE(3)", ExactInteger.parse("TREE(3)")))) {
            var origin = GameplayPosition.blocks(state(world).space(), chart.origin(), ExactInteger.of(WALK_Y),
                    ExactInteger.of(WALK_Z)).offset(new PhysicalPosition(0, 0, .5));
            var selected = TeleportService.centeredFrame(origin);
            var shifted = selected.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
            var west = origin.offset(new PhysicalPosition(-.25, 0, 0));
            var east = origin.offset(new PhysicalPosition(.25, 0, 0));
            var beforeThreshold = origin.offset(new PhysicalPosition(threshold - .25, 0, 0));
            var afterThreshold = origin.offset(new PhysicalPosition(threshold + .25, 0, 0));

            steps.add(once(() -> travel[0] = TeleportService.teleport(traveler[0], origin)));
            steps.add(awaitNative(c, world, "deliberate entry into " + chart.label(), () -> travel[0].isDone()));
            steps.add(once(() -> {
                assertArrival(c, traveler[0], travel[0].join(), origin);
                c.assertTrue(state(world).equals(selected) && traveler[0].getX() == 0,
                        "the explicit fixture travel selected the frame aligned to " + chart.label());
                travel[0] = TeleportService.teleport(traveler[0], west);
            }));
            steps.add(awaitNative(c, world, "west side of " + chart.label(), () -> travel[0].isDone()));
            steps.add(once(() -> {
                assertArrival(c, traveler[0], travel[0].join(), west);
                prepareWalk(world, -1, 0);
                c.assertTrue(traveler[0].getBlockPos().getX() == -1
                        && TeleportService.position(traveler[0]).x().absoluteBlock().equals(chart.origin().subtract(ExactInteger.ONE)),
                        "the west-side foot voxel is exactly one block before the chart origin");
                walkEast(c, traveler[0], .25, east);
                c.assertTrue(state(world).equals(selected) && traveler[0].getBlockPos().getX() == 0
                        && TeleportService.position(traveler[0]).x().absoluteBlock().equals(chart.origin()),
                        "ordinary motion carries across local zero within the selected chart");
                System.out.println("UNBOUND_NATIVE_CHART_ORIGIN:" + chart.label());
                travel[0] = TeleportService.teleport(traveler[0], beforeThreshold);
            }));
            steps.add(awaitNative(c, world, "apron before the " + chart.label() + " rebase threshold", () -> travel[0].isDone()));
            steps.add(once(() -> {
                assertArrival(c, traveler[0], travel[0].join(), beforeThreshold);
                c.assertTrue(state(world).equals(selected) && traveler[0].getX() == threshold - .25,
                        "the setup stop remains inside the original frame threshold");
                prepareWalk(world, threshold - 1, threshold);
                beforeCrossing[0] = rebase.completedRebases();
                walkEast(c, traveler[0], threshold + .25, afterThreshold);
                rebase.setAutoEnabled(true);
            }));
            steps.add(awaitNative(c, world, "the automatic " + chart.label() + " rebase",
                    () -> traveler[0].getWorld() == world && !rebase.busy(world) && state(world).equals(shifted)));
            steps.add(once(() -> {
                rebase.setAutoEnabled(false);
                double shiftX = threshold + .25 - sectorBlocks;
                c.assertTrue(rebase.completedRebases() == beforeCrossing[0] + 1 && traveler[0].getX() == shiftX
                        && TeleportService.position(traveler[0]).equals(afterThreshold),
                        "the automatic horizontal rebase changes native X and retains the exact logical position");
                var next = afterThreshold.offset(new PhysicalPosition(.5, 0, 0));
                walkEast(c, traveler[0], shiftX + .5, next);
                System.out.println("UNBOUND_NATIVE_CHART_THRESHOLD:" + chart.label());
            }));
        }
        steps.add(once(restore));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    private static void assertArrival(TestContext c, ServerPlayerEntity player, TeleportService.Result result,
                                      GameplayPosition expected) {
        c.assertTrue(result.ok() && TeleportService.position(player).equals(expected),
                "fixture setup selects the exact address " + expected.displayX() + ". " + result.message());
    }

    private static void prepareWalk(ServerWorld world, int westX, int eastX) {
        for (int x : new int[]{westX, eastX}) {
            var floor = new BlockPos(x, WALK_Y - 1, WALK_Z);
            world.setBlockState(floor, Blocks.STONE.getDefaultState());
            world.setBlockState(floor.up(), Blocks.AIR.getDefaultState());
            world.setBlockState(floor.up(2), Blocks.AIR.getDefaultState());
        }
    }

    private static void walkEast(TestContext c, ServerPlayerEntity player, double nativeX, GameplayPosition expected) {
        player.move(MovementType.SELF, new Vec3d(.5, 0, 0));
        c.assertTrue(player.getX() == nativeX && TeleportService.position(player).equals(expected),
                "native movement reaches the exact half-block successor " + expected.displayX());
    }

    private static Step awaitNative(TestContext c, ServerWorld world, String stage, BooleanSupplier complete) {
        int[] ticks = {0};
        return () -> {
            if (complete.getAsBoolean()) return true;
            c.assertTrue(++ticks[0] < 1800, "timed out waiting for " + stage);
            DimensionTicketProbe.pumpNativeTick(world, complete);
            return complete.getAsBoolean();
        };
    }
}
