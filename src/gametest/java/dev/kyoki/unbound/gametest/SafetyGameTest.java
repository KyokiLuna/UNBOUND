package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.gameplay.GameplayAddresses;
import dev.kyoki.unbound.safety.SafetyEvents;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Native void dispatch, a real fifteen-second fall, real recall and permission-zero death escape. */
public final class SafetyGameTest implements FabricGameTest {
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void voidPolicy(TestContext c) {
        if(skip(c,"voidPolicy","single","verify"))return;
        ServerWorld world=flat(c);
        ServerPlayerEntity[] player=new ServerPlayerEntity[1];
        GameplayPosition[] safe=new GameplayPosition[1];
        long[] began=new long[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] recall=new CompletableFuture[1];
        run(c,List.of(
                once(()->{
                    var vanilla=EntityType.PIG.create(c.getWorld());
                    var logical=EntityType.PIG.create(world);
                    c.assertTrue(vanilla!=null&&logical!=null,"native living void controls");
                    vanilla.setPosition(0,c.getWorld().getBottomY()-80,0);
                    logical.setPosition(0,world.getBottomY()-80,0);
                    float initial=vanilla.getHealth();
                    vanilla.attemptTickInVoid();logical.attemptTickInVoid();
                    c.assertTrue(vanilla.getHealth()<initial,"vanilla living void damage must remain enabled");
                    c.assertTrue(logical.getHealth()==initial,"UNBOUND living void damage must be disabled");
                    var ordinaryItem=new ItemEntity(c.getWorld(),0,c.getWorld().getBottomY()-80,0,new ItemStack(Items.STICK));
                    var logicalItem=new ItemEntity(world,0,world.getBottomY()-80,0,new ItemStack(Items.STICK));
                    ordinaryItem.attemptTickInVoid();logicalItem.attemptTickInVoid();
                    c.assertTrue(ordinaryItem.isRemoved()&&!logicalItem.isRemoved(),"generic entity discard follows the same dimension-only policy");
                    vanilla.discard();logical.discard();ordinaryItem.discard();logicalItem.discard();
                    world.setBlockState(new BlockPos(48,99,48),Blocks.STONE.getDefaultState());
                    player[0]=player(world.getServer(),world,"Phase5VoidRecall",48.5,100,48.5);
                    player[0].setOnGround(true);
                    safe[0]=TeleportService.position(player[0]);
                }),
                until(()->world.getServer().getTicks()%20==0),
                once(()->{
                    player[0].setOnGround(true);
                    SafetyEvents.tick(player[0]); // Actual safe-ground recording path, backed by a real solid floor.
                    player[0].teleport(world,48.5,world.getBottomY()-80,48.5,0,0);
                    player[0].setOnGround(false);player[0].setVelocity(0,-1,0);
                    began[0]=world.getServer().getTicks();
                    SafetyEvents.tick(player[0]);
                }),
                ()->{
                    c.assertTrue(player[0].isAlive(),"player must survive the real empty-space fall");
                    return world.getServer().getTicks()-began[0]>=299;
                },
                once(()->c.assertTrue(SafetyEvents.offers(player[0].getUuid())==0,"recall must not be offered before15seconds")),
                until(()->SafetyEvents.offers(player[0].getUuid())>0),
                once(()->{
                    long elapsed=world.getServer().getTicks()-began[0];
                    c.assertTrue(elapsed>=300&&elapsed<=302,"offer uses configured300ticks (one native event tick tolerance), got "+elapsed);
                    recall[0]=SafetyEvents.recall(player[0]);
                }),
                awaitFuture(recall),
                once(()->{
                    c.assertTrue(recall[0].join().ok(),"recall must resolve its durably stored logical safe point");
                    c.assertTrue(TeleportService.position(player[0]).equals(safe[0]),"recall returns the exact logical safe position");
                    player[0].setPosition(48.5,world.getBottomY()-80,48.5);
                    player[0].setVelocity(new Vec3d(0,-1,0));player[0].setOnGround(false);
                    int result=world.getServer().getCommandManager().executeWithPrefix(player[0].getCommandSource(),"unbound unstick");
                    c.assertTrue(result==1&&player[0].isDead(),"permission-zero unstick works mid-fall");
                    disconnect(world.getServer(),player[0]);
                })
        ));
    }

    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void namedChartSafeGroundAndRecall(TestContext c) {
        if (skip(c, "namedChartSafeGroundAndRecall", "single", "verify")) return;
        var world = flat(c);
        var server = world.getServer();
        var space = state(world).space();
        var ordinary = GameplayPosition.blocks(space, ExactInteger.of(48), ExactInteger.of(100), ExactInteger.of(48));
        var named = GameplayPosition.blocks(space, ExactInteger.parse("TREE(3)-37"), ExactInteger.of(100), ExactInteger.of(48));
        var connected = new ServerPlayerEntity[1];
        @SuppressWarnings("unchecked") CompletableFuture<TeleportService.Result>[] travel = new CompletableFuture[1];
        run(c, List.of(
                once(() -> {
                    connected[0] = player(server, world, "NamedRecall", 48, 100, 48);
                    connected[0].setNoGravity(true);
                    SafetyEvents.remember(connected[0], ordinary);
                    travel[0] = TeleportService.teleport(connected[0], named);
                }),
                awaitFuture(travel),
                once(() -> {
                    c.assertTrue(travel[0].join().ok() && named.equals(TeleportService.position(connected[0])),
                            "native travel must reach the named chart before checking safe ground");
                    world.setBlockState(connected[0].getBlockPos().down(), Blocks.STONE.getDefaultState());
                }),
                until(() -> server.getTicks() % 20 == 0),
                () -> {
                    var player = connected[0];
                    player.setOnGround(true);
                    SafetyEvents.tick(player);
                    var file = server.getSavePath(WorldSavePath.ROOT).resolve("unbound-recall").resolve(player.getUuid() + ".json");
                    var places = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonArray();
                    c.assertTrue(places.size() == 2, "the grounded server tick must persist both safe spots");
                    c.assertTrue(ordinary.equals(GameplayAddresses.decode(server, places.get(0).getAsJsonObject()))
                                    && named.equals(GameplayAddresses.decode(server, places.get(1).getAsJsonObject())),
                            "the recall file must retain both exact chart identities");
                    player.setNoGravity(false);
                    player.teleport(world, player.getX(), world.getBottomY() - 80, player.getZ(), 0, 0);
                    player.setOnGround(false);
                    player.setVelocity(0, -1, 0);
                    return true;
                },
                until(() -> SafetyEvents.offers(connected[0].getUuid()) > 0),
                once(() -> travel[0] = SafetyEvents.recall(connected[0])),
                awaitFuture(travel),
                once(() -> {
                    c.assertTrue(travel[0].join().ok() && named.equals(TeleportService.position(connected[0])),
                            "recall from the named chart must select its own exact safe spot");
                    disconnect(server, connected[0]);
                })
        ));
    }

    private static Step awaitFuture(CompletableFuture<?>[] value){return ()->value[0]!=null&&value[0].isDone();}
}
