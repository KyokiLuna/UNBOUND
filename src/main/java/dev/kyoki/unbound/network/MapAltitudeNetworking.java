package dev.kyoki.unbound.network;

import dev.kyoki.unbound.gameplay.LogicalMap;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import dev.kyoki.unbound.gameplay.MapAltitude;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** The client requests a view of a held chart. Only the server can choose another layer. */
public final class MapAltitudeNetworking {
    public static final Identifier CHANNEL = new Identifier("unbound", "map_altitude");
    public static final int OPEN = Integer.MAX_VALUE;

    private MapAltitudeNetworking() { }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL, (server, player, handler, buf, sender) -> {
            if (buf.readableBytes() != 8) return;
            int id = buf.readInt(), height = buf.readInt();
            server.execute(() -> {
                if (server.getPlayerManager().getPlayer(player.getUuid()) != player) return;
                if (height == OPEN) {
                    var map = LogicalMaps.editable(player, id);
                    if (map != null && ServerPlayNetworking.canSend(player, CHANNEL)) {
                        var reply = PacketByteBufs.create();
                        reply.writeInt(id);
                        reply.writeInt(((LogicalMap)map).unbound$altitude().height());
                        reply.writeBoolean(((LogicalMap)map).unbound$altitude().tracking());
                        reply.writeInt(LogicalMaps.holderY(player, map));
                        reply.writeInt(Math.max(MapAltitude.MIN, player.getServerWorld().getBottomY()));
                        reply.writeInt(Math.min(MapAltitude.MAX, player.getServerWorld().getTopY() - 1));
                        ServerPlayNetworking.send(player, CHANNEL, reply);
                        return;
                    }
                } else if (LogicalMaps.setHeight(player, id, height)) {
                    player.sendMessage(height == MapAltitude.TRACK ? Text.translatable("unbound.map.following")
                            : Text.translatable("unbound.map.saved", height), true);
                    return;
                }
                player.sendMessage(Text.translatable("unbound.map.unavailable"), true);
            });
        });
    }
}
