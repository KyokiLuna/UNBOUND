package dev.kyoki.unbound.network;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.PlayerPositionAuthority;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/** Stream an immutable origin once per frame; walking changes only bounded native displacements. */
public final class LogicalHudNetworking {
    public static final Identifier CHANNEL=new Identifier("unbound","logical_position");
    public static final Identifier PAGE=new Identifier("unbound","logical_position_page");
    public static final Identifier ACK=new Identifier("unbound","logical_position_ack");
    private static final Map<UUID,Session> SESSIONS=new HashMap<>();
    private static final class Session {
        final FrameState frame;
        final GameplayPosition boundOrigin;
        final HudPageTransport.Sender sender;
        CompletableFuture<HudPageTransport.Page> ready;
        HudPageTransport.Local last;
        UUID awaiting;
        boolean complete,failed;
        Session(FrameState frame, GameplayPosition boundOrigin, HudPageTransport.Sender sender) {
            this.frame = frame;
            this.boundOrigin = boundOrigin;
            this.sender = sender;
            next();
        }
        void next(){ready=CompletableFuture.supplyAsync(()->{try{return sender.next();}catch(IOException failure){throw new UncheckedIOException(failure);}});}
        void close(){try{sender.close();}catch(IOException ignored){ }if(ready!=null)ready.cancel(true);}
    }
    private LogicalHudNetworking() { }
    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(world->{if(RebaseEngine.isUnbound(world.getRegistryKey()))for(var player:world.getPlayers())send(player);});
        ServerPlayNetworking.registerGlobalReceiver(ACK,(server,player,handler,buffer,response)->{
            UUID origin=new UUID(buffer.readLong(),buffer.readLong()),cursor=new UUID(buffer.readLong(),buffer.readLong());
            if(buffer.isReadable())throw new IllegalArgumentException("Trailing HUD page credit");
            server.execute(()->{Session session=SESSIONS.get(player.getUuid());if(session!=null&&origin.equals(session.sender.id())&&cursor.equals(session.awaiting)){session.awaiting=null;if(!session.complete&&!session.failed)session.next();}});
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->remove(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{SESSIONS.values().forEach(Session::close);SESSIONS.clear();});
    }
    private static void remove(UUID player){Session session=SESSIONS.remove(player);if(session!=null)session.close();}
    public static LogicalHudPacket capture(ServerPlayerEntity player) {
        var frame=RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld()).state();
        return new LogicalHudPacket(PlayerPositionAuthority.capture(player, frame));
    }
    public static void send(ServerPlayerEntity player) {
        if(player.networkHandler==null||!ServerPlayNetworking.canSend(player,PAGE)||!ServerPlayNetworking.canSend(player,CHANNEL))return;
        var frame=RebaseEngine.of(player.getServer()).frameOf(player.getServerWorld()).state();
        var boundOrigin = PlayerPositionAuthority.boundOrigin(player, frame);
        Session session=SESSIONS.get(player.getUuid());
        if (session == null || session.frame != frame || session.boundOrigin != boundOrigin) {
            remove(player.getUuid());
            try{
                var origin = new LogicalHudPacket(boundOrigin == null ? frame.capture(0, 0, 0) : boundOrigin);
                session = new Session(frame, boundOrigin, new HudPageTransport.Sender(origin));
                SESSIONS.put(player.getUuid(), session);
            }catch(IOException failure){Unbound.LOGGER.error("Could not start logical HUD stream",failure);return;}
        }
        if(session.failed)return;
        var local=new HudPageTransport.Local(session.sender.id(),player.getX(),player.getY(),player.getZ());
        if(!local.equals(session.last)){var buffer=PacketByteBufs.create();local.write(buffer);ServerPlayNetworking.send(player,CHANNEL,buffer);session.last=local;}
        if(session.complete||session.awaiting!=null||session.ready==null||!session.ready.isDone())return;
        try{
            var page=session.ready.join();var buffer=PacketByteBufs.create();page.write(buffer);ServerPlayNetworking.send(player,PAGE,buffer);
            session.awaiting=page.cursor();session.ready=null;session.complete=page.next()==null;
            if(session.complete)session.close();
        }catch(RuntimeException failure){session.failed=true;session.close();Unbound.LOGGER.error("Logical HUD stream failed; reconnect or change frame to retry",failure);}
    }
}
