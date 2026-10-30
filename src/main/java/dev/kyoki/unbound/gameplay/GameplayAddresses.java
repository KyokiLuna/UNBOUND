package dev.kyoki.unbound.gameplay;

import com.google.gson.JsonObject;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalVerticalAxis;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.ExactDecimal;
import java.util.Base64;
import net.minecraft.server.MinecraftServer;

/** Lossless textual persistence shared by travel and gameplay anchors. */
public final class GameplayAddresses {
    private GameplayAddresses() { }
    public static JsonObject encode(GameplayPosition p) {
        return envelope(GameplayAddressPersistence.encode(p));
    }
    public static JsonObject encode(MinecraftServer server,GameplayPosition p) {
        return envelope(GameplayAddressPersistence.encode(server,p));
    }
    private static JsonObject envelope(byte[] descriptor) {
        JsonObject out = new JsonObject();
        out.addProperty("format",2);
        out.addProperty("value",Base64.getEncoder().encodeToString(descriptor));
        return out;
    }
    public static GameplayPosition decode(JsonObject o) {
        return decode(null,o);
    }
    public static GameplayPosition decode(MinecraftServer server,JsonObject o) {
        if(o.has("format")) {
            if(o.get("format").getAsInt()!=2)throw new IllegalArgumentException("Unknown logical address envelope");
            String encoded=o.get("value").getAsString();
            if(encoded.length()>4*((GameplayAddressPersistence.INLINE_BYTES+2)/3))throw new IllegalArgumentException("Invalid inline coordinate envelope; use durable page references");
            return GameplayAddressPersistence.decode(server,Base64.getDecoder().decode(encoded));
        }
        // Legacy decimal saves remain readable without BigDecimal's primitive scale ceiling.
        ExactDecimal x=ExactDecimal.parse(o.get("x").getAsString()),y=ExactDecimal.parse(o.get("y").getAsString()),z=ExactDecimal.parse(o.get("z").getAsString());
        var bx=x.floor();var by=y.floor();var bz=z.floor();
        return new GameplayPosition(new SpaceId(o.get("dimension").getAsString()),
                LogicalAxis.ofBlock(bx,x.subtract(ExactDecimal.of(bx))),
                LogicalVerticalAxis.ofBlock(by,y.subtract(ExactDecimal.of(by))),
                LogicalAxis.ofBlock(bz,z.subtract(ExactDecimal.of(bz))));
    }
}
