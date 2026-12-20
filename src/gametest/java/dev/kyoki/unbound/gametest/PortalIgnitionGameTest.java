package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.AbstractFireBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.FireBlock;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.tick.ChunkTickScheduler;

/** Exercises native item ignition and ordinary scheduled fire spread. */
public final class PortalIgnitionGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalScheduledFireSpread(TestContext c) {
        if (skip(c, "logicalScheduledFireSpread", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("d35_fire"));
        var server = world.getServer();
        var manager = world.getChunkManager();
        var center = new ChunkPos(23, -17);
        var source = new BlockPos(center.getStartX() + 8, 64, center.getStartZ() + 8);
        var fuel = source.east();
        var fireRule = world.getGameRules().get(GameRules.DO_FIRE_TICK);
        var weatherRule = world.getGameRules().get(GameRules.DO_WEATHER_CYCLE);
        var originalFire = new boolean[1];
        var originalWeather = new boolean[1];
        var forced = new boolean[1];
        var placed = new boolean[1];
        var deadline = new long[1];
        // ServerWorld.isTickingFutureReady also checks the asynchronous entity load.
        // Do not start the fire's 30–39 tick clock before the scheduler can dispatch it.
        java.util.function.BooleanSupplier tickable = () -> world.isChunkLoaded(center.toLong())
                && manager.isTickingFutureReady(center.toLong());
        Runnable restore = () -> {
            try {
                if (placed[0]) {
                    world.setBlockState(source, Blocks.AIR.getDefaultState());
                    world.setBlockState(fuel, Blocks.AIR.getDefaultState());
                    world.setBlockState(source.down(), Blocks.AIR.getDefaultState());
                    world.setBlockState(fuel.down(), Blocks.AIR.getDefaultState());
                    world.getBlockTickScheduler().clearNextTicks(BlockBox.create(source, fuel));
                }
            } finally {
                if (forced[0]) {
                    fireRule.set(originalFire[0], server);
                    weatherRule.set(originalWeather[0], server);
                    world.setChunkForced(center.x, center.z, false);
                    forced[0] = false;
                }
            }
        };
        var steps = List.of(
                once(() -> {
                    c.assertTrue(manager.getChunk(center.x, center.z, ChunkStatus.FULL, false) == null
                                    && manager.threadedAnvilChunkStorage.getNbt(center).join().isEmpty(),
                            "the fire fixture starts in a previously absent UNBOUND chunk");
                    originalFire[0] = fireRule.get();
                    originalWeather[0] = weatherRule.get();
                    forced[0] = true;
                    weatherRule.set(false, server);
                    world.setChunkForced(center.x, center.z, true);
                }),
                () -> {
                    DimensionTicketProbe.pumpNativeTick(world, tickable);
                    return tickable.getAsBoolean();
                },
                once(() -> {
                    var chunk = world.getChunk(center.x, center.z);
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn()
                                    && world.isAir(source) && world.isAir(fuel),
                            "fresh native FULL terrain and light are ready before placing the fire fixture");
                    placed[0] = true;
                    world.setBlockState(source.down(), Blocks.NETHERRACK.getDefaultState());
                    world.setBlockState(fuel.down(), Blocks.STONE.getDefaultState());
                    world.setBlockState(fuel, Blocks.RED_WOOL.getDefaultState());
                    c.assertTrue(world.getBlockState(source.down()).isIn(world.getDimension().infiniburn())
                                    && !world.hasRain(source) && !world.hasRain(fuel),
                            "the netherrack sustains regular fire and the dry fixture consumes no rain rolls");
                    world.setBlockState(source, AbstractFireBlock.getState(world, source));
                    var scheduled = ((ChunkTickScheduler<Block>) chunk.getBlockTickScheduler()).peekNextTick();
                    c.assertTrue(scheduled != null && scheduled.pos().equals(source) && scheduled.type() == Blocks.FIRE
                                    && scheduled.triggerTick() - world.getTime() >= 30
                                    && scheduled.triggerTick() - world.getTime() <= 39,
                            "adding ordinary fire queued its native first scheduled tick");
                    deadline[0] = scheduled.triggerTick();
                }),
                until(() -> world.getTime() >= deadline[0] - 1),
                once(() -> {
                    c.assertTrue(tickable.getAsBoolean() && world.getTime() == deadline[0] - 1
                                    && world.getBlockState(fuel).isOf(Blocks.RED_WOOL),
                            "the target is still intact before the source fire's deadline");
                    fireRule.set(true, server);
                    // The GameTest runs after worlds tick. This isolated dimension has no other
                    // block ticks. CheckedRandom seed 94 yields 1,0,29,2,4 for the native delay,
                    // source age, east spread, ignition and new age draws. Wool's spread chance is 60.
                    world.getRandom().setSeed(94);
                }),
                until(() -> world.getTime() >= deadline[0]),
                once(() -> {
                    var spread = world.getBlockState(fuel);
                    boolean queued = world.getBlockTickScheduler().isQueued(fuel, Blocks.FIRE);
                    c.assertTrue(tickable.getAsBoolean() && world.getTime() == deadline[0] && spread.isOf(Blocks.FIRE)
                                    && spread.get(FireBlock.AGE) == 1 && queued,
                            "expected east wool to become age-1 fire on its deadline with another tick queued: time="
                                    + world.getTime() + "/" + deadline[0] + " target=" + spread + " queued=" + queued
                                    + " tickable=" + tickable.getAsBoolean() + " fireRule=" + fireRule.get());
                    restore.run();
                }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalPortalIgnition(TestContext c) {
        if (skip(c, "logicalPortalIgnition", "single", "verify")) return;
        var server = c.getWorld().getServer();
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        CompletableFuture<TeleportService.Result>[] move = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restoreDistances = () -> {
            if (!configured[0]) return;
            server.getPlayerManager().setViewDistance(distances[0]);
            server.getPlayerManager().setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(server);
            var manager = server.getPlayerManager();
            distances[0] = manager.getViewDistance(); distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            ServerWorld world = server.getWorld(PortalTravel.OVERWORLD);
            c.assertTrue(world != null, "the production logical Overworld exists");
            player[0] = player(server, world, "PortalIgnition", 4, 160, 4);
            player[0].changeGameMode(GameMode.SURVIVAL);
            player[0].setNoGravity(true);
        }));
        BigInteger far = BigInteger.TEN.pow(12);
        for (var dimension : List.of(PortalTravel.OVERWORLD, PortalTravel.NETHER)) {
            for (boolean deep : new boolean[]{false, true}) {
                GameplayPosition address = GameplayPosition.blocks(new SpaceId(dimension.getValue().toString()),
                        far.add(BigInteger.valueOf(4096)), deep ? BigInteger.valueOf(-1_000_000) : BigInteger.valueOf(80),
                        far.negate().subtract(BigInteger.valueOf(8192)));
                steps.add(once(() -> move[0] = TeleportService.teleport(player[0], address)));
                steps.add(() -> {
                    // TestServer omits the ordinary 50ms server task window. Drive the same native
                    // work here, as the dimension baseline does, without extending rebase timeouts.
                    DimensionTicketProbe.pumpNativeTick(server.getWorld(dimension), () -> move[0].isDone());
                    return move[0].isDone();
                });
                steps.add(once(() -> {
                    c.assertTrue(move[0].join().ok(), "prepare actual far portal-ignition frame: " + dimension.getValue());
                    ServerWorld world = player[0].getServerWorld();
                    c.assertTrue(world.getRegistryKey().equals(dimension) && TeleportService.position(player[0]).equals(address),
                            "the survival player really arrived at the exact far logical address");
                    if (deep) c.assertTrue(player[0].getBlockY() < 0, "deep logical travel also exercises negative physical portal Y");
                    BlockPos corner = player[0].getBlockPos().add(4, 0, 0);
                    for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
                        for (Item item : List.of(Items.FLINT_AND_STEEL, Items.FIRE_CHARGE)) {
                            buildFrame(world, corner, axis);
                            // Side ignition cannot place ordinary fire; it must use the native portal-placement fallback.
                            ignite(c, player[0], world, corner, axis, item, item == Items.FIRE_CHARGE, true);
                        }
                    }
                    if (deep) {
                        for (int invalid = 0; invalid < 3; invalid++) {
                            Direction.Axis axis = invalid == 1 ? Direction.Axis.Z : Direction.Axis.X;
                            Direction along = along(axis);
                            buildFrame(world, corner, axis);
                            if (invalid == 0) world.setBlockState(corner.offset(along).up(4), Blocks.AIR.getDefaultState());
                            else if (invalid == 1) world.setBlockState(corner.up(2), Blocks.STONE.getDefaultState());
                            else world.setBlockState(corner.offset(along, 2).up(2), Blocks.STONE.getDefaultState());
                            ignite(c, player[0], world, corner, axis,
                                    invalid == 1 ? Items.FIRE_CHARGE : Items.FLINT_AND_STEEL, false, false);
                        }
                    }
                }));
            }
        }
        steps.add(once(() -> {
            // Exact logical allowlisting must not enable Nether portals in the logical End.
            ServerWorld end = server.getWorld(PortalTravel.END);
            c.assertTrue(end != null, "the production logical End exists");
            BlockPos corner = new BlockPos(160, 80, 160);
            for (Item item : List.of(Items.FLINT_AND_STEEL, Items.FIRE_CHARGE)) {
                player[0].teleport(end, 158.5, 81, 158.5, 0, 0);
                buildFrame(end, corner, Direction.Axis.X);
                ignite(c, player[0], end, corner, Direction.Axis.X, item, false, false);
                buildFrame(end, corner, Direction.Axis.Z);
                ignite(c, player[0], end, corner, Direction.Axis.Z, item, true, false);
            }
            // The existing native dimension identities retain their original ignition behavior.
            for (var dimension : List.of(World.OVERWORLD, World.NETHER)) {
                ServerWorld world = server.getWorld(dimension);
                c.assertTrue(world != null, "the native control dimension exists: " + dimension.getValue());
                player[0].teleport(world, 158.5, 81, 158.5, 0, 0);
                Direction.Axis axis = dimension.equals(World.OVERWORLD) ? Direction.Axis.X : Direction.Axis.Z;
                buildFrame(world, corner, axis);
                ignite(c, player[0], world, corner, axis,
                        dimension.equals(World.OVERWORLD) ? Items.FLINT_AND_STEEL : Items.FIRE_CHARGE, true, true);
            }
            disconnect(server, player[0]);
            restoreDistances.run();
        }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restoreDistances.run(); throw failure; }
        }).toList());
    }

    static Direction along(Direction.Axis axis) { return axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH; }

    static void buildFrame(ServerWorld world, BlockPos corner, Direction.Axis axis) {
        for (BlockPos pos : BlockPos.iterate(corner.add(-3, -1, -3), corner.add(5, 5, 5)))
            world.setBlockState(pos, Blocks.AIR.getDefaultState());
        Direction along = along(axis);
        for (int width = 0; width < 4; width++) for (int height = 0; height < 5; height++) {
            if (width == 0 || width == 3 || height == 0 || height == 4)
                world.setBlockState(corner.offset(along, width).up(height), Blocks.OBSIDIAN.getDefaultState());
        }
    }

    static void ignite(TestContext c, ServerPlayerEntity player, ServerWorld world, BlockPos corner,
                       Direction.Axis axis, Item item, boolean side, boolean expectPortal) {
        c.assertTrue(player.getServerWorld() == world && player.interactionManager.getGameMode() == GameMode.SURVIVAL,
                "ignition uses the actual survival player's current world");
        Direction along = along(axis);
        BlockPos clicked = side ? corner.up(2) : corner.offset(along);
        Direction face = side ? along : Direction.UP;
        BlockPos fire = clicked.offset(face);
        if (side) c.assertTrue(!Blocks.FIRE.getDefaultState().canPlaceAt(world, fire),
                "side ignition is unsupported ordinary fire and must reach the portal eligibility check");
        player.teleport(world, corner.getX() - 2.5, corner.getY() + 1, corner.getZ() - 2.5, 0, 0);
        ItemStack held = new ItemStack(item, item == Items.FIRE_CHARGE ? 3 : 1);
        player.setStackInHand(Hand.MAIN_HAND, held);
        var hit = new BlockHitResult(new Vec3d(clicked.getX() + 0.5 + face.getOffsetX() * 0.5,
                clicked.getY() + 0.5 + face.getOffsetY() * 0.5, clicked.getZ() + 0.5 + face.getOffsetZ() * 0.5), face, clicked, false);
        var result = player.interactionManager.interactBlock(player, world, held, Hand.MAIN_HAND, hit);
        boolean accepted = expectPortal || !side;
        c.assertTrue(result.isAccepted() == accepted, "native item result matches ordinary-fire/portal placement eligibility");
        c.assertTrue(item == Items.FIRE_CHARGE ? held.getCount() == (accepted ? 2 : 3) : held.getDamage() == (accepted ? 1 : 0),
                "native survival ignition consumes exactly one charge or one flint-and-steel durability");
        for (int width = 1; width <= 2; width++) for (int height = 1; height <= 3; height++) {
            var state = world.getBlockState(corner.offset(along, width).up(height));
            c.assertTrue(state.isOf(Blocks.NETHER_PORTAL) == expectPortal,
                    "every interior cell respects native frame/dimension validation: " + world.getRegistryKey().getValue() + " " + axis);
            if (expectPortal) c.assertTrue(state.get(NetherPortalBlock.AXIS) == axis, "native ignition preserves the frame's actual axis");
        }
    }
}
