package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import java.math.BigDecimal;
import java.math.BigInteger;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.block.Blocks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.advancement.Advancement;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.advancement.criterion.Criterion;
import net.minecraft.advancement.criterion.TickCriterion;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerAbilitiesS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.predicate.entity.EntityPredicate;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;

/** The actual command, a connected native player, and the journaled live frame transaction. */
public class GameplayTeleportGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tpCommands", tickLimit = 12000)
    public void exactInspectionDispatch(TestContext c) {
        if (skip(c, "exactInspectionDispatch", "single", "verify")) return;
        var world = flat(c);
        var chunk = new net.minecraft.util.math.ChunkPos(0, 0);
        var ticket = net.minecraft.server.world.ChunkTicketType.<net.minecraft.util.math.ChunkPos>create(
                "unbound_inspection", java.util.Comparator.comparingLong(net.minecraft.util.math.ChunkPos::toLong));
        run(c, List.of(once(() -> world.getChunkManager().addTicket(ticket, chunk, 2, chunk)),
                until(() -> world.isChunkLoaded(chunk.toLong()) && world.shouldTick(chunk)), once(() -> {
            var server = world.getServer();
            var player = player(server, world, "inspect-probe", 4, 80, 4);
            var commands = server.getCommandManager();
            var operator = player.getCommandSource().withLevel(2);
            var original = TeleportService.position(player);
            var pos = new net.minecraft.util.math.BlockPos(5, 84, 5);
            var previous = world.getBlockState(pos);
            String tag = "inspection_" + java.util.UUID.randomUUID();
            try {
                var frame = state(world);
                var block = frame.capture(5, 84, 5);
                String place = CoordinateText.inspect(block, "setblock ~ ~ ~ minecraft:barrel[facing=east]{Lock:\"inspection\"}");
                c.assertTrue(commands.executeWithPrefix(operator.withLevel(0), place) == 0, "guest cannot place inspected block");
                c.assertTrue(commands.executeWithPrefix(operator, place.substring(0, place.length() - 1)) == 0
                        && world.getBlockState(pos) == previous, "clipped inspection has no effect");
                c.assertTrue(commands.executeWithPrefix(operator, place) == 1 && world.getBlockState(pos).isOf(Blocks.BARREL)
                        && world.getBlockState(pos).get(net.minecraft.block.BarrelBlock.FACING) == net.minecraft.util.math.Direction.EAST
                        && "inspection".equals(world.getBlockEntity(pos).createNbt().getString("Lock")),
                        "block state and NBT survive native dispatch");
                String label = "two  spaces\0line\n\u00a7a\\u0022";
                var data = new NbtCompound();
                data.putString("Lock", label);
                String labelled = CoordinateText.inspect(block, "setblock ~ ~ ~ minecraft:barrel[facing=west]" + data);
                c.assertTrue(!labelled.contains("\0") && !labelled.contains("\n") && !labelled.contains("  ")
                        && labelled.contains("\\\\u0000"), "inspection must survive clipboard and chat filtering");
                c.assertTrue(commands.executeWithPrefix(operator, labelled.replace("\\\\u0000", "\\\\u0022")) == 0
                        && "inspection".equals(world.getBlockEntity(pos).createNbt().getString("Lock")),
                        "escaped syntax cannot change an inspected block");
                c.assertTrue(commands.executeWithPrefix(operator, labelled) == 1
                        && label.equals(world.getBlockEntity(pos).createNbt().getString("Lock")),
                        "quoted block data must survive native inspection dispatch");
                var point = frame.capture(4.123456789, 81.125, 4.0625);
                String summon = CoordinateText.inspect(point, "summon minecraft:marker ~ ~ ~ {Tags:[\"" + tag + "\"]}");
                c.assertTrue(commands.executeWithPrefix(operator, summon) == 1, "summon from inspection");
                var entities = world.getEntitiesByType(net.minecraft.entity.EntityType.MARKER, e -> e.getCommandTags().contains(tag));
                c.assertTrue(entities.size() == 1, "one marker with the original data");
                var entity = entities.get(0);
                c.assertTrue(frame.capture(entity.getX(), entity.getY(), entity.getZ()).equals(point), "no rounding to two places");
                var remote = CoordinateText.parse(block.space(), "10^(10^100)", "84", "5");
                var fraction = CoordinateText.parse(block.space(), "13/3", "84", "5");
                c.assertTrue(commands.executeWithPrefix(operator, CoordinateText.inspect(remote, "setblock ~ ~ ~ air")) == 0
                        && commands.executeWithPrefix(operator, CoordinateText.inspect(fraction, "summon minecraft:marker ~ ~ ~")) == 0
                        && commands.executeWithPrefix(operator, CoordinateText.inspect(point, "setblock ~ ~ ~ air")) == 0
                        && commands.executeWithPrefix(operator, place.replace("setblock ~ ~ ~ ", "say ")) == 0,
                        "foreign windows, lost fractions, non-block positions and arbitrary commands are refused");
                c.assertTrue(original.equals(TeleportService.position(player)) && frame.equals(state(world))
                        && !TeleportService.hasPending(player), "inspection cannot move the player or frame");
            } finally {
                world.getEntitiesByType(net.minecraft.entity.EntityType.MARKER, e -> e.getCommandTags().contains(tag))
                        .forEach(net.minecraft.entity.Entity::discard);
                world.setBlockState(pos, previous);
                disconnect(server, player);
                world.getChunkManager().removeTicket(ticket, chunk, 2, chunk);
            }
        })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tpCommands", tickLimit = 12000)
    public void coordinatePasteTravel(TestContext c) {
        if (!skip(c, "coordinatePasteTravel", "single", "verify")) new CoordinatePasteReplay(c).runReplay();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tpCommands", tickLimit = 12000)
    public void coordinatePasteIsolation(TestContext c) {
        if (!skip(c, "coordinatePasteIsolation", "single", "verify")) new CoordinatePasteReplay(c).runIsolation();
    }

    private static boolean locationTick(ServerPlayerEntity player) {
        // A biome-only request can block on BIOMES without ever promoting the chunk to FULL.
        // Observe the actual location criterion independently of the installed data packs.
        var condition = TickCriterion.Conditions.createLocation(EntityPredicate.ANY);
        var probe = Advancement.Builder.create().criterion("visited", condition)
                .build(new Identifier("unbound_test", "location_" + java.util.UUID.randomUUID()));
        var tracker = player.getAdvancementTracker();
        var progress = tracker.getProgress(probe);
        var listener = new Criterion.ConditionsContainer<>(condition, probe, "visited");
        int age = player.age;
        Criteria.LOCATION.beginTrackingCondition(tracker, listener);
        try {
            player.age = 20;
            player.playerTick();
            return progress.isDone();
        } finally {
            player.age = age;
            Criteria.LOCATION.endTrackingCondition(tracker, listener);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tpVertical", tickLimit = 16000)
    public void vanillaVerticalTeleport(TestContext c) {
        if (skip(c, "vanillaVerticalTeleport", "single", "verify")) return;
        var world = tall(c);
        var server = world.getServer();
        ServerPlayerEntity[] actor = new ServerPlayerEntity[1];
        GameplayPosition[] expected = new GameplayPosition[1];
        int view = server.getPlayerManager().getViewDistance();
        int simulation = server.getPlayerManager().getSimulationDistance();
        var limbo = server.getWorld(RebaseEngine.LIMBO);
        boolean[] boundedParking = {false};
        boolean[] forcedParkingLoad = {false};
        boolean[] forcedMoveLoad = {false};
        boolean[] sampledParking = {false};
        int[] readyOnReturn = {0};
        var sourceFloor = new net.minecraft.util.math.BlockPos(4, 79, 4);
        int[] teleportId = {-1};
        List<String> transitions = new ArrayList<>();
        var connection = new ClientConnection(NetworkSide.SERVERBOUND) {
            @Override public void send(Packet<?> packet, PacketCallbacks callbacks) {
                if (packet instanceof PlayerPositionLookS2CPacket look) teleportId[0] = look.getTeleportId();
                if (packet instanceof PlayerRespawnS2CPacket respawn) {
                    transitions.add(respawn.getDimension().getValue().toString());
                    // Observe before the first player tick can force the destination to FULL.
                    // At (0.5, 0.5) the pose scan reaches both negative neighbors and the diagonal.
                    if (respawn.getDimension().equals(world.getRegistryKey()) && transitions.contains(RebaseEngine.LIMBO.getValue().toString())) {
                        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++)
                            if (world.getChunkManager().getWorldChunk(x, z) != null) readyOnReturn[0]++;
                    }
                }
                if (packet instanceof PlayerAbilitiesS2CPacket abilities)
                    transitions.add(abilities.isFlying() ? "flying" : "grounded");
            }
        };
        run(c, List.of(once(() -> {
            actor[0] = player(server, world, "tp-vertical", 4, 80, 4, connection);
            world.setBlockState(sourceFloor, Blocks.STONE.getDefaultState());
            actor[0].setOnGround(true);
            c.assertTrue(actor[0].isSupportedBy(sourceFloor), "fixture starts with a known supporting block");
            actor[0].changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            actor[0].getAbilities().flying = true;
            actor[0].sendAbilitiesUpdate();
            transitions.clear();
            // Simulate a server-wide view update before entering the transient barrier world.
            limbo.getChunkManager().applyViewDistance(12);
            expected[0] = state(world).capture(0.5, 0, 0.5).offset(
                    new dev.kyoki.unbound.spatial.PhysicalPosition(0, 60000, 0));
            var source = actor[0].getCommandSource().withLevel(2);
            int result = server.getCommandManager().executeWithPrefix(source, "/tp 0 60000 0");
            // Don't allow an unsafe pose into the next native tick or the player's saved record.
            if (actor[0].getServerWorld() == world && world.isOutOfHeightLimit(actor[0].getBlockPos())) {
                actor[0].teleport(world, 4, 80, 4, 0, 0);
                c.assertTrue(false, "native tp placed player beyond the active vertical window");
            }
            c.assertTrue(result == 1, "native tp accepts vertical travel");
            var parking = limbo.getChunkManager().threadedAnvilChunkStorage;
            var center = actor[0].getChunkPos();
            boundedParking[0] = actor[0].getServerWorld() == limbo
                    && parking.getPlayersWatchingChunk(center, false).contains(actor[0])
                    && !parking.getPlayersWatchingChunk(new net.minecraft.util.math.ChunkPos(center.x + 5, center.z), false)
                            .contains(actor[0]);
            // A native network tick can follow dispatch before the first support chunk exists.
            // Inspect only ready chunks so the observation cannot itself force a load.
            if (limbo.getChunkManager().getWorldChunk(center.x, center.z) == null) {
                actor[0].playerTick();
                forcedParkingLoad[0] = limbo.getChunkManager().getWorldChunk(center.x, center.z) != null;
                System.out.println("UNBOUND_COLD_PARKING_TICK: forced=" + forcedParkingLoad[0]);
                var p = actor[0];
                c.assertTrue(teleportId[0] >= 0, "expected a parking teleport request");
                p.networkHandler.onTeleportConfirm(new TeleportConfirmC2SPacket(teleportId[0]));
                p.networkHandler.onPlayerMove(new PlayerMoveC2SPacket.Full(
                        p.getX(), p.getY(), p.getZ(), p.getYaw(), p.getPitch(), false));
                forcedMoveLoad[0] = limbo.getChunkManager().getWorldChunk(center.x, center.z) != null;
                System.out.println("UNBOUND_COLD_PARKING_MOVE: forced=" + forcedMoveLoad[0]);
                sampledParking[0] = locationTick(p);
                System.out.println("UNBOUND_COLD_PARKING_LOCATION: sampled=" + sampledParking[0]);
            }
        }), until(() -> !engine(world).busy(world) && actor[0].getServerWorld() == world), once(() -> {
            c.assertTrue(expected[0].equals(TeleportService.position(actor[0])) && !TeleportService.hasPending(actor[0]),
                    "native block centering and exact vertical travel survive a frame change");
            actor[0].experiencePickUpDelay = 2;
            boolean oldSupport = actor[0].isSupportedBy(sourceFloor);
            int retained = 0;
            for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++)
                if (world.getChunkManager().getWorldChunk(x, z) != null) retained++;
            System.out.println("UNBOUND_RETURN_SUPPORT: stale=" + oldSupport + " retained=" + retained);
            boolean sampledDestination = locationTick(actor[0]);
            boolean resumed = actor[0].experiencePickUpDelay == 1;
            disconnect(server, actor[0]);
            limbo.getChunkManager().applyViewDistance(view);
            c.assertTrue(!forcedParkingLoad[0], "player tick forced a synchronous parking chunk load");
            c.assertTrue(!forcedMoveLoad[0], "movement packet forced a synchronous parking chunk load");
            c.assertTrue(!sampledParking[0], "location criterion ran on unavailable parking terrain");
            c.assertTrue(sampledDestination, "location criterion must run on arrival");
            c.assertTrue(resumed, "native player simulation resumes on arrival");
            c.assertTrue(readyOnReturn[0] == 4, "destination pose chunks ready before return packet: " + readyOnReturn[0] + "/4");
            c.assertTrue(!oldSupport, "destination must not inherit the source supporting block");
            c.assertTrue(retained == 4, "destination chunks still ready at first tick: " + retained + "/4");
            c.assertTrue(boundedParking[0], "parked players need the barrier without distant temporary chunks");
            c.assertTrue(server.getPlayerManager().getViewDistance() == view
                    && server.getPlayerManager().getSimulationDistance() == simulation, "parking changed global settings");
            c.assertTrue(transitions.equals(List.of(RebaseEngine.LIMBO.getValue().toString(), "flying",
                    world.getRegistryKey().getValue().toString(), "flying")),
                    "each replacement client player needs flight restored: " + transitions);
        })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tpCommands", tickLimit = 12000)
    public void teleportCommandDispatch(TestContext c) {
        if (skip(c, "teleportCommandDispatch", "single", "verify")) return;
        var world = flat(c);
        var server = world.getServer();
        // The preceding recovery case may have left a distant live frame. Enter the
        // absolute fixture through real command travel, including parking and save.
        var actor = new ServerPlayerEntity[1];
        var start = CoordinateText.parse(state(world).space(), "4", "80", "4");
        run(c, List.of(once(() -> {
            actor[0] = player(server, world, "tp-dispatch", 4, 80, 4);
            actor[0].setNoGravity(true);
            c.assertTrue(server.getCommandManager().executeWithPrefix(actor[0].getCommandSource().withLevel(2),
                    "/unbound tp 4 80 4") == 1, "absolute setup command accepted");
        }), until(() -> actor[0].getServerWorld() == world && !engine(world).busy(world)
                && !TeleportService.hasPending(actor[0])), once(() -> {
            var player = actor[0];
            try {
                c.assertTrue(start.equals(TeleportService.position(player)) && state(world).isZero(),
                        "absolute setup must complete in the exact origin frame before nearby dispatch");
                var commands = server.getCommandManager();
                var guest = player.getCommandSource().withLevel(0);
                var operator = player.getCommandSource().withLevel(2);
                var initial = TeleportService.position(player);
                c.assertTrue(commands.executeWithPrefix(guest, "/tp 2 80 2") == 0
                        && commands.executeWithPrefix(guest, "/unbound tp 2 80 2") == 0,
                        "both commands require operator permission");
                c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp 1 oops 3") == 0
                        && commands.executeWithPrefix(operator, "/tp 30000001 80 0") == 0,
                        "invalid coordinates fail dispatch");
                c.assertTrue(initial.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "invalid commands leave the connected player and recovery state untouched");
                c.assertTrue(commands.executeWithPrefix(operator, "/tp ~1.25 ~2 ~-3") == 1
                        && state(world).capture(5.25, 82, 1).equals(TeleportService.position(player)),
                        "native relative teleport preserves the fractional target");
                var fractional = state(world).capture(-0.125, 81.5, 4.25);
                c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp -0.125 81.5 4.25") == 1
                        && fractional.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "logical teleport preserves signed fractional coordinates without rounding the floor");
                c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp 2 81 \"13/3\"") == 1
                        && TeleportService.position(player).z().absoluteBlock().equals(ExactInteger.of(4))
                        && TeleportService.position(player).z().fraction().multiplySmall(3)
                                .equals(ExactDecimal.ONE)
                        && !TeleportService.hasPending(player), "logical teleport retains exact thirds");
                var beforeInvalid = TeleportService.position(player);
                c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp 1 81 \"2/0\"") == 0
                        && commands.executeWithPrefix(operator, "/unbound tp \"-0.12…\" 81 3") == 0
                        && beforeInvalid.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "malformed fractions and display previews must leave player authority unchanged");
                String copy = CoordinateText.command(beforeInvalid);
                String axisCopy = "/unbound tp 2 81 " + CoordinateText.quotedAxis(fractional, 2);
                c.assertTrue(commands.executeWithPrefix(operator, axisCopy.substring(0, axisCopy.length() - 2)) == 0
                        && beforeInvalid.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "a clipped axis ending in a valid decimal must not move the player");
                c.assertTrue(commands.executeWithPrefix(operator, axisCopy) == 1
                        && state(world).capture(2, 81, 4.25).equals(TeleportService.position(player)),
                        "Copy axis can supply a single argument through actual dispatch");
                c.assertTrue(commands.executeWithPrefix(operator, CoordinateText.command(fractional)) == 1
                        && fractional.equals(TeleportService.position(player)), "copy XYZ lands at the exact point");
                c.assertTrue(commands.executeWithPrefix(operator, copy.substring(0, copy.length() - 1)) == 0
                        && fractional.equals(TeleportService.position(player)), "truncated copied command cannot move a player");
                c.assertTrue(commands.executeWithPrefix(operator, copy) == 1
                        && beforeInvalid.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "dimension-qualified clipboard command preserves exact thirds through actual dispatch");
                var reduced = state(world).capture(15, 83, 1);
                c.assertTrue(commands.executeWithPrefix(operator,
                        "/unbound tp \"(TREE(3)-7)/8%16\" \"80+(graham(64)%8)\" \"-TREE(3)%16\"") == 1
                        && reduced.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "numerical queries preserve quotient, power tower and signed phases through dispatch");
                c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp \"TREE(3)/2%16\" 80 0") == 0
                        && reduced.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                        "a chart half cannot be reduced as a whole block");
                for (String invalid : new String[]{"TREE(3)%0", "TREE(3)%-1", "TREE(3)/2%1",
                        "tower(3)%1", "tower(3,TREE(3))%1", "factorial(TREE(3))%16",
                        "TREE(3)%(2^2147483648)", "(TREE(3)+TREE(4)-TREE(3)+(0%(2^261893)))%1048576",
                        "TREE(3)%(2^2147483648)"}) {
                    c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp \"" + invalid + "\" 80 0") == 0
                            && reduced.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                            "invalid, unsupported or over-budget reduction must leave travel untouched " + invalid);
                }
                for (int y : new int[]{81, 80}) {
                    var target = state(world).capture(4, y, 4);
                    c.assertTrue(commands.executeWithPrefix(operator, "/unbound tp " + target.displayX() + " "
                            + target.displayY() + " " + target.displayZ()) == 1
                            && target.equals(TeleportService.position(player)) && !TeleportService.hasPending(player),
                            "repeated nearby command arrival is exact and durable");
                }
                // Y=60000 projects to 608, outside this deliberately short native test dimension.
                int refused = commands.executeWithPrefix(operator, "/unbound tp 0 60000 0");
                c.assertTrue(!engine(world).busy(world) && initial.equals(TeleportService.position(player))
                        && !TeleportService.hasPending(player), "refused travel never claimed a transaction");
                c.assertTrue(refused == 0, "immediate travel refusal must fail command dispatch");
            } finally {
                disconnect(server, player);
            }
        })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void bigTeleportExact(TestContext c) {
        if (skip(c, "bigTeleportExact", "single", "verify")) return;
        ServerWorld w = tall(c);
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restoreDistances = () -> {
            if (!configured[0]) return;
            var manager = w.getServer().getPlayerManager();
            manager.setViewDistance(distances[0]); manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(w.getServer());
            // Match the established tall-world and real review-client working set (D17).
            var manager = w.getServer().getPlayerManager();
            distances[0] = manager.getViewDistance(); distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            player[0] = player(w.getServer(), w, "big-teleport", 4, 80, 4);
            player[0].setNoGravity(true);
            player[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND, 7));
        }));
        for (int magnitude : new int[]{12, 30, 100, 0}) {
            BigInteger n = magnitude == 0 ? BigInteger.ZERO : BigInteger.TEN.pow(magnitude);
            BigInteger x = n.negate().subtract(BigInteger.valueOf(37));
            BigInteger y = n.add(BigInteger.valueOf(83));
            BigInteger z = n.add(BigInteger.valueOf(19));
            steps.add(once(() -> {
                int result = w.getServer().getCommandManager().executeWithPrefix(
                        player[0].getCommandSource().withLevel(4), "unbound tp " + x + " " + y + " " + z);
                c.assertTrue(result == 1, "the real BigInteger teleport command must accept magnitude " + magnitude);
            }));
            steps.add(until(() -> player[0].getWorld() == w && !engine(w).busy(w)));
            steps.add(once(() -> {
                FrameState f = state(w);
                c.assertTrue(exact(f.origin().sectorX(), FrameConstants.SECTOR_BLOCKS, player[0].getX()).compareTo(new BigDecimal(x)) == 0, "exact logical X at " + magnitude);
                c.assertTrue(exact(f.ySector(), FrameConstants.Y_SECTOR_BLOCKS, player[0].getY()).compareTo(new BigDecimal(y)) == 0, "exact logical Y at " + magnitude);
                c.assertTrue(exact(f.origin().sectorZ(), FrameConstants.SECTOR_BLOCKS, player[0].getZ()).compareTo(new BigDecimal(z)) == 0, "exact logical Z at " + magnitude);
                c.assertTrue(player[0].getInventory().getStack(0).getCount() == 7, "inventory survives remote frame travel");
                c.assertTrue(Math.abs(player[0].getX()) <= FrameConstants.SECTOR_BLOCKS / 2 && Math.abs(player[0].getY()) <= FrameConstants.Y_SECTOR_BLOCKS / 2, "vanilla sees only bounded physical coordinates");
            }));
        }
        // Exercise the actual command, frame commit, native block placement and player save
        // past BigInteger's bit-index ceiling, without expanding the symbolic address.
        record Coordinates(String x, String y, String z) { }
        for (var address : List.of(new Coordinates("-2^(10^100)-37", "2^(10^100)+83", "2^(10^100)+19"),
                new Coordinates("TREE(3)-37", "-TREE(3)+83", "TREE(3)/8+19"))) {
            GameplayPosition expected = GameplayPosition.blocks(state(w).space(), ExactInteger.parse(address.x()),
                    ExactInteger.parse(address.y()), ExactInteger.parse(address.z()));
            steps.add(once(() -> {
                int result = w.getServer().getCommandManager().executeWithPrefix(player[0].getCommandSource().withLevel(4),
                        "unbound tp \"" + address.x() + "\" \"" + address.y() + "\" \"" + address.z() + "\"");
                c.assertTrue(result == 1, "the native command accepts the exact address " + address);
            }));
            steps.add(until(() -> player[0].getWorld() == w && !engine(w).busy(w)));
            steps.add(once(() -> {
                c.assertTrue(expected.equals(TeleportService.position(player[0])), "exact symbolic native arrival");
                var block = player[0].getBlockPos().east(2);
                w.setBlockState(block.down(), Blocks.STONE.getDefaultState());
                w.setBlockState(block, Blocks.AIR.getDefaultState());
                player[0].changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
                player[0].setStackInHand(net.minecraft.util.Hand.MAIN_HAND, new ItemStack(Items.DIAMOND_BLOCK, 2));
                var hit = new net.minecraft.util.hit.BlockHitResult(net.minecraft.util.math.Vec3d.ofCenter(block.down()).add(0, .5, 0),
                        net.minecraft.util.math.Direction.UP, block.down(), false);
                var placed = player[0].interactionManager.interactBlock(player[0], w, player[0].getMainHandStack(), net.minecraft.util.Hand.MAIN_HAND, hit);
                c.assertTrue(placed.isAccepted() && w.getBlockState(block).isOf(Blocks.DIAMOND_BLOCK), "actual survival placement at enormous logical Y");
                c.assertTrue(player[0].getMainHandStack().getCount() == 1, "native survival placement consumes one item");
                NbtCompound saved = new NbtCompound(); player[0].writeNbt(saved);
                c.assertTrue(expected.equals(GameplayAnchors.decode(w.getServer(), saved.getCompound(GameplayAnchors.KEY).getByteArray("position"))),
                        "authoritative symbolic player save round trip");
                try {
                    var live = engine(w).frameOf(w);
                    c.assertTrue(live.state().equals(FrameState.fromJson(java.nio.file.Files.readString(live.dir().resolve("unbound-frame.json")), live.dir())),
                            "durable symbolic frame commit reload");
                } catch (java.io.IOException error) { throw new RuntimeException(error); }
            }));
        }
        steps.add(once(() -> { disconnect(w.getServer(), player[0]); restoreDistances.run(); }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restoreDistances.run(); throw failure; }
        }).toList());
    }

    private static BigDecimal exact(ExactInteger sector, int size, double physical) {
        return new BigDecimal(sector.toBigIntegerExact().multiply(BigInteger.valueOf(size))).add(new BigDecimal(physical));
    }
}
