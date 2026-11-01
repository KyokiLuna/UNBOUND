package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FaultInjector;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;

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
        steps.add(once(() -> { FaultInjector.disarm(); disconnect(world.getServer(), p[0]); }));
        List<Step> guarded = new ArrayList<>();
        for (Step step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { FaultInjector.disarm(); throw failure; }
        });
        run(c, guarded);
    }
}
