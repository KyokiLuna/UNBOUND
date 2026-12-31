package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalCompasses;
import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalDirection;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Native bed binding, lodestone interaction, map colors, logical save/load and remote death/respawn across two JVMs. */
public class GameplayAnchorGameTest implements FabricGameTest {
    private static final String NAME = "logical-anchor";
    private static final BigInteger FAR = BigInteger.TEN.pow(12);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalAnchorsWrite(TestContext c) {
        if (skip(c, "logicalAnchorsWrite", "write")) return;
        ServerWorld world = flat(c);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            try { forgetPlayer(world.getServer(), NAME); } catch (java.io.IOException e) { throw new RuntimeException(e); }
            p[0] = player(world.getServer(), world, NAME, 4, 80, 4);
            // TestServer:79 defaults to creative; CompassItem:102-115 binds a newly inserted
            // copy in that mode. This survival fixture must bind the actual held single compass.
            p[0].changeGameMode(GameMode.SURVIVAL);
            p[0].setNoGravity(true);
            travel[0] = TeleportService.teleport(p[0], far(world));
        }));
        steps.add(nativeWait(world, "anchor-write-travel", () -> travel[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(travel[0].join().ok(), "far anchor frame selected through live transaction");
            BlockPos base = p[0].getBlockPos();
            for (BlockPos floor : BlockPos.iterate(base.add(-8, -1, -8), base.add(8, -1, 8))) world.setBlockState(floor, Blocks.STONE.getDefaultState());
            BlockPos foot = base.east(2), head = foot.east();
            var bed = Blocks.RED_BED.getDefaultState().with(BedBlock.FACING, Direction.EAST).with(BedBlock.PART, BedPart.FOOT);
            world.setBlockState(foot, bed);
            Blocks.RED_BED.onPlaced(world, foot, bed, p[0], new ItemStack(Items.RED_BED));
            p[0].trySleep(head);
            if (p[0].isSleeping()) p[0].wakeUp();
            c.assertTrue(GameplayAnchors.home(p[0]) != null && !GameplayAnchors.home(p[0]).forced(), "real bed interaction records a logical home");
            c.assertTrue(GameplayAnchors.home(p[0]).position().equals(expectedBed(world)), "bed identity remains exact at 10^12");
            p[0].teleport(world, base.getX(), base.getY(), base.getZ(), 0, 0);
            world.setSpawnPos(base.up(2), 13);
            c.assertTrue(GameplayAnchors.worldSpawn(world).position().equals(expectedSpawn(world)), "world spawn stored logically");
            c.assertTrue(world.getSpawnPos().equals(base.up(2)) && world.getSpawnAngle() == 13,
                    "native world spawn getters share the exact logical setter's bounded view");
            BlockPos lodestone = base.east(5);
            world.setBlockState(lodestone, Blocks.LODESTONE.getDefaultState());
            ItemStack compass = new ItemStack(Items.COMPASS);
            p[0].getInventory().setStack(0, compass);
            p[0].getInventory().selectedSlot = 0;
            var hit = new BlockHitResult(Vec3d.ofCenter(lodestone), Direction.UP, lodestone, false);
            c.assertTrue(!p[0].getAbilities().creativeMode && p[0].getMainHandStack() == compass, "survival compass fixture uses the actual held single stack");
            c.assertTrue(Items.COMPASS.useOnBlock(new ItemUsageContext(p[0], Hand.MAIN_HAND, hit)).isAccepted(), "native lodestone interaction succeeds");
            c.assertTrue(compass.hasNbt() && compass.getNbt().contains(LogicalCompasses.LODESTONE), "native compass interaction stores logical lodestone");
            c.assertTrue(GameplayAnchors.decode(compass.getNbt().getByteArray(LogicalCompasses.LODESTONE)).equals(expectedLodestone(world)), "lodestone exact address");
            p[0].getInventory().setStack(1, FilledMapItem.createMap(world, base.getX(), base.getZ(), (byte)0, true, false));
            ItemStack map = p[0].getInventory().getStack(1);
            MapState chart = FilledMapItem.getMapState(map, world);
            c.assertTrue(((LogicalMap)chart).unbound$center() != null, "native map allocation records logical chart center");
            // Three distinct heights in the captured slice. The island starts one block above the initial ceiling.
            BlockPos column = base.south(3);
            BlockPos below = base.north(4);
            world.setBlockState(below.withY(63), Blocks.AIR.getDefaultState());
            world.setBlockState(below.withY(59), Blocks.GOLD_BLOCK.getDefaultState());
            world.setBlockState(column.withY(60), Blocks.GOLD_BLOCK.getDefaultState());
            world.setBlockState(column.withY(200), Blocks.DIAMOND_BLOCK.getDefaultState());
            world.setBlockState(column.withY(201), Blocks.REDSTONE_BLOCK.getDefaultState());
            world.setBlockState(column.withY(63), Blocks.AIR.getDefaultState());
            int pixel = column.getX() - chart.centerX + 64 + (column.getZ() - chart.centerZ + 64) * 128;
            for (int i = 0; i < 16; i++) Items.FILLED_MAP.inventoryTick(map, world, p[0], 1, true);
            c.assertTrue((chart.colors[pixel] & 255) >> 2 == Blocks.DIAMOND_BLOCK.getDefaultState().getMapColor(world, column.withY(200)).id,
                    "default map includes Y 200 but excludes the island at 201");
            c.assertTrue(nonzero(chart.colors), "native map colors sample the current far logical world slice");
            int low = below.getX() - chart.centerX + 64 + (below.getZ() - chart.centerZ + 64) * 128;
            c.assertTrue((chart.colors[low] & 255) >> 2 == 0, "nothing below the map floor at 60 is visible");
            int id = FilledMapItem.getMapId(map);
            c.assertTrue(!LogicalMaps.setHeight(p[0], id, 201), "map must actually be held");
            p[0].getInventory().selectedSlot = 1;
            c.assertTrue(!LogicalMaps.setHeight(p[0], id, world.getBottomY() - 1) && !LogicalMaps.setHeight(p[0], id, world.getTopY()),
                    "reject out-of-slice requests");
            byte[] ground = chart.colors.clone();
            c.assertTrue(LogicalMaps.setHeight(p[0], id, 60), "select first eligible row");
            for (int i = 0; i < 16; i++) Items.FILLED_MAP.inventoryTick(map, world, p[0], 1, true);
            c.assertTrue((chart.colors[pixel] & 255) >> 2 == Blocks.GOLD_BLOCK.getDefaultState().getMapColor(world, column.withY(60)).id,
                    "floor at 60 is inclusive");
            c.assertTrue(LogicalMaps.setHeight(p[0], id, 201), "raise top past default");
            for (int i = 0; i < 16; i++) Items.FILLED_MAP.inventoryTick(map, world, p[0], 1, true);
            c.assertTrue((chart.colors[pixel] & 255) >> 2 == Blocks.REDSTONE_BLOCK.getDefaultState().getMapColor(world, column.withY(201)).id,
                    "higher layer shows the selected island");
            var locked = chart.copy();
            var lockedStack = FilledMapItem.createMap(world, base.getX(), base.getZ(), (byte)0, true, false);
            int lockedId = FilledMapItem.getMapId(lockedStack);
            world.putMapState(FilledMapItem.getMapName(lockedId), locked);
            p[0].getInventory().setStack(2, lockedStack);
            p[0].getInventory().selectedSlot = 2;
            c.assertTrue(locked.locked && !LogicalMaps.setHeight(p[0], lockedId, 200), "cannot change a locked chart");
            p[0].getInventory().selectedSlot = 1;
            c.assertTrue(((LogicalMap)locked).unbound$altitude().height() == 201
                    && ((LogicalMap)chart.zoomOut(1)).unbound$altitude().height() == 201, "lock and zoom keep selected ceiling");
            c.assertTrue(LogicalMaps.setHeight(p[0], id, 200) && Arrays.equals(ground, chart.colors), "restore original colors before repaint");
            c.assertTrue(LogicalMaps.setHeight(p[0], id, dev.kyoki.unbound.gameplay.MapAltitude.TRACK),
                    "enable holder tracking");
            var layer = ((LogicalMap)chart).unbound$altitude();
            c.assertTrue(layer.tracking() && layer.height() == base.getY(), "tracking starts at the holder");
            p[0].teleport(world, base.getX(), 207, base.getZ(), 0, 0);
            Items.FILLED_MAP.inventoryTick(map, world, p[0], 1, true);
            c.assertTrue(layer.height() == 207, "height follows a moving holder");
            p[0].teleport(world, base.getX(), base.getY(), base.getZ(), 0, 0);
            c.assertTrue(LogicalMaps.setHeight(p[0], id, 201) && !layer.tracking(), "manual slider ends tracking");
            c.assertTrue((chart.colors[pixel] & 255) >> 2 == Blocks.REDSTONE_BLOCK.getDefaultState().getMapColor(world, column.withY(201)).id,
                    "dynamic tracking did not overwrite the fixed island palette");
            p[0].getInventory().selectedSlot = 0;
            world.save(null, true, false);
            disconnect(world.getServer(), p[0]);
        }));
        run(c, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalAnchorsFarAway(TestContext c) {
        if (skip(c, "logicalAnchorsFarAway", "verify")) return;
        ServerWorld world = flat(c);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        GameplayPosition[] chartIdentity = new GameplayPosition[1];
        byte[][] colors = new byte[1][];
        CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        CompletableFuture<ServerPlayerEntity>[] respawn = new CompletableFuture[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            // The JOIN regression must also run when this test is selected alone. Move an
            // already-addressable login away before connecting, using the real empty-frame transaction.
            if (loginNeedsFrameSwitch(world)) travel[0] = CompletableFuture.completedFuture(new TeleportService.Result(true, "login already remote"));
            else {
                GameplayPosition saved = far(world);
                GameplayPosition away = GameplayPosition.blocks(saved.space(),
                        saved.x().absoluteBlock().add(BigInteger.valueOf(3L * FrameConstants.SECTOR_BLOCKS)),
                        saved.y().absoluteBlock(), saved.z().absoluteBlock());
                travel[0] = TeleportService.prepareWindow(world, away);
            }
        }));
        steps.add(nativeWait(world, "anchor-prepare-remote-login", () -> travel[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(travel[0].join().ok() && loginNeedsFrameSwitch(world), "login fixture starts outside the current frame's travel threshold");
            p[0] = connect(world.getServer(), world, NAME);
            p[0].setNoGravity(true);
            assertNativeMembership(c, p[0], "after native onPlayerConnect returns");
            c.assertTrue(!DimensionTicketProbe.drivesGeneration(world, p[0]),
                    "remote login must not generate terrain at the saved pose in the previous frame");
            NbtCompound pending = p[0].writeNbt(new NbtCompound()).getCompound(GameplayAnchors.KEY);
            c.assertTrue(GameplayAnchors.decode(world.getServer(), pending.getByteArray("position")).equals(far(world)),
                    "a save before login restoration must retain the exact remote address");
            // PlayerManager.remove writes the player file. Reconnect before either queued JOIN drains.
            var leaving = p[0];
            disconnect(world.getServer(), leaving);
            p[0] = connect(world.getServer(), world, NAME);
            p[0].setNoGravity(true);
            assertNativeMembership(c, p[0], "replacement before the first server tick");
            c.assertTrue(p[0] != leaving && !DimensionTicketProbe.drivesGeneration(world, leaving)
                    && !DimensionTicketProbe.drivesGeneration(world, p[0]), "stale registrations hold no player tickets");
        }));
        boolean[] parked = {false};
        steps.add(nativeWait(world, "anchor-login-restore", () -> {
            assertNativeMembership(c, p[0], "during deferred logical login");
            if (p[0].getWorld().getRegistryKey().equals(dev.kyoki.unbound.frame.RebaseEngine.LIMBO)) parked[0] = true;
            return p[0].getWorld() == world && !engine(world).busy(world) && TeleportService.position(p[0]).equals(far(world));
        }));
        steps.add(once(() -> {
            c.assertTrue(parked[0], "remote login really parks after native connection registration completes");
            c.assertTrue(DimensionTicketProbe.drivesGeneration(world, p[0]),
                    "login starts native generation after arrival in the saved frame");
            c.assertTrue(TeleportService.position(p[0]).equals(far(world)), "exact player login survives fresh JVM");
            c.assertTrue(GameplayAnchors.home(p[0]).position().equals(expectedBed(world)), "bed home survives fresh JVM");
            c.assertTrue(GameplayAnchors.worldSpawn(world).position().equals(expectedSpawn(world)), "global spawn survives fresh JVM");
            NbtCompound actualPlayerSave = p[0].writeNbt(new NbtCompound());
            ServerPlayerEntity hostPath = new ServerPlayerEntity(world.getServer(), world, new GameProfile(UUID.randomUUID(), "direct-host-load"));
            hostPath.readNbt(actualPlayerSave.copy());
            c.assertTrue(GameplayAnchors.home(hostPath).position().equals(expectedBed(world)), "integrated-host direct readNbt retains exact home");
            ItemStack compass = p[0].getInventory().getStack(0);
            c.assertTrue(GameplayAnchors.decode(compass.getNbt().getByteArray(LogicalCompasses.LODESTONE)).equals(expectedLodestone(world)), "lodestone item survives fresh JVM");
            MapState chart = FilledMapItem.getMapState(p[0].getInventory().getStack(1), world);
            c.assertTrue(((LogicalMap)chart).unbound$altitude().height() == 201, "custom map height survives fresh JVM");
            p[0].getInventory().selectedSlot = 1;
            int id = FilledMapItem.getMapId(p[0].getMainHandStack());
            c.assertTrue(LogicalMaps.setHeight(p[0], id, 200), "reopen original ground layer");
            BlockPos column = p[0].getBlockPos().south(3).withY(200);
            int pixel = column.getX() - chart.centerX + 64 + (column.getZ() - chart.centerZ + 64) * 128;
            c.assertTrue((chart.colors[pixel] & 255) >> 2 == Blocks.DIAMOND_BLOCK.getDefaultState().getMapColor(world, column).id,
                    "saved ground layer survives a restart under the island layer");
            p[0].getInventory().selectedSlot = 0;
            chartIdentity[0] = ((LogicalMap)chart).unbound$center();
            colors[0] = chart.colors.clone();
            c.assertTrue(chartIdentity[0] != null && nonzero(colors[0]), "logical chart and native colors survive fresh JVM");
            travel[0] = TeleportService.teleport(p[0], GameplayPosition.blocks(state(world).space(), BigInteger.ZERO, BigInteger.valueOf(80), BigInteger.ZERO));
        }));
        steps.add(nativeWait(world, "anchor-leave-far", () -> travel[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(travel[0].join().ok(), "leave far anchor region");
            ItemStack compass = p[0].getInventory().getStack(0);
            Items.COMPASS.inventoryTick(compass, world, p[0], 0, true);
            c.assertTrue(compass.getNbt().contains(LogicalCompasses.LODESTONE), "unloaded remote lodestone is not erased");
            ItemStack map = p[0].getInventory().getStack(1);
            MapState chart = FilledMapItem.getMapState(map, world);
            c.assertTrue(!((LogicalMap)chart).unbound$active(), "remote chart cannot sample unrelated local terrain");
            p[0].getInventory().selectedSlot = 1;
            c.assertTrue(!LogicalMaps.setHeight(p[0], FilledMapItem.getMapId(map), 205), "reject held out-of-frame chart edits");
            p[0].getInventory().selectedSlot = 0;
            Items.FILLED_MAP.inventoryTick(map, world, p[0], 1, true);
            c.assertTrue(Arrays.equals(colors[0], chart.colors) && chartIdentity[0].equals(((LogicalMap)chart).unbound$center()), "remote chart retains colors and exact logical center");
            p[0].setHealth(0);
            ServerPlayerEntity deferred = world.getServer().getPlayerManager().respawnPlayer(p[0], false);
            c.assertTrue(deferred == p[0], "native respawn waits for logical bed frame instead of guessing a physical bed");
            respawn[0] = GameplayAnchors.respawn(p[0], false);
        }));
        steps.add(respawnWait(c, world, "anchor-bed-respawn", () -> respawn[0].isDone()));
        steps.add(once(() -> {
            p[0] = respawn[0].join();
            p[0].setNoGravity(true);
            c.assertTrue(p[0].isAlive() && p[0].getWorld() == world, "native replacement player arrives alive beside logical bed");
            c.assertTrue(GameplayAnchors.home(p[0]).position().equals(expectedBed(world)), "respawn preserves logical bed identity");
            var actual = TeleportService.position(p[0]);
            c.assertTrue(actual.x().absoluteBlock().subtract(expectedBed(world).x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(3)) <= 0
                    && actual.z().absoluteBlock().subtract(expectedBed(world).z().absoluteBlock()).abs().compareTo(BigInteger.valueOf(3)) <= 0, "real native bed wake-up offset stays within three logical blocks at 10^12");
            c.assertTrue(world.getBlockState(project(world, expectedLodestone(world))).isOf(Blocks.LODESTONE), "lodestone block reloads at exact logical address");
            c.assertTrue(world.getBlockState(project(world, expectedBed(world))).isOf(Blocks.RED_BED), "bed block reloads at exact logical address");
            disconnect(world.getServer(), p[0]);
            p[0] = connect(world.getServer(), world, NAME);
            c.assertTrue(DimensionTicketProbe.drivesGeneration(world, p[0]) && TeleportService.position(p[0]).equals(actual),
                    "a matching saved frame keeps native tickets and its exact bed wake-up position");
            disconnect(world.getServer(), p[0]);
        }));
        run(c, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalRecoveryCompassAfterRemoteDeathAndRespawn(TestContext c) {
        if (skip(c, "logicalRecoveryCompassAfterRemoteDeathAndRespawn", "single", "verify")) return;
        ServerWorld world = flat(c);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        GameplayPosition[] death = new GameplayPosition[1];
        GameplayPosition[] home = new GameplayPosition[1];
        ItemStack compass = new ItemStack(Items.RECOVERY_COMPASS);
        CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        CompletableFuture<ServerPlayerEntity>[] respawn = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restore = () -> {
            if (!configured[0]) return;
            var manager = world.getServer().getPlayerManager();
            manager.setViewDistance(distances[0]); manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            var manager = world.getServer().getPlayerManager();
            distances[0] = manager.getViewDistance(); distances[1] = manager.getSimulationDistance();
            configured[0] = true; manager.setViewDistance(2); manager.setSimulationDistance(5);
            try { forgetPlayer(world.getServer(), "recovery-compass"); }
            catch (java.io.IOException error) { throw new RuntimeException(error); }
            p[0] = player(world.getServer(), world, "recovery-compass", 4, 80, 4);
            p[0].changeGameMode(GameMode.SURVIVAL); p[0].setNoGravity(true);
            BlockPos base = p[0].getBlockPos();
            world.setBlockState(base.down(), Blocks.STONE.getDefaultState());
            world.setBlockState(base, Blocks.AIR.getDefaultState());
            world.setBlockState(base.up(), Blocks.AIR.getDefaultState());
            p[0].setSpawnPoint(world.getRegistryKey(), base, 0, true, false);
            home[0] = GameplayAnchors.home(p[0]).position();
            ExactInteger huge = ExactInteger.parse("2^(10^100)");
            death[0] = GameplayPosition.blocks(state(world).space(), home[0].x().absoluteBlock().add(huge).add(ExactInteger.of(37)),
                    home[0].y().absoluteBlock(), home[0].z().absoluteBlock().subtract(huge).subtract(ExactInteger.of(19)));
            travel[0] = TeleportService.teleport(p[0], death[0]);
        }));
        steps.add(nativeWait(world, "recovery-death-frame", () -> travel[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(travel[0].join().ok() && TeleportService.position(p[0]).equals(death[0]), "real symbolic death frame is selected");
            c.assertTrue(p[0].damage(world.getDamageSources().genericKill(), 1000), "native lethal damage is accepted");
            c.assertTrue(!p[0].isAlive() && p[0].getLastDeathPos().isPresent()
                    && p[0].getLastDeathPos().get().getDimension().equals(world.getRegistryKey())
                    && p[0].getLastDeathPos().get().getPos().equals(p[0].getBlockPos()), "actual native onDeath records its physical GlobalPos");
            ServerPlayerEntity deferred = world.getServer().getPlayerManager().respawnPlayer(p[0], false);
            c.assertTrue(deferred == p[0], "native respawn defers until the remote logical home is ready");
            respawn[0] = GameplayAnchors.respawn(p[0], false);
        }));
        steps.add(respawnWait(c, world, "recovery-home-frame", () -> respawn[0].isDone()));
        steps.add(once(() -> {
            p[0] = respawn[0].join(); p[0].setNoGravity(true);
            c.assertTrue(p[0].isAlive() && p[0].getWorld() == world && GameplayAnchors.home(p[0]).position().equals(home[0]),
                    "native replacement returns alive to the original logical home");
            Items.RECOVERY_COMPASS.inventoryTick(compass, world, p[0], 0, true);
            assertRecoveryDirection(c, p[0], compass, death[0]);
            NbtCompound saved = p[0].writeNbt(new NbtCompound());
            c.assertTrue(saved.getCompound(GameplayAnchors.KEY).contains("last_death")
                    && GameplayAnchors.decode(world.getServer(), saved.getCompound(GameplayAnchors.KEY).getByteArray("last_death")).equals(death[0]),
                    "player data stores the exact symbolic death anchor independently of native packed GlobalPos");
            world.getServer().getPlayerManager().saveAllPlayerData();
            try {
                var file = world.getServer().getSavePath(net.minecraft.util.WorldSavePath.PLAYERDATA).resolve(p[0].getUuidAsString() + ".dat");
                var disk = net.minecraft.nbt.NbtIo.readCompressed(file.toFile());
                c.assertTrue(GameplayAnchors.decode(world.getServer(), disk.getCompound(GameplayAnchors.KEY).getByteArray("last_death")).equals(death[0]),
                        "native player-file publication retains exact last-death pages");
                var readback = new ServerPlayerEntity(world.getServer(), world, p[0].getGameProfile());
                readback.readNbt(disk.copy());
                var restored = readback.writeNbt(new NbtCompound());
                c.assertTrue(GameplayAnchors.decode(world.getServer(), restored.getCompound(GameplayAnchors.KEY).getByteArray("last_death")).equals(death[0]),
                        "actual native readNbt restores the exact death anchor");
            } catch (java.io.IOException error) { throw new RuntimeException(error); }
            travel[0] = TeleportService.teleport(p[0], death[0]);
        }));
        steps.add(nativeWait(world, "recovery-return-frame", () -> travel[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(travel[0].join().ok() && TeleportService.position(p[0]).equals(death[0]), "ordinary travel returns to the exact death location");
            Items.RECOVERY_COMPASS.inventoryTick(compass, world, p[0], 0, true);
            assertRecoveryDirection(c, p[0], compass, death[0]);
            ServerWorld nativeWorld = c.getWorld();
            p[0].teleport(nativeWorld, 4, 80, 4, 0, 0);
            Items.RECOVERY_COMPASS.inventoryTick(compass, nativeWorld, p[0], 0, true);
            c.assertTrue(!compass.getOrCreateNbt().contains(LogicalCompasses.DIRECTION_SPACE), "native-world use retains the original dimension-mismatch recovery behavior");
            p[0].timeUntilRegen = 0;
            c.assertTrue(p[0].damage(nativeWorld.getDamageSources().genericKill(), 1000), "native-world lethal damage remains native");
            c.assertTrue(!p[0].isAlive() && p[0].getLastDeathPos().orElseThrow().getDimension().equals(nativeWorld.getRegistryKey()), "native death retains its own native GlobalPos");
            c.assertTrue(!p[0].writeNbt(new NbtCompound()).getCompound(GameplayAnchors.KEY).contains("last_death"), "native death clears an older logical death anchor");
            disconnect(world.getServer(), p[0]); restore.run();
        }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    private static void assertRecoveryDirection(TestContext c, ServerPlayerEntity player, ItemStack compass, GameplayPosition death) {
        NbtCompound nbt = compass.getOrCreateNbt();
        c.assertTrue(nbt.contains(LogicalCompasses.DIRECTION_SPACE), "recovery compass must not point at a reused physical last-death slot after remote respawn");
        c.assertTrue(nbt.getString(LogicalCompasses.DIRECTION_SPACE).equals(death.space().value()), "recovery target retains its actual logical dimension");
        var expected = LogicalDirection.toBlockCenter(TeleportService.position(player), death);
        c.assertTrue(Double.doubleToRawLongBits(nbt.getDouble(LogicalCompasses.DIRECTION_X)) == Double.doubleToRawLongBits(expected.x())
                && Double.doubleToRawLongBits(nbt.getDouble(LogicalCompasses.DIRECTION_Z)) == Double.doubleToRawLongBits(expected.z()), "native client angle input follows the exact death anchor, both remote and nearby");
    }

    private static GameplayPosition far(ServerWorld world) { return GameplayPosition.blocks(state(world).space(), FAR.add(BigInteger.valueOf(37)), BigInteger.valueOf(64), FAR.negate().subtract(BigInteger.valueOf(19))); }
    private static GameplayPosition expectedBed(ServerWorld world) { return GameplayPosition.blocks(state(world).space(), FAR.add(BigInteger.valueOf(40)), BigInteger.valueOf(64), FAR.negate().subtract(BigInteger.valueOf(19))); }
    private static GameplayPosition expectedSpawn(ServerWorld world) { return GameplayPosition.blocks(state(world).space(), FAR.add(BigInteger.valueOf(37)), BigInteger.valueOf(66), FAR.negate().subtract(BigInteger.valueOf(19))); }
    private static GameplayPosition expectedLodestone(ServerWorld world) { return GameplayPosition.blocks(state(world).space(), FAR.add(BigInteger.valueOf(42)), BigInteger.valueOf(64), FAR.negate().subtract(BigInteger.valueOf(19))); }
    private static BlockPos project(ServerWorld world, GameplayPosition position) {
        var frame = state(world);
        var p = position.project(frame.origin().sectorX(), frame.ySector(), frame.origin().sectorZ());
        return BlockPos.ofFloored(p.x(), p.y(), p.z());
    }
    private static boolean loginNeedsFrameSwitch(ServerWorld world) {
        var frame = state(world);
        try {
            var at = far(world).project(frame.origin().sectorX(), frame.ySector(), frame.origin().sectorZ());
            return Math.abs(at.x()) >= FrameConstants.REBASE_THRESHOLD_BLOCKS || Math.abs(at.z()) >= FrameConstants.REBASE_THRESHOLD_BLOCKS
                    || Math.abs(at.y()) >= FrameConstants.Y_REBASE_THRESHOLD_BLOCKS;
        } catch (IllegalArgumentException outside) { return true; }
    }
    private static Step respawnWait(TestContext context, ServerWorld world, String name, BooleanSupplier complete) {
        Step wait = nativeWait(world, name, complete);
        return () -> {
            boolean before = complete.getAsBoolean();
            boolean ready = wait.run();
            context.assertTrue(before == ready, name + " must not replace the player inside native chunk processing");
            return ready;
        };
    }

    /** Match the ordinary server's native task window without changing production drain deadlines. */
    private static Step nativeWait(ServerWorld world, String name, BooleanSupplier complete) {
        int[] ticks = {0};
        return () -> {
            DimensionTicketProbe.pumpNativeTick(world, complete);
            if (complete.getAsBoolean()) return true;
            int tick = ++ticks[0];
            if (tick == 100 || tick == 1100) DimensionTicketProbe.capture(world, name + "-tick" + tick);
            return false;
        };
    }
    private static void assertNativeMembership(TestContext c, ServerPlayerEntity player, String stage) {
        c.assertTrue(player.getServer().getPlayerManager().getPlayer(player.getUuid()) == player, stage + ": connected player identity");
        for (ServerWorld candidate : player.getServer().getWorlds()) {
            boolean current = candidate == player.getServerWorld();
            c.assertTrue(candidate.getPlayers().contains(player) == current, stage + ": native player list in " + candidate.getRegistryKey().getValue());
            c.assertTrue((candidate.getEntity(player.getUuid()) == player) == current, stage + ": native entity lookup in " + candidate.getRegistryKey().getValue());
        }
    }
    private static boolean nonzero(byte[] colors) { for (byte color : colors) if (color != 0) return true; return false; }
}
