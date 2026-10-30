package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.EntityTransit;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkStatus;

/** A native passenger tree crosses a real JVM restart while the destination is still outside the active window. */
public final class EntityTransitGameTest implements FabricGameTest {
    private static final UUID ROOT=UUID.nameUUIDFromBytes("P5TransitBoat".getBytes(StandardCharsets.UTF_8));
    private static final UUID RIDER=UUID.nameUUIDFromBytes("P5TransitPig".getBytes(StandardCharsets.UTF_8));
    private static final ChunkPos CHUNK=new ChunkPos(17,19);
    private static final ChunkTicketType<ChunkPos> KEEP=ChunkTicketType.create("unbound_entity_transit_fixture",java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static ServerEntityManager<Entity> manager(ServerWorld world){return ((ServerEntityAccess)world).unbound$entityManager();}
    private static FrameState source(ServerWorld world){return FrameState.zero(state(world).space()).moved(BigInteger.valueOf(7_629_394),BigInteger.valueOf(-7_629_394),BigInteger.ZERO);}
    private static FrameState target(ServerWorld world){return source(world).moved(BigInteger.valueOf(100_000_000),BigInteger.ZERO,BigInteger.ZERO);}
    private static GameplayPosition destination(ServerWorld world){var frame=target(world);return GameplayPosition.capture(frame.space(),frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ(),280.5,100,312.5);}
    private static void retain(ServerWorld world){world.getChunkManager().addTicket(KEEP,CHUNK,2,CHUNK);world.getChunk(CHUNK.x,CHUNK.z,ChunkStatus.FULL,true);}
    private static void release(ServerWorld world){world.getChunkManager().removeTicket(KEEP,CHUNK,2,CHUNK);}
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void entityTransitWrite(TestContext c) {
        if(skip(c,"entityTransitWrite","write"))return;
        ServerWorld world=flat(c);
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move=new CompletableFuture[1];
        @SuppressWarnings("unchecked") CompletableFuture<dev.kyoki.unbound.gameplay.TeleportService.Result>[] send=new CompletableFuture[1];
        run(c,List.of(
                once(()->move[0]=engine(world).requestUnoccupied(world,source(world))),
                ()->move[0].isDone(),
                once(()->{c.assertTrue(move[0].join().ok(),"select real far entity source window");retain(world);}),
                ()->manager(world).isLoaded(CHUNK.toLong())&&manager(world).shouldTick(CHUNK),
                once(()->{
                    BoatEntity boat=EntityType.BOAT.create(world);PigEntity pig=EntityType.PIG.create(world);
                    c.assertTrue(boat!=null&&pig!=null,"native root and passenger");
                    boat.setUuid(ROOT);boat.setPosition(280.5,100,312.5);boat.setNoGravity(true);boat.setCustomName(Text.literal("TransitRoot"));
                    pig.setUuid(RIDER);pig.setPosition(280.5,100.5,312.5);pig.setNoGravity(true);pig.setAiDisabled(true);pig.setCustomName(Text.literal("TransitRider"));
                    c.assertTrue(pig.startRiding(boat,true),"native passenger relationship");
                    c.assertTrue(world.spawnNewEntityAndPassengers(boat),"native source tree admission");
                    c.assertTrue(manager(world).has(ROOT)&&manager(world).has(RIDER),"both source UUIDs really registered");
                    send[0]=EntityTransit.send(boat,destination(world));
                }),
                ()->send[0].isDone(),
                once(()->{
                    c.assertTrue(send[0].join().ok(),"native source clean proof must succeed: "+send[0].join().message());
                    c.assertTrue(EntityTransit.ready(world.getServer(),ROOT),"exact target and native passenger NBT remain durably queued for the next JVM");
                    c.assertFalse(manager(world).has(ROOT)||manager(world).has(RIDER),"no source UUID remains live");
                    c.assertTrue(state(world).equals(source(world)),"remote mob delivery never moves the player's active frame");
                    release(world);
                })
        ));
    }
    @GameTest(templateName=FabricGameTest.EMPTY_STRUCTURE,tickLimit=2000000)
    public void entityTransitVerify(TestContext c) {
        if(skip(c,"entityTransitVerify","verify"))return;
        ServerWorld world=flat(c);
        java.util.concurrent.atomic.AtomicInteger failedBoundary=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean sameAdmissionTurn=new java.util.concurrent.atomic.AtomicBoolean(true);
        int[] admittedAt={-1},reloadWait={0};
        @SuppressWarnings("unchecked") CompletableFuture<RebaseEngine.Result>[] move=new CompletableFuture[1];
        run(c,List.of(
                once(()->{
                    c.assertTrue(EntityTransit.ready(world.getServer(),ROOT),"a new JVM recovers its still-dormant native entity mailbox");
                    c.assertTrue(state(world).equals(source(world)),"restart retains the source frame");
                    retain(world);
                }),
                ()->manager(world).isLoaded(CHUNK.toLong()),
                once(()->{
                    var stale=EntityType.BOAT.create(world);c.assertTrue(stale!=null,"native stale-copy admission probe");
                    stale.setUuid(ROOT);stale.setPosition(280.5,100,312.5);
                    c.assertFalse(world.spawnEntity(stale),"in-flight UUID is rejected before native registration after restart");stale.discard();
                    release(world);move[0]=engine(world).requestUnoccupied(world,target(world));
                }),
                ()->move[0].isDone(),
                once(()->{
                    c.assertTrue(move[0].join().ok(),"select the dormant logical destination");
                    dev.kyoki.unbound.frame.FaultInjector.arm(boundary->{
                        if(boundary.equals("entity-transit-destination-admitted")) {
                            admittedAt[0]=world.getServer().getTicks();
                            if(failedBoundary.compareAndSet(0,1))throw new IllegalStateException("injected failure after native passenger admission");
                        }
                        if(boundary.equals("entity-transit-destination-verified")) {
                            sameAdmissionTurn.set(sameAdmissionTurn.get()&&admittedAt[0]==world.getServer().getTicks());
                            if(failedBoundary.compareAndSet(1,2))throw new IllegalStateException("injected failure after destination persistence proof, before commit");
                        }
                    });
                    retain(world);
                }),
                ()->failedBoundary.get()>=1&&!manager(world).has(ROOT)&&!manager(world).has(RIDER),
                once(()->c.assertTrue(EntityTransit.ready(world.getServer(),ROOT),"failed native admission retains the source-clean durable mailbox and removes every partial UUID before retry")),
                ()->failedBoundary.get()==2&&!manager(world).has(ROOT)&&!manager(world).has(RIDER),
                once(()->{
                    dev.kyoki.unbound.frame.FaultInjector.disarm();
                    c.assertTrue(sameAdmissionTurn.get(),"destination readback and commit stay in the native admission turn, before any entity tick or player interaction");
                    c.assertTrue(EntityTransit.ready(world.getServer(),ROOT),"a failure after native persistence proof also retains the WAL and removes all uncommitted UUIDs before retry");
                }),
                ()->!EntityTransit.pending(world.getServer(),ROOT)&&world.getEntity(ROOT)!=null,
                once(()->{
                    assertTree(c,world);
                    // Revisit both stores after commit: a source duplicate must not appear after the WAL is gone.
                    release(world);move[0]=engine(world).requestUnoccupied(world,source(world));
                }),
                ()->move[0].isDone(),
                once(()->{c.assertTrue(move[0].join().ok(),"unload delivered native tree and revisit its old source");retain(world);}),
                ()->manager(world).isLoaded(CHUNK.toLong()),
                once(()->{
                    c.assertFalse(manager(world).has(ROOT)||manager(world).has(RIDER),"native saved source remains free of both UUIDs after journal deletion");
                    release(world);move[0]=engine(world).requestUnoccupied(world,target(world));
                }),
                ()->move[0].isDone(),
                once(()->{c.assertTrue(move[0].join().ok(),"reload the actual saved destination tree");retain(world);}),
                ()->{
                    boolean loaded=manager(world).isLoaded(CHUNK.toLong())&&manager(world).shouldTick(CHUNK);
                    c.assertTrue(loaded||++reloadWait[0]<=1200,"destination entity load stalled: loaded="+manager(world).isLoaded(CHUNK.toLong())+", ticking="+manager(world).shouldTick(CHUNK)+", rootRegistered="+manager(world).has(ROOT)+", riderRegistered="+manager(world).has(RIDER)+", rootVisible="+(world.getEntity(ROOT)!=null)+", frame="+state(world).toJson());
                    return loaded;
                },
                once(()->{
                    assertTree(c,world);
                    c.assertFalse(EntityTransit.pending(world.getServer(),ROOT),"only native destination persistence proof permits journal deletion");
                    for(Entity entity:world.getEntity(ROOT).streamPassengersAndSelf().toList())entity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
                    manager(world).flush();release(world);
                })
        ));
    }
    private static void assertTree(TestContext c,ServerWorld world) {
        Entity boat=world.getEntity(ROOT);
        c.assertTrue(boat instanceof BoatEntity,"native vehicle type and UUID survive mailbox restart");
        c.assertTrue(boat.getCustomName()!=null&&boat.getCustomName().getString().equals("TransitRoot"),"native root custom state survives");
        c.assertTrue(boat.getPassengerList().size()==1&&boat.getPassengerList().get(0).getUuid().equals(RIDER),"native passenger identity and riding relationship survive");
        c.assertTrue(boat.getPassengerList().get(0).getCustomName()!=null&&boat.getPassengerList().get(0).getCustomName().getString().equals("TransitRider"),"native passenger custom state survives");
        c.assertTrue(Math.abs(boat.getX()-280.5)<1e-9&&Math.abs(boat.getZ()-312.5)<1e-9,"logical target projects to exact bounded native position");
    }
}
