package dev.kyoki.unbound.gameplay;

import com.google.gson.JsonObject;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalVerticalAxis;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** Lossless textual persistence shared by travel and gameplay anchors. */
public final class GameplayAddresses {
    private GameplayAddresses() { }
    public static JsonObject encode(GameplayPosition p) {
        JsonObject out = new JsonObject();
        out.addProperty("dimension", p.space().value());
        out.addProperty("x",p.displayX()); out.addProperty("y",p.displayY()); out.addProperty("z",p.displayZ());
        return out;
    }
    public static GameplayPosition decode(JsonObject o) {
        BigDecimal x = new BigDecimal(o.get("x").getAsString());
        BigDecimal y = new BigDecimal(o.get("y").getAsString());
        BigDecimal z = new BigDecimal(o.get("z").getAsString());
        BigInteger bx = floor(x), by = floor(y), bz = floor(z);
        return new GameplayPosition(new SpaceId(o.get("dimension").getAsString()),
                LogicalAxis.ofBlock(bx,x.subtract(new BigDecimal(bx))),
                LogicalVerticalAxis.ofBlock(by,y.subtract(new BigDecimal(by))),
                LogicalAxis.ofBlock(bz,z.subtract(new BigDecimal(bz))));
    }
    private static BigInteger floor(BigDecimal n) { return n.setScale(0, RoundingMode.FLOOR).toBigIntegerExact(); }
}
