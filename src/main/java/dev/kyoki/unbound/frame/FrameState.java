package dev.kyoki.unbound.frame;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * The live frame of one dimension: where the bounded physical window sits in the unbounded logical space.
 * Horizontal: a sector-aligned {@link SimulationOrigin}. Vertical: a slab index; slab k owns logical Y in
 * [k*S - S/2, k*S + S/2) where S = {@link FrameConstants#Y_SECTOR_BLOCKS} (D19). Chunks of different slabs are stored under different
 * storage spaces, so a vertical rebase never has to rewrite NBT.
 */
public record FrameState(SimulationOrigin origin, ExactInteger ySector) {
    private static final ExactInteger Y_SIZE = ExactInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS);

    public FrameState {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(ySector, "ySector");
    }

    public FrameState(SimulationOrigin origin, BigInteger ySector) { this(origin, ExactInteger.of(ySector)); }

    public static FrameState zero(SpaceId space) { return new FrameState(SimulationOrigin.zero(space), ExactInteger.ZERO); }

    public SpaceId space() { return origin.space(); }

    public boolean isZero() { return origin.isZero() && ySector.signum() == 0; }

    /** The pager space chunks of this frame are filed under. Slab 0 keeps the plain dimension space (Phase 2 data stays valid). */
    public SpaceId storageSpace() {
        if (ySector.signum() == 0) return origin.space();
        String slab = ySector.isDense() && ySector.bitLength().compareTo(ExactInteger.of(512)) <= 0
                ? ySector.toString() : "@" + java.util.HexFormat.of().formatHex(ySector.canonicalDigest());
        return new SpaceId(origin.space().value() + "/yslab" + slab.replace('@', '_'));
    }

    public LogicalChunkKey chunkKey(int physicalChunkX, int physicalChunkZ) {
        LogicalChunkKey k = origin.chunkKey(new PhysicalChunkPosition(physicalChunkX, physicalChunkZ));
        return ySector.signum() == 0 ? k : new LogicalChunkKey(storageSpace(), k.x(), k.z());
    }

    /** Move the origin by whole sectors (positive = the window moves toward +logical, physical coordinates shrink). */
    public FrameState moved(ExactInteger sectorsX, ExactInteger sectorsZ, ExactInteger sectorsY) {
        return new FrameState(new SimulationOrigin(origin.space(), origin.sectorX().add(sectorsX), origin.sectorZ().add(sectorsZ)), ySector.add(sectorsY));
    }
    public FrameState moved(BigInteger x, BigInteger z, BigInteger y) { return moved(ExactInteger.of(x), ExactInteger.of(z), ExactInteger.of(y)); }

    /** Exact logical Y for a physical Y in this frame. */
    public ExactDecimal logicalY(double physicalY) {
        return ExactDecimal.of(ySector.multiply(Y_SIZE)).add(ExactDecimal.of(physicalY));
    }

    /** Physical Y of an exact logical Y in this frame (refuses a value that does not fit the physical window). */
    public double physicalY(ExactDecimal logicalY) {
        ExactDecimal local = logicalY.subtract(ExactDecimal.of(ySector.multiply(Y_SIZE)));
        if (local.abs().compareTo(ExactDecimal.of(ExactInteger.of(PhysicalWindow.Y_HALF))) > 0) throw new IllegalArgumentException("Logical Y is outside this frame's vertical window");
        return local.doubleValue(); // UNBOUND-ALLOW: logical->physical boundary; local Y is range-checked to the vertical window above
    }
    public double physicalY(BigDecimal logicalY) { return physicalY(ExactDecimal.of(logicalY)); }

    public String toJson() {
        return json(GameplayAddressPersistence.encode(sectors()));
    }

    /** Coordinate pages are durable before the small frame/journal document publishes their reference. */
    public String toJson(Path ownerDirectory) throws IOException {
        return json(GameplayAddressPersistence.encode(store(ownerDirectory), sectors()));
    }

    private GameplayPosition sectors() { return GameplayPosition.blocks(space(), origin.sectorX(), ySector, origin.sectorZ()); }
    private static PagedValueStore store(Path ownerDirectory) { return new PagedValueStore(ownerDirectory.resolve("unbound-frame-values")); }

    private String json(byte[] encoded) {
        JsonObject o = new JsonObject();
        o.addProperty("format", 2);
        o.addProperty("sectors", Base64.getEncoder().encodeToString(encoded));
        return new Gson().toJson(o);
    }

    public static FrameState fromJson(String json) { return fromJson(json, null); }
    public static FrameState fromJson(String json, Path ownerDirectory) {
        JsonObject o = new Gson().fromJson(json, JsonObject.class);
        if (o == null || o.get("format") == null) throw new IllegalArgumentException("Unknown frame file format");
        if (o.get("format").getAsInt() == 1)
            return new FrameState(new SimulationOrigin(new SpaceId(o.get("space").getAsString()), ExactInteger.parse(o.get("sectorX").getAsString()),
                    ExactInteger.parse(o.get("sectorZ").getAsString())), ExactInteger.parse(o.get("ySector").getAsString()));
        if (o.get("format").getAsInt() != 2) throw new IllegalArgumentException("Unknown frame file format");
        byte[] encoded = Base64.getDecoder().decode(o.get("sectors").getAsString());
        GameplayPosition p = GameplayAddressPersistence.decode(ownerDirectory == null ? null : store(ownerDirectory), encoded);
        if (p.x().fraction().signum() != 0 || p.y().fraction().signum() != 0 || p.z().fraction().signum() != 0)
            throw new IllegalArgumentException("A frame sector must be an integer");
        return new FrameState(new SimulationOrigin(p.space(), p.x().absoluteBlock(), p.z().absoluteBlock()), p.y().absoluteBlock());
    }

    /** Vertical window facts that depend on the dimension type's height (3c). */
    public static final class PhysicalWindow {
        private PhysicalWindow() { }
        /** Half the physical window's height in blocks; a vertical rebase keeps |Y| well inside this. */
        public static final int Y_HALF = FrameConstants.Y_WINDOW_HALF_BLOCKS;
    }
}
