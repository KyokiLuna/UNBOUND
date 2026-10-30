package dev.kyoki.unbound.safety;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAddresses;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.RecallLocationIndex;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.WorldSavePath;

/** Logical-only void immunity, durable safe spots and a clickable, permission-zero recall. */
public final class SafetyEvents {
    private static final Map<UUID,RecallLocationIndex> SAFE=new HashMap<>();
    private static final Map<UUID,Integer> OFFERS=new HashMap<>();
    private static final VoidFallPolicy FALLS=new VoidFallPolicy(Integer.getInteger("unbound.recallFallTicks",VoidFallPolicy.DEFAULT_FALL_TICKS));
    private SafetyEvents() { }
    public static boolean unboundedVoid(Entity entity) { return RebaseEngine.isUnbound(entity.getWorld().getRegistryKey()); }
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher,registry,environment)->dispatcher.register(CommandManager.literal("unbound")
                .then(CommandManager.literal("recall").executes(context->{
                    ServerPlayerEntity player=context.getSource().getPlayer();
                    if(player==null){context.getSource().sendError(Text.literal("Recall can only be used by a player."));return 0;}
                    recall(player).thenAccept(result->{if(!result.ok())player.sendMessage(Text.literal(result.message()).formatted(Formatting.RED),false);});
                    return 1;
                }))));
        ServerTickEvents.END_SERVER_TICK.register(server->{for(ServerPlayerEntity player:server.getPlayerManager().getPlayerList())tick(player);});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{FALLS.forget(handler.getPlayer().getUuid());SAFE.remove(handler.getPlayer().getUuid());OFFERS.remove(handler.getPlayer().getUuid());});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{FALLS.clear();SAFE.clear();OFFERS.clear();});
    }
    public static void tick(ServerPlayerEntity player) {
        if(!unboundedVoid(player)||!player.isAlive()){FALLS.forget(player.getUuid());return;}
        long now=player.getServer().getTicks();
        if(now%20==0 && safeGround(player))remember(player,TeleportService.position(player));
        boolean falling=!player.isOnGround() && !player.getAbilities().flying && !player.isFallFlying()
                && !player.hasVehicle() && player.getVelocity().y < -0.01 && !player.isTouchingWater() && !player.isInLava()
                && player.getWorld().getBlockState(player.getBlockPos()).isAir()
                && player.getWorld().getBlockState(player.getBlockPos().down()).isAir();
        if(FALLS.observe(player.getUuid(),now,falling)) {
            OFFERS.merge(player.getUuid(),1,Integer::sum);
            player.sendMessage(Text.literal("Falling through empty space? ").append(Text.literal("[Recall to safety]")
                    .styled(style->style.withColor(Formatting.AQUA).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/unbound recall"))))
                    .append(Text.literal("  /unbound unstick is also always available.")),false);
        }
    }
    private static boolean safeGround(ServerPlayerEntity p) {
        if(!p.isOnGround() || p.isTouchingWater() || p.isInLava() || p.isOnFire() || !p.getWorld().isSpaceEmpty(p)
                || !p.getWorld().getBlockState(p.getBlockPos()).isAir() || !p.getWorld().getBlockState(p.getBlockPos().up()).isAir())return false;
        var floor=p.getWorld().getBlockState(p.getBlockPos().down());
        return floor.isOpaqueFullCube(p.getWorld(),p.getBlockPos().down()) && !floor.isOf(Blocks.MAGMA_BLOCK);
    }
    public static void remember(ServerPlayerEntity player,GameplayPosition position) {
        RecallLocationIndex index=index(player);
        if(!index.add(position))return;
        try{
            JsonArray entries=new JsonArray();for(GameplayPosition place:index.locations())entries.add(GameplayAddresses.encode(player.getServer(),place));
            AtomicFiles.write(file(player),new Gson().toJson(entries));
        }catch(IOException|RuntimeException e){Unbound.LOGGER.error("UNBOUND: could not save safe locations for {}",player.getUuid(),e);}
    }
    public static CompletableFuture<TeleportService.Result> recall(ServerPlayerEntity player) {
        if(!unboundedVoid(player))return CompletableFuture.completedFuture(new TeleportService.Result(false,"Recall is available in UNBOUND dimensions."));
        if(!FALLS.offered(player.getUuid()))return CompletableFuture.completedFuture(new TeleportService.Result(false,"Recall is offered after 15 seconds of falling through empty space. /unbound unstick remains available."));
        var target=index(player).nearest(TeleportService.position(player));
        if(target.isEmpty())return CompletableFuture.completedFuture(new TeleportService.Result(false,"No safe spot has been recorded yet. Hold U or use /unbound unstick to respawn."));
        return TeleportService.teleport(player,target.get()).thenApply(result->{
            if(result.ok())FALLS.forget(player.getUuid());
            return result;
        });
    }
    /** Diagnostic count; the human sees the actual clickable chat offer. */
    public static int offers(UUID player){return OFFERS.getOrDefault(player,0);}
    private static RecallLocationIndex index(ServerPlayerEntity player) {
        return SAFE.computeIfAbsent(player.getUuid(),id->{
            var index=new RecallLocationIndex();Path file=file(player);
            if(Files.exists(file))try{
                var array=JsonParser.parseString(AtomicFiles.read(file)).getAsJsonArray();
                if(array.size()>RecallLocationIndex.CAPACITY)throw new IOException("too many recall locations");
                for(var entry:array)index.add(GameplayAddresses.decode(player.getServer(),entry.getAsJsonObject()));
            }catch(IOException|RuntimeException e){Unbound.LOGGER.error("UNBOUND: could not read safe locations for {}",id,e);}
            return index;
        });
    }
    private static Path file(ServerPlayerEntity player){return player.getServer().getSavePath(WorldSavePath.ROOT).resolve("unbound-recall").resolve(player.getUuid()+".json");}
}
