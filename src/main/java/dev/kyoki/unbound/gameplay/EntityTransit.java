package dev.kyoki.unbound.gameplay;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.ServerEntityAccess;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.entity.EntityLike;
import net.minecraft.world.storage.ChunkDataAccess;
import net.minecraft.world.storage.ChunkDataList;

/** Durable native-entity mailbox. Remote destinations wait for an active window instead of moving another player's frame. */
public final class EntityTransit {
    public interface Storage<T extends EntityLike> { ChunkDataAccess<T> unbound$transitStorage(); List<T> unbound$transitEntities(); }
    private enum Phase { PREPARED, SOURCE_CLEAN, COMMITTED }
    private static final Map<MinecraftServer,Map<UUID,Mail>> MAIL=new WeakHashMap<>();
    private static final ThreadLocal<Set<UUID>> DELIVERING=ThreadLocal.withInitial(Set::of);
    private static final class Mail {
        final UUID root;
        final GameplayPosition source;
        GameplayPosition target;
        LogicalEndGateways.Transfer gateway;
        final FrameState from;
        final List<ChunkPos> sourceChunks;
        final NbtCompound entity;
        final Set<UUID> members;
        Phase phase;
        boolean busy;
        long retryAfter;
        Mail(UUID root,GameplayPosition source,GameplayPosition target,FrameState from,List<ChunkPos> chunks,NbtCompound entity,Set<UUID> members,Phase phase){
            this.root=root;this.source=source;this.target=target;this.from=from;this.sourceChunks=List.copyOf(chunks);this.entity=entity.copy();this.members=Set.copyOf(members);this.phase=phase;
        }
    }
    private EntityTransit() { }
    public static void register() {
        LogicalEndGateways.remoteEntityTravel(EntityTransit::sendGateway);
        ServerTickEvents.END_SERVER_TICK.register(server->{if(server.getTicks()%20==0)tick(server);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->MAIL.remove(server));
    }
    public static boolean pending(MinecraftServer server,UUID root){return records(server).containsKey(root);}
    public static boolean ready(MinecraftServer server,UUID root){Mail mail=records(server).get(root);return mail!=null&&mail.phase==Phase.SOURCE_CLEAN;}
    /** Runs before native addEntity registers a UUID, including hidden chunks and restart loads. */
    public static boolean suppress(Entity entity) {
        if(!(entity.getWorld() instanceof ServerWorld world)||!RebaseEngine.isUnbound(world.getRegistryKey())||DELIVERING.get().contains(entity.getUuid()))return false;
        for(Mail mail:records(world.getServer()).values())if(mail.phase!=Phase.COMMITTED&&mail.members.contains(entity.getUuid()))return true;
        return false;
    }
    public static CompletableFuture<TeleportService.Result> send(Entity requested,GameplayPosition target) { return send(requested,target,null); }
    public static CompletableFuture<TeleportService.Result> sendGateway(Entity entity,LogicalEndGateways.Transfer gateway) { return send(entity,gateway.exit(),gateway); }
    private static CompletableFuture<TeleportService.Result> send(Entity requested,GameplayPosition target,LogicalEndGateways.Transfer gateway) {
        Entity root=requested.getRootVehicle();
        if(!(root.getWorld() instanceof ServerWorld world)||!RebaseEngine.isUnbound(world.getRegistryKey()))return refused("Entity mailbox requires a logical source dimension.");
        ServerWorld destination=world(world.getServer(),target);
        if(destination==null||!RebaseEngine.isUnbound(destination.getRegistryKey())||RebaseEngine.of(world.getServer()).frameOf(destination)==null)
            return refused("Entity mailbox requires an available logical destination dimension.");
        if(RebaseEngine.of(world.getServer()).anyBusy())return refused("A frame transition is already running.");
        List<Entity> members=root.streamPassengersAndSelf().toList();
        if(members.stream().anyMatch(ServerPlayerEntity.class::isInstance))return refused("Use a player gateway transfer after dismounting this vehicle.");
        Map<UUID,Mail> records=records(world.getServer());
        if(members.stream().anyMatch(e->records.values().stream().anyMatch(m->m.members.contains(e.getUuid()))))return refused("This entity already has a pending logical transfer.");
        ServerEntityManager<Entity> manager=manager(world);
        var chunks=new java.util.LinkedHashSet<ChunkPos>();
        for(Entity member:members)chunks.add(member.getChunkPos());
        if(chunks.stream().anyMatch(p->!manager.isLoaded(p.toLong())))return refused("Source entity data is still loading; try the gateway again.");
        NbtCompound nbt=new NbtCompound();
        if(!root.saveSelfNbt(nbt))return refused("The native entity cannot be saved for travel.");
        FrameState frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
        GameplayPosition source=GameplayPosition.capture(frame.space(),frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ(),root.getX(),root.getY(),root.getZ());
        Set<UUID> ids=new HashSet<>();members.forEach(e->ids.add(e.getUuid()));
        try { if(!savedIds(nbt).equals(ids))return refused("Native save omitted a passenger; the original tree remains untouched."); }
        catch(IOException malformed){return refused("Native passenger save is invalid: "+malformed.getMessage());}
        Mail mail=new Mail(root.getUuid(),source,target,frame,new ArrayList<>(chunks),nbt,ids,Phase.PREPARED);
        mail.gateway=gateway;
        try{save(world.getServer(),mail);}catch(IOException|RuntimeException failure){return refused("Could not write the entity travel journal: "+failure.getMessage());}
        records.put(mail.root,mail); // From this durable boundary onward stale native copies are suppressed.
        for(Entity member:members)member.remove(Entity.RemovalReason.CHANGED_DIMENSION);
        CompletableFuture<TeleportService.Result> result=new CompletableFuture<>();
        cleanSource(world,mail,result);
        return result;
    }
    private static void tick(MinecraftServer server) {
        for(Mail mail:new ArrayList<>(records(server).values())) {
            if(mail.busy||server.getTicks()<mail.retryAfter)continue;
            if(mail.phase==Phase.COMMITTED){forget(server,mail);continue;}
            ServerWorld source=world(server,mail.source);
            if(mail.phase==Phase.PREPARED) {
                if(source!=null&&matches(source,mail.from)&&mail.sourceChunks.stream().allMatch(p->manager(source).isLoaded(p.toLong())))cleanSource(source,mail,null);
                continue;
            }
            ServerWorld destination=world(server,mail.target);
            if(destination==null||RebaseEngine.of(server).anyBusy())continue;
            FrameState frame=RebaseEngine.of(server).frameOf(destination).state();
            try {
                var local=mail.target.project(frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ());
                if(local.y()<destination.getBottomY()||local.y()>=destination.getTopY()
                        ||Math.abs(local.x())>=dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                        ||Math.abs(local.z())>=dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                        ||Math.abs(local.y())>=dev.kyoki.unbound.spatial.FrameConstants.Y_REBASE_THRESHOLD_BLOCKS)continue;
                ChunkPos at=new ChunkPos(net.minecraft.util.math.BlockPos.ofFloored(local.x(),local.y(),local.z()));
                if(!manager(destination).isLoaded(at.toLong()))continue;
                deliver(destination,mail,frame,at,local.x(),local.y(),local.z());
            }catch(IllegalArgumentException outside){/* A remote logical destination remains durable and dormant. */}
        }
    }
    private static void cleanSource(ServerWorld world,Mail mail,CompletableFuture<TeleportService.Result> result) {
        if(mail.busy)return;
        mail.busy=true;
        try {
            manager(world).flush(); // Native flush awaits all entity IO and fsyncs its pager.
            var reads=new ArrayList<CompletableFuture<ChunkDataList<Entity>>>();
            for(ChunkPos pos:mail.sourceChunks)reads.add(storage(world).readChunkData(pos));
            CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new)).whenComplete((ignored,error)->world.getServer().execute(()->{
                try {
                    if(error!=null)throw new IOException("Could not verify source entity data",error);
                    if(!matches(world,mail.from))throw new IOException("Source frame moved before removal verification");
                    for(var read:reads)if(read.join().stream().anyMatch(e->mail.members.contains(e.getUuid())))
                        throw new IOException("A stale source UUID is still present in native saved entity data");
                    mail.phase=Phase.SOURCE_CLEAN;
                    try{save(world.getServer(),mail);}catch(IOException|RuntimeException failure){mail.phase=Phase.PREPARED;throw failure;}
                    if(result!=null)result.complete(new TeleportService.Result(true,"Entity queued at its exact logical destination."));
                }catch(IOException|RuntimeException failure){fail(mail,"source verification",failure,result);}
                finally{mail.busy=false;}
            }));
        }catch(RuntimeException failure){mail.busy=false;fail(mail,"source flush",failure,result);}
    }
    private static void deliver(ServerWorld world,Mail mail,FrameState frame,ChunkPos at,double x,double y,double z) {
        mail.busy=true;
        try {
            if(manager(world).has(mail.root))throw new IllegalStateException("Destination already has the pending UUID");
            if(mail.gateway!=null) {
                var landing=LogicalEndGateways.resolve(world,mail.gateway);
                mail.target=landing.exit();
                mail.gateway=new LogicalEndGateways.Transfer(mail.gateway.source(),mail.target,false,mail.gateway.exact());
                save(world.getServer(),mail); // Resolved routing must survive a crash before entity admission.
                x=landing.position().getX()+0.5;y=landing.position().getY();z=landing.position().getZ()+0.5;
                at=new ChunkPos(landing.position());
                if(!manager(world).isLoaded(at.toLong())){mail.busy=false;return;}
            }
            var old=mail.entity.getList("Pos",6);
            double dx=x-old.getDouble(0),dy=y-old.getDouble(1),dz=z-old.getDouble(2);
            Entity root=EntityType.loadEntityWithPassengers(mail.entity.copy(),world,entity->{
                entity.refreshPositionAndAngles(entity.getX()+dx,entity.getY()+dy,entity.getZ()+dz,entity.getYaw(),entity.getPitch());
                entity.resetPortalCooldown();return entity;
            });
            if(root==null)throw new IllegalStateException("Native entity/passenger restoration failed");
            Set<UUID> restoredIds=new HashSet<>();root.streamPassengersAndSelf().forEach(e->restoredIds.add(e.getUuid()));
            if(!restoredIds.equals(mail.members))throw new IllegalStateException("Native restoration omitted a passenger");
            DELIVERING.set(mail.members);
            try{if(!world.spawnNewEntityAndPassengers(root))throw new IllegalStateException("Native destination UUID admission failed");}
            finally{DELIVERING.remove();}
            dev.kyoki.unbound.frame.FaultInjector.boundary("entity-transit-destination-admitted");
            manager(world).flush();
            // Native readback decodes through an entity-deserializer mailbox backed by the
            // server executor (ServerWorld:227; EntityChunkDataAccess:46,52-73). Native
            // awaitAll:116-118 waits for IO, then directly drains only that mailbox. Do not join
            // first or pump general server tasks: the uncommitted tree must not tick or interact.
            var read=storage(world).readChunkData(at);
            storage(world).awaitAll(false);
            var saved=read.join();
            if(!matches(world,frame))throw new IOException("Destination frame moved before persistence verification");
            var counts=new HashMap<UUID,Integer>();
            // EntityType.streamFromNbt:579-588 already emits every root and passenger once.
            saved.stream().forEach(e->{if(mail.members.contains(e.getUuid()))counts.merge(e.getUuid(),1,Integer::sum);});
            for(UUID member:mail.members)if(counts.getOrDefault(member,0)!=1)throw new IOException("Destination UUID count is not exactly1: "+member+" count="+counts.getOrDefault(member,0));
            dev.kyoki.unbound.frame.FaultInjector.boundary("entity-transit-destination-verified");
            mail.phase=Phase.COMMITTED;
            try{save(world.getServer(),mail);}catch(IOException|RuntimeException failure){mail.phase=Phase.SOURCE_CLEAN;throw failure;}
            forget(world.getServer(),mail);
        }catch(IOException|RuntimeException failure){rollback(world,mail);fail(mail,"destination restoration or verification",failure,null);}
        finally{mail.busy=false;}
    }
    /** A partial native admission is uncommitted. Remove every cached member before a later retry. */
    @SuppressWarnings("unchecked") private static void rollback(ServerWorld world,Mail mail) {
        try {
            for(Entity entity:((Storage<Entity>)(Object)manager(world)).unbound$transitEntities())
                if(mail.members.contains(entity.getUuid()))entity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            manager(world).flush();
            mail.retryAfter=world.getServer().getTicks()+100L;
        }catch(RuntimeException cleanupFailure) {
            // The journal remains authoritative on restart; do not repeat a broken IO/admission loop.
            mail.retryAfter=Long.MAX_VALUE;
            Unbound.LOGGER.error("UNBOUND: partial entity transit cleanup failed; restart recovery retains {}",mail.root,cleanupFailure);
        }
    }
    private static Set<UUID> savedIds(NbtCompound entity)throws IOException {
        if(!entity.containsUuid("UUID"))throw new IOException("Saved native entity has no UUID");
        Set<UUID> ids=new HashSet<>();ids.add(entity.getUuid("UUID"));
        var passengers=entity.getList("Passengers",10);
        for(int i=0;i<passengers.size();i++)for(UUID id:savedIds(passengers.getCompound(i)))if(!ids.add(id))throw new IOException("Duplicate native passenger UUID");
        return ids;
    }
    private static boolean matches(ServerWorld world,FrameState expected){return RebaseEngine.of(world.getServer()).frameOf(world).state().equals(expected);}
    private static ServerWorld world(MinecraftServer server,GameplayPosition point){return server.getWorld(RegistryKey.of(RegistryKeys.WORLD,new Identifier(point.space().value())));}
    private static ServerEntityManager<Entity> manager(ServerWorld world){return ((ServerEntityAccess)world).unbound$entityManager();}
    @SuppressWarnings("unchecked") private static ChunkDataAccess<Entity> storage(ServerWorld world){return ((Storage<Entity>)(Object)manager(world)).unbound$transitStorage();}
    private static CompletableFuture<TeleportService.Result> refused(String message){return CompletableFuture.completedFuture(new TeleportService.Result(false,message));}
    private static void fail(Mail mail,String operation,Exception failure,CompletableFuture<TeleportService.Result> result){
        Unbound.LOGGER.error("UNBOUND entity transit {} {} failed; durable journal retained",mail.root,operation,failure);
        if(result!=null)result.complete(new TeleportService.Result(false,"Entity is safely retained in its travel journal: "+failure.getMessage()));
    }
    private static Path directory(MinecraftServer server){return server.getSavePath(WorldSavePath.ROOT).resolve("unbound-entity-transit");}
    private static Path file(MinecraftServer server,UUID root){return directory(server).resolve(root+".json");}
    private static void forget(MinecraftServer server,Mail mail){
        try{AtomicFiles.delete(file(server,mail.root));records(server).remove(mail.root);}
        catch(IOException failure){Unbound.LOGGER.error("UNBOUND: committed entity journal cleanup deferred for {}",mail.root,failure);}
    }
    private static Map<UUID,Mail> records(MinecraftServer server) {
        Map<UUID,Mail> existing=MAIL.get(server);if(existing!=null)return existing;
        var found=new LinkedHashMap<UUID,Mail>();
        Path directory=directory(server);
        if(Files.exists(directory))try(var files=Files.list(directory)){
            for(Path file:files.filter(p->p.getFileName().toString().endsWith(".json")).sorted().toList()){
                Mail mail=read(server,file);
                if(!file.getFileName().toString().equals(mail.root+".json")||found.put(mail.root,mail)!=null)throw new IOException("Invalid entity transit journal identity"+file);
            }
        }catch(IOException|RuntimeException failure){throw new IllegalStateException("Cannot recover entity transit journals",failure);}
        MAIL.put(server,found);return found;
    }
    private static void save(MinecraftServer server,Mail mail)throws IOException {
        var out=new JsonObject();out.addProperty("version",1);out.addProperty("root",mail.root.toString());out.addProperty("phase",mail.phase.name());
        out.add("source",GameplayAddresses.encode(server,mail.source));out.add("target",GameplayAddresses.encode(server,mail.target));out.add("frame",JsonParser.parseString(mail.from.toJson(server.getSavePath(WorldSavePath.ROOT))));
        if(mail.gateway!=null){var gateway=new JsonObject();gateway.add("source",GameplayAddresses.encode(server,mail.gateway.source()));gateway.addProperty("discover",mail.gateway.discover());gateway.addProperty("exact",mail.gateway.exact());out.add("gateway",gateway);}
        JsonArray chunks=new JsonArray();for(ChunkPos pos:mail.sourceChunks){JsonArray pair=new JsonArray();pair.add(pos.x);pair.add(pos.z);chunks.add(pair);}out.add("source_chunks",chunks);
        JsonArray ids=new JsonArray();mail.members.stream().map(UUID::toString).sorted().forEach(ids::add);out.add("members",ids);
        var bytes=new ByteArrayOutputStream();try(var data=new DataOutputStream(bytes)){NbtIo.write(mail.entity,data);}out.addProperty("entity",Base64.getEncoder().encodeToString(bytes.toByteArray()));
        AtomicFiles.write(file(server,mail.root),new Gson().toJson(out));
    }
    private static Mail read(MinecraftServer server,Path file)throws IOException {
        JsonObject data=JsonParser.parseString(AtomicFiles.read(file)).getAsJsonObject();
        if(data.get("version").getAsInt()!=1)throw new IOException("Unknown entity transit version");
        UUID root=UUID.fromString(data.get("root").getAsString());var ids=new HashSet<UUID>();for(var id:data.getAsJsonArray("members"))if(!ids.add(UUID.fromString(id.getAsString())))throw new IOException("Duplicate entity transit UUID");
        var chunks=new ArrayList<ChunkPos>();for(var pair:data.getAsJsonArray("source_chunks")){var p=pair.getAsJsonArray();chunks.add(new ChunkPos(p.get(0).getAsInt(),p.get(1).getAsInt()));}
        NbtCompound entity;try(var in=new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data.get("entity").getAsString())))){entity=NbtIo.read(in);}
        if(entity==null||!entity.containsUuid("UUID")||!entity.getUuid("UUID").equals(root)||!ids.contains(root)||chunks.isEmpty()||!savedIds(entity).equals(ids))throw new IOException("Invalid native entity transit payload");
        Mail mail=new Mail(root,GameplayAddresses.decode(server,data.getAsJsonObject("source")),GameplayAddresses.decode(server,data.getAsJsonObject("target")),FrameState.fromJson(data.getAsJsonObject("frame").toString(),server.getSavePath(WorldSavePath.ROOT)),chunks,entity,ids,Phase.valueOf(data.get("phase").getAsString()));
        if(data.has("gateway")){var gateway=data.getAsJsonObject("gateway");mail.gateway=new LogicalEndGateways.Transfer(GameplayAddresses.decode(server,gateway.getAsJsonObject("source")),mail.target,gateway.get("discover").getAsBoolean(),gateway.get("exact").getAsBoolean());}
        return mail;
    }
}
