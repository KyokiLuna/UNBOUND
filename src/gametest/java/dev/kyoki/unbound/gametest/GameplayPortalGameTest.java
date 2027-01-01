package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.gameplay.TravelChunkRequests;
import dev.kyoki.unbound.network.LogicalHudNetworking;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.dimension.NetherPortal;

/** Actual block collisions and native portal creation, rather than only a coordinate transform. */
public class GameplayPortalGameTest implements FabricGameTest {
    private static final String COMPACT_PORTAL_TEST = "logicalPortalWalkingAtGoogolplex";
    private static final String COLD_COMPACT_PORTAL_TEST = "logicalPortalWalkingAtColdGoogolplex";
    private static final ChunkTicketType<ChunkPos> PORTAL_FIXTURE = ChunkTicketType.create(
            "unbound_test_portal_fixture", Comparator.comparingLong(ChunkPos::toLong));

    public static boolean useCompactPortalWorlds() {
        String selected = System.getProperty("unbound.test.only", "");
        return "single".equals(phase())
                && (selected.equals(COMPACT_PORTAL_TEST) || selected.equals(COLD_COMPACT_PORTAL_TEST));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalPortalTravel(TestContext c) {
        if (skip(c,"logicalPortalTravel","single","verify")) return;
        var server = c.getWorld().getServer();
        ServerWorld overworld = server.getWorld(PortalTravel.OVERWORLD), nether = server.getWorld(PortalTravel.NETHER), end = server.getWorld(PortalTravel.END);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        ServerPlayNetworkHandler[] returning = new ServerPlayNetworkHandler[1];
        var connection = new CapturedConnection();
        int[] creditsRespawns = new int[1];
        CompletableFuture<TeleportService.Result>[] move = new CompletableFuture[1];
        GameplayPosition[] entered = new GameplayPosition[1], home = new GameplayPosition[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restoreDistances = () -> {
            if (!configured[0]) return;
            var manager = server.getPlayerManager();
            manager.setViewDistance(distances[0]); manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(server);
            c.assertTrue(overworld != null && nether != null && end != null,"all production dimensions exist");
            // Keep the production tall-world working set consistent with D17 and the review client.
            var manager = server.getPlayerManager();
            distances[0] = manager.getViewDistance(); distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            nativeCreditsControl(c, server);
            p[0] = capturedPlayer(server,overworld,"LogicalPortal",connection);
            p[0].teleport(overworld,4,160,4,0,0);
            p[0].changeGameMode(GameMode.SURVIVAL); p[0].setNoGravity(true);
            BigInteger far = BigInteger.TEN.pow(12);
            move[0] = TeleportService.teleport(p[0],GameplayPosition.blocks(new SpaceId(PortalTravel.OVERWORLD.getValue().toString()),far.add(BigInteger.valueOf(32)),BigInteger.valueOf(80),far.negate().add(BigInteger.valueOf(16))));
        }));
        steps.add(until(() -> move[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(move[0].join().ok(),"prepare far source");
            c.assertTrue(!advancement(p[0], "story/enter_the_nether") && !advancement(p[0], "story/enter_the_end")
                            && GameplayAnchors.travel(p[0]).netherEntry() == null,
                    "actual distant movement/parking never awards a dimension change or invents a Nether entry");
            BlockPos base = p[0].getBlockPos();
            BlockPos corner = base.add(-1,-1,0);
            PortalIgnitionGameTest.buildFrame(overworld,corner,Direction.Axis.X);
            for(int x=-2;x<=12;x++) for(int z=-3;z<=3;z++) overworld.setBlockState(base.add(x,-1,z),Blocks.OBSIDIAN.getDefaultState());
            PortalIgnitionGameTest.ignite(c,p[0],overworld,corner,Direction.Axis.X,Items.FLINT_AND_STEEL,false,true);
            p[0].getInventory().setStack(0,new ItemStack(Items.DIAMOND,23));
            p[0].teleport(overworld,base.getX()+0.5,base.getY(),base.getZ()+0.5,0,0);
            entered[0] = TeleportService.position(p[0]);
            BlockPos safeHome = base.add(8,0,0);
            p[0].setSpawnPoint(overworld.getRegistryKey(),safeHome,0,true,false);
            home[0] = GameplayAnchors.home(p[0]).position();
            enterNetherPortal(p[0]);
        }));
        steps.add(until(() -> p[0].getWorld()==nether && !engine(nether).anyBusy()));
        steps.add(once(() -> {
            GameplayPosition actual = TeleportService.position(p[0]);
            GameplayPosition scaled = dev.kyoki.unbound.spatial.PortalScaling.toNether(entered[0],actual.space());
            c.assertTrue(actual.x().absoluteBlock().subtract(scaled.x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(32)) < 0,"native Nether portal is near exact divided logical X");
            c.assertTrue(actual.z().absoluteBlock().subtract(scaled.z().absoluteBlock()).abs().compareTo(BigInteger.valueOf(32)) < 0,"native Nether portal is near exact divided logical Z");
            c.assertTrue(nether.getBlockState(p[0].getBlockPos()).isOf(Blocks.NETHER_PORTAL),"native portal created at the actual destination");
            c.assertTrue(advancement(p[0], "story/enter_the_nether") && GameplayAnchors.travel(p[0]).netherEntry().equals(entered[0]),
                    "normally lit portal grants actual vanilla Nether entry and retains exact pre-async Overworld source");
            var saved = new net.minecraft.nbt.NbtCompound(); p[0].writeNbt(saved);
            c.assertTrue(GameplayAnchors.decode(server, saved.getCompound(GameplayAnchors.KEY).getByteArray("nether_entry")).equals(entered[0]),
                    "actual native player NBT persists the exact entry while exploring the Nether");
            enterNetherPortal(p[0]);
        }));
        steps.add(until(() -> p[0].getWorld()==overworld && !engine(overworld).anyBusy()));
        steps.add(once(() -> {
            GameplayPosition returned = TeleportService.position(p[0]);
            c.assertTrue(returned.x().absoluteBlock().subtract(entered[0].x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(3))<=0,"Nether return finds original far logical portal");
            c.assertTrue(returned.z().absoluteBlock().subtract(entered[0].z().absoluteBlock()).abs().compareTo(BigInteger.valueOf(3))<=0,"Nether return preserves original far logical Z");
            c.assertTrue(GameplayAnchors.travel(p[0]).netherEntry() == null && !advancement(p[0], "nether/fast_travel"),
                    "short real portal return clears entry without falsely granting Subspace Bubble from huge absolute coordinates");
            enterEndPortal(p[0]);
        }));
        steps.add(until(() -> p[0].getWorld()==end && !engine(end).anyBusy()));
        steps.add(once(() -> {
            GameplayPosition arrived = TeleportService.position(p[0]);
            c.assertTrue(arrived.x().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(100)) && arrived.y().absoluteBlock().toBigIntegerExact().equals(BigInteger.valueOf(49)),"End portal arrives at logical central platform");
            c.assertTrue(end.getBlockState(p[0].getBlockPos().down()).isOf(Blocks.OBSIDIAN),"native-style End entry platform exists");
            c.assertTrue(end.getEnderDragonFight()!=null,"custom End has a native dragon fight");
            c.assertTrue(advancement(p[0], "story/enter_the_end"), "actual vanilla End-entry advancement follows completed logical travel");
            p[0].networkHandler.onClientStatus(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.PERFORM_RESPAWN));
            c.assertTrue(server.getPlayerManager().getPlayer(p[0].getUuid())==p[0]&&!p[0].notInAnyWorld,
                    "an alive player cannot forge a credits respawn before the native End exit");
            creditsRespawns[0]=connection.respawns;
            enterEndPortal(p[0]);
            assertCredits(c,p[0],connection,1.0f,1);
            c.assertTrue(connection.respawns==creditsRespawns[0],"credits do not send a respawn before client acknowledgement");
            returning[0]=p[0].networkHandler;
            returning[0].onClientStatus(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.PERFORM_RESPAWN));
            returning[0].onClientStatus(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.PERFORM_RESPAWN));
        }));
        steps.add(until(() -> {
            var replacement=returning[0].player;
            if(replacement==p[0]||replacement.getWorld()!=overworld||engine(overworld).anyBusy())return false;
            p[0]=replacement;return true;
        }));
        steps.add(once(() -> {
            var actual = TeleportService.position(p[0]);
            c.assertTrue(actual.x().absoluteBlock().subtract(home[0].x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(2))<=0,"End exit resolves the far logical home");
            c.assertTrue(overworld.isSpaceEmpty(p[0]),"End exit is a safe native respawn position");
            c.assertTrue(p[0].getInventory().getStack(0).isOf(Items.DIAMOND)&&p[0].getInventory().getStack(0).getCount()==23,
                    "actual alive native replacement preserves inventory after credits");
            c.assertTrue(p[0].interactionManager.getGameMode()==GameMode.SURVIVAL,"End return keeps native survival game mode");
            c.assertTrue(server.getPlayerManager().getPlayer(p[0].getUuid())==p[0]&&overworld.getPlayers().contains(p[0]),
                    "acknowledgement publishes exactly the replacement native player");
            c.assertTrue(connection.respawns>creditsRespawns[0],"acknowledgement emits actual native respawn packets");
            enterEndPortal(p[0]);
        }));
        steps.add(until(()->p[0].getWorld()==end&&!engine(end).anyBusy()));
        steps.add(once(()->{
            creditsRespawns[0]=connection.respawns;
            enterEndPortal(p[0]);
            assertCredits(c,p[0],connection,0.0f,2);
            c.assertTrue(connection.respawns==creditsRespawns[0],"repeat GAME_WON waits for its actual acknowledgement too");
            returning[0]=p[0].networkHandler;
            returning[0].onClientStatus(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.PERFORM_RESPAWN));
        }));
        steps.add(until(()->{
            var replacement=returning[0].player;
            if(replacement==p[0]||replacement.getWorld()!=overworld||engine(overworld).anyBusy())return false;
            p[0]=replacement;return true;
        }));
        steps.add(once(()->{
            c.assertTrue(connection.respawns>creditsRespawns[0],"repeat acknowledgement retains the native respawn protocol");
            c.assertTrue(TeleportService.position(p[0]).x().absoluteBlock().subtract(home[0].x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(2))<=0,
                    "repeat native credits acknowledgement still resolves the exact distant home");
            disconnect(server,p[0]);
            restoreDistances.run();
        }));
        run(c,steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restoreDistances.run(); throw failure; }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalPortalWalkingAtSignedDistances(TestContext c) {
        if (skip(c, "logicalPortalWalkingAtSignedDistances", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var overworld = server.getWorld(PortalTravel.OVERWORLD);
        var nether = server.getWorld(PortalTravel.NETHER);
        var manager = server.getPlayerManager();
        var traveler = new ServerPlayerEntity[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restore = () -> {
            if (!configured[0]) return;
            if (traveler[0] != null) {
                disconnect(server, traveler[0]);
                traveler[0] = null;
            }
            manager.setViewDistance(distances[0]);
            manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(server);
            c.assertTrue(overworld != null && nether != null, "both production logical portal dimensions exist");
            distances[0] = manager.getViewDistance();
            distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2);
            manager.setSimulationDistance(2);
        }));
        for (long radius : new long[]{400, 125_000_000_000L}) {
            for (int sign : new int[]{1, -1}) {
                long nx = sign * radius + 9, nz = -sign * radius + 8;
                String route = (radius == 400 ? "near" : "far") + (sign > 0 ? "Plus" : "Minus");
                // Independent exact endpoint values. Dyadic fractions remain representable in both native windows.
                var netherPoint = walkingAddress(nether, nx, nz, .4375, .5625);
                var surfacePoint = walkingAddress(overworld, 8 * nx + 3, 8 * nz + 4, .5, .5);
                var surface = new WalkingAperture[1];
                var shelter = new WalkingAperture[1];
                @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] prepared = new CompletableFuture[1];
                steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(overworld, surfacePoint)));
                steps.add(awaitPortalWindow(c, overworld, prepared));
                steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(nether, netherPoint)));
                steps.add(awaitPortalWindow(c, nether, prepared));
                steps.add(once(() -> {
                    surface[0] = walkingAperture(overworld, surfacePoint);
                    shelter[0] = walkingAperture(nether, netherPoint);
                    var start = surface[0].outside();
                    traveler[0] = player(server, overworld, "Walk" + route, start.x(), start.y(), start.z());
                    traveler[0].changeGameMode(GameMode.SURVIVAL);
                    traveler[0].setNoGravity(true);
                    c.assertTrue(!overworld.getBlockState(traveler[0].getBlockPos()).isOf(Blocks.NETHER_PORTAL),
                            "fixture starts on the apron outside the pre-lit portal");
                }));
                steps.add(() -> walkAlongApron(c, traveler[0], surface[0], surface[0].inside()));
                steps.add(once(() -> c.assertTrue(TeleportService.position(traveler[0]).equals(surfacePoint),
                        "native underfoot collision must begin at the exact finite Overworld address")));
                steps.add(tickWalkingPortal(c, traveler, overworld, nether));
                steps.add(once(() -> {
                    verifyWalkingArrival(c, traveler[0], shelter[0]);
                    c.assertTrue(surfacePoint.equals(GameplayAnchors.travel(traveler[0]).netherEntry()),
                            "production travel retains the exact source before asynchronous exit preparation");
                    c.assertTrue(traveler[0].hasPortalCooldown(), "outbound travel starts the ordinary portal cooldown");
                }));
                steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].outside()));
                steps.add(waitWalkingCooldown(c, traveler, shelter));
                steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].inside()));
                steps.add(once(() -> c.assertTrue(TeleportService.position(traveler[0]).equals(netherPoint),
                        "the native return entry begins at the exact finite Nether address")));
                steps.add(tickWalkingPortal(c, traveler, nether, overworld));
                steps.add(once(() -> {
                    verifyWalkingArrival(c, traveler[0], surface[0]);
                    c.assertTrue(GameplayAnchors.travel(traveler[0]).netherEntry() == null,
                            "reverse travel clears the native Nether entry");
                    System.out.println("UNBOUND_NATIVE_PORTAL_WALK:" + route + " exact 8:1 and 1:8, existing apertures reused");
                    disconnect(server, traveler[0]);
                    traveler[0] = null;
                }));
            }
        }
        steps.add(once(restore));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalPortalWalkingAtGoogolplex(TestContext c) {
        compactPortalRoundTrip(c, false);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalPortalWalkingAtColdGoogolplex(TestContext c) {
        compactPortalRoundTrip(c, true);
    }

    private static void compactPortalRoundTrip(TestContext c, boolean cold) {
        String test = cold ? COLD_COMPACT_PORTAL_TEST : COMPACT_PORTAL_TEST;
        if (skip(c, test, "single")) return;
        if (!useCompactPortalWorlds()) {
            System.out.println("UNBOUND_GAME_TEST_SKIPPED:" + test);
            c.complete();
            return;
        }
        var server = c.getWorld().getServer();
        var overworld = server.getWorld(PortalTravel.OVERWORLD);
        var nether = server.getWorld(PortalTravel.NETHER);
        c.assertTrue(overworld != null && nether != null, "both portal worlds use the real logical dimension keys");
        var manager = server.getPlayerManager();
        var traveler = new ServerPlayerEntity[1];
        var surface = new WalkingAperture[1];
        var shelter = new WalkingAperture[1];
        var shelterChunks = new LinkedHashMap<ChunkPos, CompletableFuture<Chunk>>();
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] prepared = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restore = () -> {
            if (!configured[0]) return;
            if (traveler[0] != null) {
                disconnect(server, traveler[0]);
                traveler[0] = null;
            }
            for (var pos : shelterChunks.keySet()) nether.getChunkManager().removeTicket(PORTAL_FIXTURE, pos, 0, pos);
            shelterChunks.clear();
            manager.setViewDistance(distances[0]);
            manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        // With E = 10^100, 10^E / 8 = 125 * 10^(E - 3). The signed local offsets
        // are computed independently: 75.5 / 8 = 9.4375, and 68.5 / 8 = 8.5625.
        var g = ExactInteger.parse("10^(10^100)");
        var q = ExactInteger.parse("125*10^(10^100-3)");
        var surfacePoint = walkingAddress(overworld, g.add(ExactInteger.of(75)), g.negate().add(ExactInteger.of(68)), .5, .5);
        var netherPoint = walkingAddress(nether, q.add(ExactInteger.of(9)), q.negate().add(ExactInteger.of(8)), .4375, .5625);
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            for (var world : List.of(overworld, nether)) {
                c.assertTrue(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator gnr
                                && gnr.coordinateIdentity() == CoordinateIdentity.COMPACT_NUMERIC && !gnr.pagedSections()
                                && world.getBottomY() == -2032 && world.getHeight() == 4064,
                        "the actual Normal preset uses compact tall storage for " + world.getRegistryKey().getValue());
            }
            calm(server);
            distances[0] = manager.getViewDistance();
            distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2);
            manager.setSimulationDistance(2);
        }));
        steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(overworld, surfacePoint)));
        steps.add(awaitPortalWindow(c, overworld, prepared));
        steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(nether, netherPoint)));
        steps.add(awaitPortalWindow(c, nether, prepared));
        long[] preparationStarted = {0};
        steps.add(once(() -> {
            surface[0] = buildWalkingAperture(overworld, surfacePoint, 0);
            shelter[0] = walkingApertureGeometry(nether, netherPoint, 0);
            c.assertTrue(surface[0].inside().equals(new PhysicalPosition(75.5, 600, 68.5))
                            && shelter[0].inside().equals(new PhysicalPosition(9.4375, 600, 8.5625)),
                    "both signed huge axes project into the expected native windows with bounded physical coordinates");
            if (cold) {
                shelter[0] = walkingAperture(nether, netherPoint);
                return;
            }
            // Verify the exact route to an existing aperture with a prepared local safety area.
            // Record native FULL preparation independently of the portal transition.
            var center = new ChunkPos(shelter[0].lower());
            var chunks = nether.getChunkManager();
            preparationStarted[0] = System.nanoTime();
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                var pos = new ChunkPos(center.x + dx, center.z + dz);
                chunks.addTicket(PORTAL_FIXTURE, pos, 0, pos);
                shelterChunks.put(pos, TravelChunkRequests.full(nether, pos));
            }
        }));
        if (!cold) steps.add(() -> {
            DimensionTicketProbe.pumpNativeTick(nether, () -> shelterChunks.values().stream().allMatch(CompletableFuture::isDone));
            var waiting = shelterChunks.entrySet().stream().filter(entry -> !entry.getValue().isDone()).map(java.util.Map.Entry::getKey).toList();
            if (!waiting.isEmpty()) {
                if (System.nanoTime() - preparationStarted[0] >= TimeUnit.MINUTES.toNanos(3)) {
                    DimensionTicketProbe.captureTarget(nether, "googolplex-safety-deadline", waiting.get(0), null);
                    c.throwGameTestException("Timed out preparing native Nether safety columns " + waiting);
                }
                return false;
            }
            for (var pending : shelterChunks.values()) {
                var chunk = pending.join();
                c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(), "prepared safety column has complete terrain and light");
            }
            System.out.println("UNBOUND_GOOGOLPLEX_NETHER_SAFETY_FULL_MS:"
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - preparationStarted[0]));
            shelter[0] = walkingAperture(nether, netherPoint);
            return true;
        });
        steps.add(once(() -> {
            var start = surface[0].outside();
            traveler[0] = player(server, overworld, "WalkGoogolplex", start.x(), start.y(), start.z());
            traveler[0].changeGameMode(GameMode.SURVIVAL);
            traveler[0].setNoGravity(true);
        }));
        steps.add(new Step() {
            private boolean joined;
            @Override public boolean run() {
                // Allow the production end-of-tick JOIN handler to settle before interaction.
                if (!joined) { joined = true; return false; }
                return true;
            }
        });
        steps.add(once(() -> igniteWalkingEntrance(c, traveler[0], surface[0])));
        steps.add(() -> walkAlongApron(c, traveler[0], surface[0], surface[0].inside()));
        steps.add(once(() -> c.assertTrue(TeleportService.position(traveler[0]).equals(surfacePoint),
                "ordinary motion reaches the exact positive-X, negative-Z Overworld entry")));
        steps.add(tickWalkingPortal(c, traveler, overworld, nether, cold ? new ChunkPos(0, 0) : null));
        steps.add(() -> {
            verifyWalkingArrival(c, traveler[0], shelter[0]);
            c.assertTrue(traveler[0].hasPortalCooldown(), "outbound travel starts the native portal cooldown");
            verifySavedWalkingPosition(c, traveler[0], netherPoint, surfacePoint);
            return true;
        });
        steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].outside()));
        steps.add(waitWalkingCooldown(c, traveler, shelter));
        steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].inside()));
        steps.add(once(() -> c.assertTrue(TeleportService.position(traveler[0]).equals(netherPoint),
                "ordinary motion reaches the exact Nether return entry")));
        steps.add(tickWalkingPortal(c, traveler, nether, overworld));
        steps.add(() -> {
            verifyWalkingArrival(c, traveler[0], surface[0]);
            verifySavedWalkingPosition(c, traveler[0], surfacePoint, null);
            restore.run();
            System.out.println("UNBOUND_NATIVE_PORTAL_WALK:googolplex exact signed 8:1 and 1:8, survival ignition and durable arrivals, "
                    + (cold ? "cold safety columns" : "prepared safety columns"));
            return true;
        });
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalPortalRetainsSubUlpResidual(TestContext c) {
        if (skip(c, "logicalPortalRetainsSubUlpResidual", "single", "write", "verify")) return;
        boolean writing = "write".equals(phase());
        boolean reopening = "verify".equals(phase());
        String playerName = "WalkResidual";
        var server = c.getWorld().getServer();
        var overworld = server.getWorld(PortalTravel.OVERWORLD);
        var nether = server.getWorld(PortalTravel.NETHER);
        var manager = server.getPlayerManager();
        var traveler = new ServerPlayerEntity[1];
        var surface = new WalkingAperture[1];
        var shelter = new WalkingAperture[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] prepared = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restore = () -> {
            if (!configured[0]) return;
            if (traveler[0] != null) {
                disconnect(server, traveler[0]);
                traveler[0] = null;
            }
            manager.setViewDistance(distances[0]);
            manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        // The source is exactly one native ULP above 4 in Overworld sector one. Dividing by eight
        // produces a residual smaller than a native ULP at 16384.5 in Nether sector zero.
        var overworldTarget = walkingAddress(overworld, 131_076, 68, Math.ulp(4.0), .5);
        var roundedNether = walkingAddress(nether, 16_384, 8, .5, .5625);
        var exactNetherX = LogicalAxis.ofBlock(ExactInteger.of(16_384),
                ExactDecimal.parse("0.50000000000000011102230246251565404236316680908203125"));
        var netherTarget = new GameplayPosition(roundedNether.space(), exactNetherX, roundedNether.y(), roundedNether.z());
        var netherApron = netherTarget.offset(new PhysicalPosition(0, 0, -2));
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(server);
            distances[0] = manager.getViewDistance();
            distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2);
            manager.setSimulationDistance(2);
        }));
        steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(overworld, overworldTarget)));
        steps.add(awaitPortalWindow(c, overworld, prepared));
        steps.add(once(() -> prepared[0] = TeleportService.prepareWindow(nether, netherTarget)));
        steps.add(awaitPortalWindow(c, nether, prepared));
        if (reopening) {
            steps.add(once(() -> {
                surface[0] = walkingApertureGeometry(overworld, overworldTarget, 1);
                shelter[0] = walkingApertureGeometry(nether, netherTarget, 0);
                var save = server.getSavePath(WorldSavePath.PLAYERDATA)
                        .resolve(UUID.nameUUIDFromBytes(playerName.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".dat");
                c.assertTrue(java.nio.file.Files.isRegularFile(save), "the writer lifetime left the actual native player save");
                traveler[0] = connect(server, overworld, playerName);
            }));
            steps.add(new Step() {
                private boolean joined;
                @Override public boolean run() {
                    // The production login handler restores the saved logical position at the end of the join tick.
                    if (!joined) { joined = true; return false; }
                    return true;
                }
            });
            steps.add(() -> {
                c.assertTrue(traveler[0].getWorld() == nether && TeleportService.position(traveler[0]).equals(netherApron),
                        "a new server lifetime restores the exact logical position of the connected player");
                c.assertTrue(traveler[0].getX() == 16_384.5 && !TeleportService.hasPending(traveler[0]),
                        "the native position remains rounded after joining with no travel recovery left");
                verifySavedWalkingPosition(c, traveler[0], netherApron, overworldTarget);
                return true;
            });
        } else {
            steps.add(once(() -> {
                surface[0] = walkingAperture(overworld, overworldTarget, 1);
                shelter[0] = walkingAperture(nether, netherTarget);
                var start = surface[0].outside();
                c.assertTrue(start.x() == Math.nextUp(4.0) && shelter[0].inside().x() == 16_384.5,
                        "the selected native windows expose the intended loss of precision");
                traveler[0] = player(server, overworld, playerName, start.x(), start.y(), start.z());
                traveler[0].changeGameMode(GameMode.SURVIVAL);
                traveler[0].setNoGravity(true);
            }));
            steps.add(() -> walkAlongApron(c, traveler[0], surface[0], surface[0].inside()));
            steps.add(once(() -> c.assertTrue(TeleportService.position(traveler[0]).equals(overworldTarget),
                    "native Z-only motion starts from the exactly representable Overworld source")));
            steps.add(tickWalkingPortal(c, traveler, overworld, nether));
            steps.add(once(() -> {
                verifyWalkingArrival(c, traveler[0], shelter[0]);
                c.assertTrue(traveler[0].getX() == 16_384.5 && traveler[0].hasPortalCooldown(),
                        "the native arrival rounds X and starts the ordinary portal cooldown");
            }));
            steps.add(() -> {
                verifySavedWalkingPosition(c, traveler[0], netherTarget, overworldTarget);
                return true;
            });
            steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].outside()));
            steps.add(() -> {
                c.assertTrue(TeleportService.position(traveler[0]).equals(netherApron),
                        "actual native Z-only movement updates Z and retains the sub-ULP X residual");
                manager.saveAllPlayerData();
                verifySavedWalkingPosition(c, traveler[0], netherApron, overworldTarget);
                return true;
            });
        }
        if (writing) {
            steps.add(once(() -> {
                restore.run();
                server.save(false, true, true);
                System.out.println("UNBOUND_NATIVE_PORTAL_RESIDUAL_WRITTEN: exact player save and both native apertures");
            }));
        } else {
            steps.add(waitWalkingCooldown(c, traveler, shelter));
            steps.add(() -> walkAlongApron(c, traveler[0], shelter[0], shelter[0].inside()));
            steps.add(tickWalkingPortal(c, traveler, nether, overworld));
            steps.add(once(() -> verifyWalkingArrival(c, traveler[0], surface[0])));
            steps.add(() -> {
                verifySavedWalkingPosition(c, traveler[0], overworldTarget, null);
                System.out.println(reopening
                        ? "UNBOUND_NATIVE_PORTAL_RESIDUAL_REOPENED: exact native login, return and save"
                        : "UNBOUND_NATIVE_PORTAL_RESIDUAL: exact after rounding, native movement, save and return");
                restore.run();
                return true;
            });
        }
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    private static void verifySavedWalkingPosition(TestContext c, ServerPlayerEntity traveler, GameplayPosition expected,
                                                   GameplayPosition entry) throws IOException {
        var server = traveler.getServer();
        var file = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(traveler.getUuidAsString() + ".dat").toFile();
        var stored = NbtIo.readCompressed(file).getCompound(GameplayAnchors.KEY);
        c.assertTrue(GameplayAnchors.decode(server, stored.getByteArray("position")).equals(expected),
                "the actual compressed player save contains the exact logical position");
        boolean exactEntry = entry == null ? !stored.contains("nether_entry")
                : GameplayAnchors.decode(server, stored.getByteArray("nether_entry")).equals(entry);
        c.assertTrue(exactEntry, "the actual compressed player save contains the correct Nether entry anchor");
    }

    private static GameplayPosition walkingAddress(ServerWorld world, long x, long z, double fx, double fz) {
        return walkingAddress(world, ExactInteger.of(x), ExactInteger.of(z), fx, fz);
    }

    private static GameplayPosition walkingAddress(ServerWorld world, ExactInteger x, ExactInteger z, double fx, double fz) {
        return GameplayPosition.blocks(new SpaceId(world.getRegistryKey().getValue().toString()), x, ExactInteger.of(600), z)
                .offset(new PhysicalPosition(fx, 0, fz));
    }

    private static Step awaitPortalWindow(TestContext c, ServerWorld world, CompletableFuture<TeleportService.Result>[] prepared) {
        return () -> {
            if (!prepared[0].isDone()) DimensionTicketProbe.pumpNativeTick(world, prepared[0]::isDone);
            if (!prepared[0].isDone()) return false;
            var result = prepared[0].join();
            c.assertTrue(result.ok(), "prepare a bounded disposable portal window: " + result.message());
            return true;
        };
    }

    private record WalkingAperture(ServerWorld world, GameplayPosition address, BlockPos lower, PhysicalPosition inside) {
        PhysicalPosition outside() { return new PhysicalPosition(inside.x(), inside.y(), inside.z() - 2); }
    }

    private static WalkingAperture walkingAperture(ServerWorld world, GameplayPosition address) {
        return walkingAperture(world, address, 0);
    }

    private static WalkingAperture walkingApertureGeometry(ServerWorld world, GameplayPosition address, int westwardColumns) {
        var point = state(world).project(address);
        var center = BlockPos.ofFloored(point.x(), point.y(), point.z());
        return new WalkingAperture(world, address, center.west(westwardColumns), point);
    }

    private static WalkingAperture walkingAperture(ServerWorld world, GameplayPosition address, int westwardColumns) {
        var aperture = buildWalkingAperture(world, address, westwardColumns);
        NetherPortal.getNewPortal(world, aperture.lower(), Direction.Axis.X).orElseThrow().createPortal();
        return aperture;
    }

    private static WalkingAperture buildWalkingAperture(ServerWorld world, GameplayPosition address, int westwardColumns) {
        var aperture = walkingApertureGeometry(world, address, westwardColumns);
        var lower = aperture.lower();
        var center = lower.east(westwardColumns);
        var obsidian = Blocks.OBSIDIAN.getDefaultState();
        var air = Blocks.AIR.getDefaultState();
        var corner = lower.west().down();
        PortalIgnitionGameTest.buildFrame(world, corner, Direction.Axis.X);
        // A three-wide fixture also distinguishes preserving this aperture from carving a new two-wide exit.
        for (int y = 0; y <= 4; y++) {
            world.setBlockState(corner.east(4).up(y), obsidian);
            if (y > 0 && y < 4) world.setBlockState(corner.east(3).up(y), air);
        }
        // The frame helper clears the room, so seal its dry floor and walls afterward.
        for (int z = -4; z <= 4; z++) for (int x = -4; x <= 4; x++) {
            world.setBlockState(center.add(x, -1, z), obsidian);
            world.setBlockState(center.add(x, 4, z), obsidian);
            if (Math.abs(x) == 4 || Math.abs(z) == 4)
                for (int y = 0; y < 4; y++) world.setBlockState(center.add(x, y, z), obsidian);
        }
        return aperture;
    }

    private static void igniteWalkingEntrance(TestContext c, ServerPlayerEntity player, WalkingAperture aperture) {
        var world = aperture.world();
        var lower = aperture.lower();
        c.assertTrue(world.getBlockState(lower).isAir(), "the Overworld entrance starts unlit");
        var held = new ItemStack(Items.FLINT_AND_STEEL);
        player.setStackInHand(Hand.MAIN_HAND, held);
        var base = lower.down();
        var hit = new BlockHitResult(Vec3d.ofCenter(base).add(0, .5, 0), Direction.UP, base, false);
        var result = player.interactionManager.interactBlock(player, world, held, Hand.MAIN_HAND, hit);
        c.assertTrue(result.isAccepted() && held.getDamage() == 1 && world.getBlockState(lower).isOf(Blocks.NETHER_PORTAL),
                "survival flint-and-steel lights the frame and uses one durability");
    }

    private static boolean walkAlongApron(TestContext c, ServerPlayerEntity p, WalkingAperture room, PhysicalPosition goal) {
        c.assertTrue(p.getWorld() == room.world(), "native movement stays in the selected physical window");
        double before = p.getZ();
        double delta = goal.z() - before;
        double stride = Math.copySign(Math.min(.25, Math.abs(delta)), delta);
        p.move(MovementType.SELF, new Vec3d(0, 0, stride));
        c.assertTrue(p.getX() == goal.x() && p.getY() == goal.y() && p.getZ() == before + stride,
                "the native collision move reaches its exact unobstructed step");
        return p.getZ() == goal.z();
    }

    private static Step waitWalkingCooldown(TestContext c, ServerPlayerEntity[] traveler, WalkingAperture[] apron) {
        return () -> {
            var p = traveler[0];
            var world = apron[0].world();
            c.assertTrue(p.getWorld() == world && !world.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL),
                    "the ordinary cooldown expires on the Nether apron, outside the portal");
            if (!p.hasPortalCooldown()) return true;
            p.playerTick();
            return false;
        };
    }

    private static Step tickWalkingPortal(TestContext c, ServerPlayerEntity[] traveler, ServerWorld source, ServerWorld destination) {
        return tickWalkingPortal(c, traveler, source, destination, null);
    }

    private static Step tickWalkingPortal(TestContext c, ServerPlayerEntity[] traveler, ServerWorld source,
            ServerWorld destination, ChunkPos coldSafetyCenter) {
        return new Step() {
            private int ticks;
            private long exitStarted;
            private boolean safetyReady;

            @Override public boolean run() throws Exception {
                var p = traveler[0];
                if (p.getWorld() == destination) {
                    if (engine(destination).anyBusy()) return false;
                    if (coldSafetyCenter != null) {
                        c.assertTrue(exitStarted != 0, "native dwell started the cold portal transfer");
                        var missing = observeColdSafety();
                        if (!missing.isEmpty()) {
                            System.out.println("UNBOUND_GOOGOLPLEX_COLD_SAFETY_NOT_RESIDENT_AT_ARRIVAL:" + missing);
                        }
                        System.out.println("UNBOUND_GOOGOLPLEX_COLD_ARRIVAL_MS:"
                                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - exitStarted));
                    }
                    return true;
                }
                if (exitStarted == 0 || coldSafetyCenter == null) {
                    c.assertTrue(++ticks <= p.getMaxNetherPortalTime() + 800,
                            "native dwell and its bounded prepared exit complete");
                }
                c.assertTrue(p.getWorld() == source && source.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL),
                        "the survival player's real collision box stays in an actual portal during native dwell");
                // The test's local connection has no network tick. Advance one ordinary player tick per server tick.
                var beforeTick = coldSafetyCenter != null && exitStarted == 0
                        ? missingSafetyColumns(destination, coldSafetyCenter) : List.<ChunkPos>of();
                long tickStarted = System.nanoTime();
                p.move(MovementType.SELF, Vec3d.ZERO);
                p.playerTick();
                if (!p.hasPortalCooldown()) return false;
                if (exitStarted == 0) {
                    exitStarted = tickStarted;
                    if (coldSafetyCenter != null) {
                        c.assertTrue(!beforeTick.isEmpty(), "native travel started with safety columns absent");
                        System.out.println("UNBOUND_GOOGOLPLEX_COLD_MISSING_AT_TRIGGER:" + beforeTick);
                    }
                }
                if (coldSafetyCenter != null) {
                    long elapsed = System.nanoTime() - exitStarted;
                    var missing = observeColdSafety();
                    if (elapsed >= TimeUnit.MINUTES.toNanos(3)) {
                        ChunkPos stalled = missing.isEmpty() ? coldSafetyCenter : missing.get(0);
                        DimensionTicketProbe.captureTarget(destination, "googolplex-cold-portal-deadline", stalled, traveler[0].getUuid());
                        c.throwGameTestException("Cold linked portal arrival timed out with missing FULL columns " + missing);
                    }
                }
                DimensionTicketProbe.pumpNativeTick(destination, () -> p.getWorld() == destination);
                return false;
            }

            private List<ChunkPos> observeColdSafety() {
                var missing = missingSafetyColumns(destination, coldSafetyCenter);
                if (!safetyReady && missing.isEmpty()) {
                    safetyReady = true;
                    System.out.println("UNBOUND_GOOGOLPLEX_COLD_SAFETY_FULL_OBSERVED_MS:"
                            + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - exitStarted));
                }
                return missing;
            }
        };
    }

    private static List<ChunkPos> missingSafetyColumns(ServerWorld world, ChunkPos center) {
        var chunks = world.getChunkManager();
        var missing = new ArrayList<ChunkPos>();
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int x = center.x + dx;
            int z = center.z + dz;
            var chunk = chunks.getWorldChunk(x, z);
            if (chunk == null || !chunk.isLightOn()) missing.add(new ChunkPos(x, z));
        }
        return missing;
    }

    private static void verifyWalkingArrival(TestContext c, ServerPlayerEntity p, WalkingAperture expected) {
        var actual = TeleportService.position(p);
        var address = expected.address();
        c.assertTrue(p.getWorld() == expected.world() && actual.equals(address),
                "actual controlled exit preserves exact scaled fractional X/Z and unchanged logical Y. Expected "
                        + address.displayX() + "," + address.displayY() + "," + address.displayZ() + " but reached "
                        + actual.displayX() + "," + actual.displayY() + "," + actual.displayZ());
        c.assertTrue(LogicalHudNetworking.capture(p).position().equals(address),
                "the server HUD capture uses the same exact portal authority");
        c.assertTrue(p.isAlive() && !p.isInLava() && !p.isOnFire() && expected.world().isSpaceEmpty(p),
                "the exact arrival is a safe unobstructed survival position");
        for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) {
            var block = expected.world().getBlockState(expected.lower().east(x).up(y));
            c.assertTrue(block.isOf(Blocks.NETHER_PORTAL) && block.get(Properties.HORIZONTAL_AXIS) == Direction.Axis.X,
                    "the original complete three-wide native aperture survives reuse");
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2_000_000)
    public void logicalNetherScaleAtSymbolicDistance(TestContext c) {
        if (skip(c, "logicalNetherScaleAtSymbolicDistance", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var overworld = server.getWorld(PortalTravel.OVERWORLD);
        var nether = server.getWorld(PortalTravel.NETHER);
        var manager = server.getPlayerManager();
        var player = new ServerPlayerEntity[1];
        var oldExit = new BlockPos[1];
        var netherEntrance = new BlockPos[1];
        var hazardTicks = new long[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        var source = GameplayPosition.blocks(new SpaceId("unbound:the_nether"), ExactInteger.parse("TREE(3)+37"),
                ExactInteger.of(600), ExactInteger.parse("-2*TREE(3)/3-19")).offset(new PhysicalPosition(.1875, .25, .09375));
        var mapped = GameplayPosition.blocks(new SpaceId("unbound:overworld"), ExactInteger.parse("8*TREE(3)+297"),
                ExactInteger.of(600), ExactInteger.parse("-16*TREE(3)/3-152")).offset(new PhysicalPosition(.5, .25, .75));
        Runnable restore = () -> {
            if (!configured[0]) return;
            if (player[0] != null) disconnect(server, player[0]);
            manager.setViewDistance(distances[0]);
            manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        var steps = List.of(
            once(() -> {
                calm(server);
                distances[0] = manager.getViewDistance();
                distances[1] = manager.getSimulationDistance();
                configured[0] = true;
                manager.setViewDistance(2);
                manager.setSimulationDistance(2);
                player[0] = player(server, nether, "SymbolicPortal", 4, 80, 4);
                player[0].changeGameMode(GameMode.SURVIVAL);
                player[0].setNoGravity(true);
                travel[0] = TeleportService.teleport(player[0], source);
            }),
            until(() -> travel[0].isDone()),
            once(() -> {
                c.assertTrue(travel[0].join().ok(), "named Nether chart selected");
                travel[0] = TeleportService.prepareWindow(overworld, mapped);
            }),
            until(() -> travel[0].isDone()),
            once(() -> {
                c.assertTrue(travel[0].join().ok(), "named Overworld chart selected for old exit fixture");
                var frame = state(overworld);
                var destination = mapped.projectBlock(frame.origin(), frame.verticalOrigin());
                oldExit[0] = new BlockPos(destination.x(), destination.y() - 80, destination.z());
                var oldCorner = oldExit[0].down().north();
                PortalIgnitionGameTest.buildFrame(overworld, oldCorner, Direction.Axis.Z);
                net.minecraft.world.dimension.NetherPortal.getNewPortal(overworld, oldExit[0], Direction.Axis.Z)
                        .orElseThrow().createPortal();
                c.assertTrue(overworld.getBlockState(oldExit[0]).isOf(Blocks.NETHER_PORTAL),
                        "an existing portal well below the mapped position is registered");
                var base = player[0].getBlockPos();
                netherEntrance[0] = base;
                var corner = base.down().north(2);
                PortalIgnitionGameTest.buildFrame(nether, corner, Direction.Axis.Z);
                for (int x = -2; x <= 2; x++) for (int z = -3; z <= 2; z++) {
                    nether.setBlockState(base.add(x, -1, z), Blocks.OBSIDIAN.getDefaultState());
                    nether.setBlockState(base.add(x, 4, z), Blocks.OBSIDIAN.getDefaultState());
                }
                // Lava resting on stable sealed cover does not disqualify a safe cave.
                var lava = base.add(1, 5, 0);
                for (var side : Direction.Type.HORIZONTAL) nether.setBlockState(lava.offset(side), Blocks.OBSIDIAN.getDefaultState());
                nether.setBlockState(lava, Blocks.LAVA.getDefaultState());
                PortalIgnitionGameTest.ignite(c, player[0], nether, corner, Direction.Axis.Z, Items.FLINT_AND_STEEL, false, true);
                var at = state(nether).project(source);
                player[0].teleport(nether, at.x(), at.y(), at.z(), 0, 0);
                c.assertTrue(TeleportService.position(player[0]).equals(source), "enter from the exact named source");
                enterNetherPortal(player[0]);
            }),
            until(() -> player[0].getWorld() == overworld && !engine(overworld).anyBusy()),
            once(() -> {
                var actual = TeleportService.position(player[0]);
                c.assertTrue(actual.equals(mapped), "fresh exit must use the clear exact mapped point: "
                        + actual.displayX() + ", " + actual.displayY() + ", " + actual.displayZ());
                c.assertTrue(overworld.getBlockState(player[0].getBlockPos()).isOf(Blocks.NETHER_PORTAL),
                        "the mapped point is inside an actual destination portal");
                c.assertTrue(overworld.getBlockState(oldExit[0]).isOf(Blocks.NETHER_PORTAL),
                        "a safe mapped exit can supersede an old altitude without removing that portal");
                enterNetherPortal(player[0]);
            }),
            until(() -> player[0].getWorld() == nether && !engine(nether).anyBusy()),
            once(() -> {
                c.assertTrue(TeleportService.position(player[0]).equals(source),
                        "the sheltered reverse 1:8 trip preserves the named origin and signed fractional offsets");
                enterNetherPortal(player[0]);
            }),
            until(() -> player[0].getWorld() == overworld && !engine(overworld).anyBusy()),
            once(() -> {
                var base = netherEntrance[0];
                nether.setBlockState(base.add(1, 4, 0), Blocks.AIR.getDefaultState());
                nether.setBlockState(base.add(-1, 3, 0), Blocks.GRAVEL.getDefaultState());
                c.assertTrue(nether.getBlockState(base).isOf(Blocks.NETHER_PORTAL),
                        "the old link still exists beneath an opened lava chute and an unsupported gravel roof");
                enterNetherPortal(player[0]);
            }),
            until(() -> player[0].getWorld() == nether && !engine(nether).anyBusy()),
            once(() -> {
                var arrival = player[0].getBlockPos();
                c.assertTrue(nether.getBlockState(arrival).isOf(Blocks.NETHER_PORTAL)
                                && !arrival.equals(netherEntrance[0]),
                        "the actual traveler uses a different portal instead of the unsafe exact linked aperture");
                c.assertTrue(nether.getBlockState(netherEntrance[0]).isOf(Blocks.NETHER_PORTAL),
                        "routing around the hazard leaves the player's old portal intact");
                hazardTicks[0] = nether.getTime() + 15;
            }),
            until(() -> nether.getTime() >= hazardTicks[0]),
            once(() -> {
                c.assertTrue(player[0].isAlive() && !player[0].isInLava() && !player[0].isOnFire(),
                        "the alternate exit remains safe after real lava and falling-block ticks");
                restore.run();
            }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalEndFightLifecycle(TestContext c) {
        if (skip(c,"logicalEndFightLifecycle","single","verify")) return;
        var server = c.getWorld().getServer();
        ServerWorld end = server.getWorld(PortalTravel.END), overworld = server.getWorld(PortalTravel.OVERWORLD);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        EnderDragonFight[] fight = new EnderDragonFight[1];
        EnderDragonFight.Data[] data = new EnderDragonFight.Data[1];
        CompletableFuture<RebaseEngine.Result>[] shift = new CompletableFuture[1];
        int[] distances = new int[2];
        boolean[] configured = {false};
        Runnable restoreDistances = () -> {
            if (!configured[0]) return;
            var manager = server.getPlayerManager();
            manager.setViewDistance(distances[0]); manager.setSimulationDistance(distances[1]);
            configured[0] = false;
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(server);
            c.assertTrue(state(end).isZero(),"fight fixture starts at logical origin chart");
            fight[0] = end.getEnderDragonFight();
            c.assertTrue(fight[0]!=null,"native custom-End fight installed");
            var properties = server.getSaveProperties();
            var original = properties.getDragonFight();
            try {
                properties.setDragonFight(EnderDragonFight.Data.DEFAULT);
                end.save(null, false, false);
                c.assertTrue(properties.getDragonFight() == EnderDragonFight.Data.DEFAULT,
                        "saving the bundled fight must leave the native End's level.dat entry alone");
            } finally {
                properties.setDragonFight(original);
            }
            var manager = server.getPlayerManager();
            distances[0] = manager.getViewDistance(); distances[1] = manager.getSimulationDistance();
            configured[0] = true;
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            p[0] = player(server,overworld,"FightLifecycle",0.5,100,0.5); p[0].setNoGravity(true);
            fight[0].bossBar.addPlayer(p[0]);
            c.assertTrue(fight[0].bossBar.getPlayers().contains(p[0]),"actual native cached boss bar has a departed player");
            data[0] = fight[0].toData();
            FrameState far = state(end).moved(BigInteger.TEN.pow(12),BigInteger.ZERO,BigInteger.ZERO);
            shift[0] = engine(end).requestUnoccupied(end,far);
        }));
        steps.add(until(() -> shift[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(shift[0].join().ok(),"native arena detaches without blocking unload");
            c.assertTrue(end.getEnderDragonFight()==null && fight[0].bossBar.getPlayers().isEmpty(),"far chart cannot tick the physical-origin arena or retain its boss bar");
            c.assertTrue(data[0].equals(fight[0].toData()),"pausing never advances native arena work");
            shift[0] = engine(end).requestUnoccupied(end,FrameState.zero(state(end).space()));
        }));
        steps.add(until(() -> shift[0].isDone()));
        steps.add(until(() -> end.getEnderDragonFight()!=null));
        steps.add(once(() -> {
            c.assertTrue(shift[0].join().ok() && data[0].equals(end.getEnderDragonFight().toData()),"logical origin resumes the same durable fight state");
            disconnect(server,p[0]);
            restoreDistances.run();
        }));
        run(c,steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restoreDistances.run(); throw failure; }
        }).toList());
    }

    private static final class CapturedConnection extends ClientConnection {
        final List<Float> credits=new ArrayList<>();
        int respawns;
        CapturedConnection(){super(NetworkSide.SERVERBOUND);}
        @Override public void send(Packet<?> packet,PacketCallbacks callbacks){
            if(packet instanceof GameStateChangeS2CPacket state&&state.getReason()==GameStateChangeS2CPacket.GAME_WON)credits.add(state.getValue());
            if(packet instanceof PlayerRespawnS2CPacket)respawns++;
        }
    }
    private static ServerPlayerEntity capturedPlayer(MinecraftServer server,ServerWorld world,String name,CapturedConnection connection){
        var player=new ServerPlayerEntity(server,world,new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),name));
        server.getPlayerManager().onPlayerConnect(connection,player);
        return player;
    }
    private static void assertCredits(TestContext c,ServerPlayerEntity player,CapturedConnection connection,float value,int count){
        c.assertTrue(connection.credits.size()==count&&connection.credits.get(count-1)==value,"native GAME_WON sends first1/repeat0 exactly once");
        c.assertTrue(player.notInAnyWorld&&!player.getServerWorld().getPlayers().contains(player),"native credits remove the waiting player from the world");
        var nbt=new net.minecraft.nbt.NbtCompound();player.writeNbt(nbt);
        c.assertTrue(nbt.getBoolean("seenCredits"),"native player NBT persists seenCredits");
    }
    private static void nativeCreditsControl(TestContext c,MinecraftServer server){
        var connection=new CapturedConnection();
        var nativeEnd=server.getWorld(World.END);var nativeOverworld=server.getWorld(World.OVERWORLD);
        var player=capturedPlayer(server,nativeEnd,"CreditsNativeControl",connection);
        player.teleport(nativeEnd,100.5,80,0.5,0,0);player.changeGameMode(GameMode.SURVIVAL);
        for(int pass=0;pass<2;pass++){
            player.moveToWorld(nativeOverworld);
            assertCredits(c,player,connection,pass==0?1.0f:0.0f,pass+1);
            var handler=player.networkHandler;var before=player;
            handler.onClientStatus(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.PERFORM_RESPAWN));
            player=handler.player;
            c.assertTrue(player!=before&&player.getUuid().equals(before.getUuid())&&player.getServerWorld()==nativeOverworld,
                    "literal native End control completes real ClientStatus respawn replacement");
            if(pass==0)player.teleport(nativeEnd,100.5,80,0.5,0,0);
        }
        disconnect(server,player);
    }

    private static void enterNetherPortal(ServerPlayerEntity player) {
        ServerWorld source = player.getServerWorld();
        player.setPortalCooldown(0);
        for(int tick=0;tick<=player.getMaxNetherPortalTime()+1 && player.getWorld()==source;tick++) {
            BlockPos pos = player.getBlockPos();
            Blocks.NETHER_PORTAL.onEntityCollision(source.getBlockState(pos),source,pos,player);
            player.baseTick();
        }
    }
    private static void enterEndPortal(ServerPlayerEntity player) {
        ServerWorld source = player.getServerWorld();
        BlockPos pos = player.getBlockPos();
        source.setBlockState(pos,Blocks.END_PORTAL.getDefaultState());
        player.setPortalCooldown(0);
        Blocks.END_PORTAL.onEntityCollision(Blocks.END_PORTAL.getDefaultState(),source,pos,player);
    }
    private static boolean advancement(ServerPlayerEntity player, String path) {
        var advancement = player.getServer().getAdvancementLoader().get(new net.minecraft.util.Identifier("minecraft", path));
        if (advancement == null) throw new IllegalStateException("Missing native advancement " + path);
        return player.getAdvancementTracker().getProgress(advancement).isDone();
    }
}
