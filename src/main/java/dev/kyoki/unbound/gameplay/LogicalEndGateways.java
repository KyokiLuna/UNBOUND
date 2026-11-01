package dev.kyoki.unbound.gameplay;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.GatewayDirection;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.io.DataOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.DigestOutputStream;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.CompletableFuture;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.EndGatewayBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.gen.feature.EndGatewayFeatureConfig;

/** Exact gateway links; native bounded island/exit search runs after selecting its finite destination chart. */
public final class LogicalEndGateways {
    public static final String EXIT_TAG="unbound:gateway_exit";
    private static final SpaceId SELF_SPACE=new SpaceId("unbound:self");
    public interface TrackedGateway {
        GameplayPosition unbound$exit();
        void unbound$exit(GameplayPosition position,boolean exact);
        byte[] unbound$exitDescriptor();
        void unbound$exitDescriptor(byte[] descriptor);
        boolean unbound$selfRelative();
        void unbound$selfRelative(boolean selfRelative);
        boolean unbound$exact();
        void unbound$cooldown(int ticks);
        BlockPos unbound$setupExit(ServerWorld world,BlockPos direction);
        BlockPos unbound$bestExit(World world,BlockPos exit);
        void unbound$createPortal(ServerWorld world,BlockPos at,EndGatewayFeatureConfig config);
    }
    /** Registered by the generic durable entity mailbox; a remote mob never moves the player's global window. */
    public record Transfer(GameplayPosition source,GameplayPosition exit,boolean discover,boolean exact) { }
    public record Landing(GameplayPosition exit,BlockPos position) { }
    public interface RemoteEntityTravel { CompletableFuture<TeleportService.Result> send(Entity entity,Transfer transfer); }
    private static RemoteEntityTravel remoteEntityTravel;
    private LogicalEndGateways() { }
    public static void remoteEntityTravel(RemoteEntityTravel implementation){remoteEntityTravel=implementation;}
    public static void setExit(EndGatewayBlockEntity gateway,GameplayPosition target,boolean exact) {
        ((TrackedGateway)(Object)gateway).unbound$exit(target,exact);
        gateway.markDirty();
    }
    /** Native generated return gateways point into their own world, including independent cloned worlds. */
    public static void setSelfExit(EndGatewayBlockEntity gateway,GameplayPosition target,boolean exact) {
        setExit(gateway,new GameplayPosition(SELF_SPACE,target.x(),target.y(),target.z()),exact);
        ((TrackedGateway)(Object)gateway).unbound$selfRelative(true);
    }
    public static void write(EndGatewayBlockEntity gateway,NbtCompound nbt) {
        TrackedGateway access=(TrackedGateway)(Object)gateway;
        byte[] descriptor=access.unbound$exitDescriptor();if(descriptor==null)return;
        NbtCompound stored=new NbtCompound();stored.putInt("format",2);stored.putByteArray("position",descriptor);
        if(access.unbound$selfRelative())stored.putBoolean("self",true);
        nbt.put(EXIT_TAG,stored);
        nbt.remove("ExitPortal"); // A remote exact address has no meaningful native physical BlockPos.
    }
    public static void read(EndGatewayBlockEntity gateway,NbtCompound nbt) {
        if(nbt.contains(EXIT_TAG,NbtElement.COMPOUND_TYPE)) {
            NbtCompound stored=nbt.getCompound(EXIT_TAG);
            if(stored.getInt("format")==2)((TrackedGateway)(Object)gateway).unbound$exitDescriptor(stored.getByteArray("position"));
            else setExit(gateway,decode(stored),nbt.getBoolean("ExactTeleport"));
            ((TrackedGateway)(Object)gateway).unbound$selfRelative(stored.getBoolean("self"));
        }
    }
    public static void assigned(EndGatewayBlockEntity gateway,BlockPos physical,boolean exact) {
        if(dev.kyoki.unbound.worldgen.GenerationContext.current()!=null)return; // Feature config literals are projected explicitly after native generation.
        if(gateway.getWorld() instanceof ServerWorld world && RebaseEngine.isUnbound(world.getRegistryKey())) {
            var live=RebaseEngine.of(world.getServer()).frameOf(world);
            // Native NBT is already translated by storage. Bind it once, only after the
            // actual world/frame is known; a deferred custom descriptor always takes priority.
            if(live!=null)setExit(gateway,live.state().capture(physical.getX(),physical.getY(),physical.getZ()),exact);
        }
    }
    public static boolean tryTeleport(World rawWorld,BlockPos pos,BlockState state,Entity touching,EndGatewayBlockEntity gateway) {
        if(!(rawWorld instanceof ServerWorld world)||!RebaseEngine.isUnbound(world.getRegistryKey()))return false;
        if(gateway.needsCooldownBeforeTeleporting())return true;
        TrackedGateway access=(TrackedGateway)(Object)gateway;
        GameplayPosition source=capture(world,pos);
        GameplayPosition exit=linked(world,source,resolveExit(access.unbound$exit(),access.unbound$selfRelative(),source.space()));
        boolean discover=exit==null;
        if(discover&&!LogicalDimensionPredicates.matches(World.END,world.getRegistryKey())) {
            // Native unlinked gateways discover islands only in the End. Explicit links still work elsewhere.
            access.unbound$cooldown(40);
            world.addSyncedBlockEvent(pos,state.getBlock(),1,0);gateway.markDirty();
            return true;
        }
        if(discover)exit=GatewayDirection.initialExit(source);
        if(!source.space().equals(exit.space()))throw new IllegalArgumentException("An End gateway cannot link different dimensions");
        Transfer request=new Transfer(source,exit,discover,access.unbound$exact());
        Entity traveller=touching;
        if(touching instanceof EnderPearlEntity pearl && pearl.getOwner()!=null) {
            traveller=pearl.getOwner();
            if(traveller instanceof ServerPlayerEntity player)Criteria.ENTER_BLOCK.trigger(player,state);
            pearl.discard();
        } else traveller=touching.getRootVehicle();
        traveller.resetPortalCooldown();access.unbound$cooldown(100);
        world.addSyncedBlockEvent(pos,state.getBlock(),1,0);gateway.markDirty();
        final Entity entity=traveller;
        CompletableFuture<TeleportService.Result> prepared;
        if(entity instanceof ServerPlayerEntity player)prepared=TeleportService.teleport(player,exit);
        else {
            FrameState frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
            try {
                var local=frame.project(exit);
                if(Math.abs(local.x())>=dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                        ||Math.abs(local.z())>=dev.kyoki.unbound.spatial.FrameConstants.REBASE_THRESHOLD_BLOCKS
                        ||Math.abs(local.y())>=dev.kyoki.unbound.spatial.FrameConstants.Y_REBASE_THRESHOLD_BLOCKS
                        ||(discover&&!frame.isZero()))throw new IllegalArgumentException("remote gateway chart");
                prepared=CompletableFuture.completedFuture(new TeleportService.Result(true,"nearby gateway"));
            }catch(IllegalArgumentException remote) {
                if(remoteEntityTravel==null)Unbound.LOGGER.error("UNBOUND: durable entity gateway transport is unavailable for {}",entity.getUuid());
                else remoteEntityTravel.send(entity,request).thenAccept(result->{if(!result.ok())Unbound.LOGGER.warn("UNBOUND gateway entity travel: {}",result.message());});
                access.unbound$cooldown(40);return true;
            }
        }
        prepared.whenComplete((result,error)->world.getServer().execute(()->{
            if(error!=null||!result.ok()) {
                String message=error==null?result.message():error.toString();
                Unbound.LOGGER.warn("UNBOUND gateway travel: {}",message);
                if(entity instanceof ServerPlayerEntity player)player.sendMessage(Text.literal("Gateway travel: "+message));
                access.unbound$cooldown(40);return;
            }
            try {
                Landing landing=resolve(world,request);
                if(request.discover())setExit(gateway,landing.exit(),false);
                BlockPos physical=landing.position();
                if(entity instanceof ServerPlayerEntity player)player.teleport(world,physical.getX()+0.5,physical.getY(),physical.getZ()+0.5,player.getYaw(),player.getPitch());
                else entity.teleport(physical.getX()+0.5,physical.getY(),physical.getZ()+0.5);
                access.unbound$cooldown(40);
            }catch(IOException|RuntimeException failure){Unbound.LOGGER.error("UNBOUND gateway exit setup failed",failure);access.unbound$cooldown(40);}
        }));
        return true;
    }
    /** Also used when a durable native-entity mailbox finally reaches this active destination chart. */
    public static Landing resolve(ServerWorld world,Transfer request)throws IOException {
        if(request.discover()&&!LogicalDimensionPredicates.matches(World.END,world.getRegistryKey()))
            throw new IllegalArgumentException("Automatic gateway discovery requires the logical End");
        TrackedGateway nativeAccess=(TrackedGateway)(Object)new EndGatewayBlockEntity(BlockPos.ORIGIN,net.minecraft.block.Blocks.END_GATEWAY.getDefaultState());
        FrameState frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
        GameplayPosition exit=request.exit();
        BlockPos physical;
        if(request.discover()) {
            GameplayPosition known=linked(world,request.source(),null);
            if(known==null) {
                if(!frame.isZero())throw new IllegalStateException("Native forward gateway search requires its finite logical origin chart");
                GatewayDirection direction=GatewayDirection.of(request.source());
                physical=nativeAccess.unbound$setupExit(world,new BlockPos(direction.x(),0,direction.z())).up(10);
                exit=capture(world,physical);
                // Durable before destination construction, so retries cannot stack a new gateway above the old one.
                persistLink(world,request.source(),exit);
            }else exit=known;
            var local=frame.project(exit);
            physical=BlockPos.ofFloored(local.x(),local.y(),local.z());
            if(!(world.getBlockEntity(physical) instanceof EndGatewayBlockEntity)) {
                nativeAccess.unbound$createPortal(world,physical,EndGatewayFeatureConfig.createConfig(BlockPos.ORIGIN,false));
                if(world.getBlockEntity(physical) instanceof EndGatewayBlockEntity back)setExit(back,request.source(),false);
                else throw new IllegalStateException("Native forward gateway did not create its return block entity");
            }
        }else {
            var local=frame.project(exit);
            physical=BlockPos.ofFloored(local.x(),local.y(),local.z());
        }
        return new Landing(exit,request.exact()?physical:nativeAccess.unbound$bestExit(world,physical));
    }
    private static GameplayPosition capture(ServerWorld world,BlockPos pos) {
        FrameState frame=RebaseEngine.of(world.getServer()).frameOf(world).state();
        return frame.capture(pos.getX(),pos.getY(),pos.getZ());
    }
    public static NbtCompound encode(GameplayPosition p) {
        return encode(p,false);
    }
    public static NbtCompound encode(GameplayPosition p,boolean selfRelative) {
        NbtCompound out=new NbtCompound();
        if(selfRelative){out.putBoolean("self",true);p=new GameplayPosition(SELF_SPACE,p.x(),p.y(),p.z());}
        else out.putString("dimension",p.space().value());
        out.putInt("format",2);out.putByteArray("position",GameplayAddressPersistence.encode(p));return out;
    }
    public static GameplayPosition decode(NbtCompound nbt) {
        if(nbt.getInt("format")==2)return GameplayAddressPersistence.decode(nbt.getByteArray("position"));
        JsonObject value=new JsonObject();
        for(String key:new String[]{"dimension","x","y","z"}){
            // A block entity is commonly deserialized before it is assigned a World. This sentinel
            // is never a destination: resolveExit must bind a self-relative link at the moment of use.
            if(key.equals("dimension")&&nbt.getBoolean("self")){value.addProperty(key,SELF_SPACE.value());continue;}
            if(!nbt.contains(key,NbtElement.STRING_TYPE))throw new IllegalArgumentException("Missing gateway "+key);
            value.addProperty(key,nbt.getString(key));
        }
        return GameplayAddresses.decode(value);
    }
    public static GameplayPosition resolveExit(GameplayPosition target,boolean selfRelative,SpaceId ownSpace) {
        if(target==null||!selfRelative)return target;
        return new GameplayPosition(ownSpace,target.x(),target.y(),target.z());
    }
    private static Path linkFile(ServerWorld world,GameplayPosition source) {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(var output=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),digest))){GameplayAddressCodec.writeTo(source,output);}
            byte[] hash=digest.digest();
            return RebaseEngine.dimensionDir(world.getServer(),world.getRegistryKey()).resolve("unbound-gateway-links").resolve(java.util.HexFormat.of().formatHex(hash)+".json");
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
        catch(IOException failure){throw new IllegalStateException("Could not encode exact gateway source identity",failure);}
    }
    private static void persistLink(ServerWorld world,GameplayPosition source,GameplayPosition target)throws IOException {
        Path file=linkFile(world,source);
        if(Files.exists(file))readLink(world.getServer(),file,source); // A hash collision is an explicit failure, never an overwritten link.
        JsonObject link=new JsonObject();link.add("source",GameplayAddresses.encode(world.getServer(),source));link.add("target",GameplayAddresses.encode(world.getServer(),target));
        AtomicFiles.write(file,new Gson().toJson(link));
    }
    private static GameplayPosition readLink(MinecraftServer server,Path file,GameplayPosition source)throws IOException {
        JsonObject data=new Gson().fromJson(AtomicFiles.read(file),JsonObject.class);
        if(!source.equals(GameplayAddresses.decode(server,data.getAsJsonObject("source"))))throw new IOException("Gateway-link address collision at"+file);
        return GameplayAddresses.decode(server,data.getAsJsonObject("target"));
    }
    private static GameplayPosition linked(ServerWorld world,GameplayPosition source,GameplayPosition fallback) {
        Path file=linkFile(world,source);
        if(!Files.exists(file))return fallback;
        try{return readLink(world.getServer(),file,source);}catch(IOException|RuntimeException failure){throw new IllegalStateException("Cannot read exact gateway link",failure);}
    }
}
