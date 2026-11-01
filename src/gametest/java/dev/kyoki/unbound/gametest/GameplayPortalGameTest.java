package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.boss.dragon.EnderDragonFight;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;

/** Actual block collisions and native portal creation, rather than only a coordinate transform. */
public class GameplayPortalGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalPortalTravel(TestContext c) {
        if (skip(c,"logicalPortalTravel","single","verify")) return;
        var server = c.getWorld().getServer();
        ServerWorld overworld = server.getWorld(PortalTravel.OVERWORLD), nether = server.getWorld(PortalTravel.NETHER), end = server.getWorld(PortalTravel.END);
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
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
            p[0] = player(server,overworld,"LogicalPortal",4,160,4);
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
            enterEndPortal(p[0]);
        }));
        steps.add(until(() -> p[0].getWorld()==overworld && !engine(overworld).anyBusy()));
        steps.add(once(() -> {
            var actual = TeleportService.position(p[0]);
            c.assertTrue(actual.x().absoluteBlock().subtract(home[0].x().absoluteBlock()).abs().compareTo(BigInteger.valueOf(2))<=0,"End exit resolves the far logical home");
            c.assertTrue(overworld.isSpaceEmpty(p[0]),"End exit is a safe native respawn position");
            disconnect(server,p[0]);
            restoreDistances.run();
        }));
        run(c,steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restoreDistances.run(); throw failure; }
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
