package dev.kyoki.unbound.frame;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * The live frame of one dimension: where the bounded physical window sits in the unbounded logical space.
 * Horizontal: a sector-aligned {@link SimulationOrigin}. Vertical: a slab index; slab k owns logical Y in
 * [k*S - S/2, k*S + S/2) where S = {@link FrameConstants#Y_SECTOR_BLOCKS} (D19). Chunks of different slabs are stored under different
 * storage spaces, so a vertical rebase never has to rewrite NBT.
 */
public record FrameState(SimulationOrigin origin, BigInteger ySector) {
    private static final BigInteger Y_SIZE = BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS);

    public FrameState {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(ySector, "ySector");
    }

    public static FrameState zero(SpaceId space) { return new FrameState(SimulationOrigin.zero(space), BigInteger.ZERO); }

    public SpaceId space() { return origin.space(); }

    public boolean isZero() { return origin.isZero() && ySector.signum() == 0; }

    /** The pager space chunks of this frame are filed under. Slab 0 keeps the plain dimension space (Phase 2 data stays valid). */
    public SpaceId storageSpace() {
        return ySector.signum() == 0 ? origin.space() : new SpaceId(origin.space().value() + "/yslab" + ySector);
    }

    public LogicalChunkKey chunkKey(int physicalChunkX, int physicalChunkZ) {
        LogicalChunkKey k = origin.chunkKey(new PhysicalChunkPosition(physicalChunkX, physicalChunkZ));
        return ySector.signum() == 0 ? k : new LogicalChunkKey(storageSpace(), k.x(), k.z());
    }

    /** Move the origin by whole sectors (positive = the window moves toward +logical, physical coordinates shrink). */
    public FrameState moved(BigInteger sectorsX, BigInteger sectorsZ, BigInteger sectorsY) {
        return new FrameState(new SimulationOrigin(origin.space(), origin.sectorX().add(sectorsX), origin.sectorZ().add(sectorsZ)), ySector.add(sectorsY));
    }

    /** Exact logical Y for a physical Y in this frame. */
    public BigDecimal logicalY(double physicalY) {
        return new BigDecimal(ySector.multiply(Y_SIZE)).add(new BigDecimal(physicalY));
    }

    /** Physical Y of an exact logical Y in this frame (refuses a value that does not fit the physical window). */
    public double physicalY(BigDecimal logicalY) {
        BigDecimal local = logicalY.subtract(new BigDecimal(ySector.multiply(Y_SIZE)));
        if (local.abs().compareTo(BigDecimal.valueOf(PhysicalWindow.Y_HALF)) > 0) throw new IllegalArgumentException("Logical Y is outside this frame's vertical window");
        return local.doubleValue(); // UNBOUND-ALLOW: logical->physical boundary; local Y is range-checked to the vertical window above
    }

    public String toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("format", 1);
        o.addProperty("space", origin.space().value());
        o.addProperty("sectorX", origin.sectorX().toString());
        o.addProperty("sectorZ", origin.sectorZ().toString());
        o.addProperty("ySector", ySector.toString());
        return new Gson().toJson(o);
    }

    public static FrameState fromJson(String json) {
        JsonObject o = new Gson().fromJson(json, JsonObject.class);
        if (o == null || o.get("format") == null || o.get("format").getAsInt() != 1) throw new IllegalArgumentException("Unknown frame file format");
        return new FrameState(new SimulationOrigin(new SpaceId(o.get("space").getAsString()), new BigInteger(o.get("sectorX").getAsString()),
                new BigInteger(o.get("sectorZ").getAsString())), new BigInteger(o.get("ySector").getAsString()));
    }

    /** Vertical window facts that depend on the dimension type's height (3c). */
    public static final class PhysicalWindow {
        private PhysicalWindow() { }
        /** Half the physical window's height in blocks; a vertical rebase keeps |Y| well inside this. */
        public static final int Y_HALF = FrameConstants.Y_WINDOW_HALF_BLOCKS;
    }
}
