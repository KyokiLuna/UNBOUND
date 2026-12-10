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
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.VerticalOrigin;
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
 * Horizontal: a sector-aligned {@link SimulationOrigin}. Vertical: an exact legacy sector plus a bounded
 * page offset. Sector-only storage remains available for old aligned frames; paged frames require the
 * canonical section storage integration before they can be made live.
 */
public record FrameState(SimulationOrigin origin, ExactInteger ySector, int yPageOffset) {

    public FrameState {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(ySector, "ySector");
        var vertical = new VerticalOrigin(ySector, yPageOffset);
        ySector = vertical.sector();
        yPageOffset = vertical.pageOffset();
    }

    public FrameState(SimulationOrigin origin, ExactInteger ySector) { this(origin, ySector, 0); }
    public FrameState(SimulationOrigin origin, BigInteger ySector) { this(origin, ExactInteger.of(ySector)); }
    public FrameState(SimulationOrigin origin, BigInteger ySector, int yPageOffset) { this(origin, ExactInteger.of(ySector), yPageOffset); }

    public static FrameState zero(SpaceId space) { return new FrameState(SimulationOrigin.zero(space), ExactInteger.ZERO); }

    public SpaceId space() { return origin.space(); }

    public boolean isZero() { return origin.isZero() && ySector.signum() == 0 && yPageOffset == 0; }

    public boolean usesCompactDecimal() {
        return origin.sectorX().usesCompactDecimal() || origin.sectorZ().usesCompactDecimal() || ySector.usesCompactDecimal();
    }

    /** Legacy sector-only access refuses to silently omit a physical page displacement. */
    public ExactInteger ySector() {
        requireSectorAligned();
        return ySector;
    }

    public ExactInteger coarseYSector() { return ySector; }
    public VerticalOrigin verticalOrigin() { return new VerticalOrigin(ySector, yPageOffset); }
    public ExactInteger originYBlocks() { return verticalOrigin().originBlock(); }

    private void requireSectorAligned() {
        if (yPageOffset != 0) throw new IllegalStateException("This frame has a vertical page offset; use its complete verticalOrigin instead of the legacy sector-only path");
    }

    /** The pager space chunks of this frame are filed under. Slab 0 keeps the plain dimension space (Phase 2 data stays valid). */
    public SpaceId storageSpace() {
        requireSectorAligned();
        if (ySector.signum() == 0) return origin.space();
        String slab = ySector.isDense() && ySector.bitLength().compareTo(ExactInteger.of(512)) <= 0
                ? ySector.toString() : "@" + java.util.HexFormat.of().formatHex(ySector.canonicalDigest());
        return new SpaceId(origin.space().value() + "/yslab" + slab.replace('@', '_'));
    }

    public LogicalChunkKey chunkKey(int physicalChunkX, int physicalChunkZ) {
        requireSectorAligned();
        LogicalChunkKey k = origin.chunkKey(new PhysicalChunkPosition(physicalChunkX, physicalChunkZ));
        return ySector.signum() == 0 ? k : new LogicalChunkKey(storageSpace(), k.x(), k.z());
    }

    /** Move the origin by whole sectors (positive = the window moves toward +logical, physical coordinates shrink). */
    public FrameState moved(ExactInteger sectorsX, ExactInteger sectorsZ, ExactInteger sectorsY) {
        return new FrameState(new SimulationOrigin(origin.space(), origin.sectorX().add(sectorsX), origin.sectorZ().add(sectorsZ)), ySector.add(sectorsY), yPageOffset);
    }
    public FrameState moved(BigInteger x, BigInteger z, BigInteger y) { return moved(ExactInteger.of(x), ExactInteger.of(z), ExactInteger.of(y)); }

    public FrameState movedPages(int pages) { return movedPages(ExactInteger.of(pages)); }
    public FrameState movedPages(ExactInteger pages) {
        var vertical = verticalOrigin().shiftedPages(pages);
        return new FrameState(origin, vertical.sector(), vertical.pageOffset());
    }

    public GameplayPosition capture(double physicalX, double physicalY, double physicalZ) {
        return GameplayPosition.capture(space(), origin.sectorX(), verticalOrigin(), origin.sectorZ(), physicalX, physicalY, physicalZ);
    }

    public PhysicalPosition project(GameplayPosition position) {
        if (!space().equals(position.space())) throw new IllegalArgumentException("Logical position belongs to another dimension");
        return position.project(origin.sectorX(), verticalOrigin(), origin.sectorZ());
    }

    /** Exact logical Y for a physical Y in this frame. */
    public ExactDecimal logicalY(double physicalY) {
        return ExactDecimal.of(originYBlocks()).add(ExactDecimal.of(physicalY));
    }

    /** Physical Y of an exact logical Y in this frame (refuses a value that does not fit the physical window). */
    public double physicalY(ExactDecimal logicalY) {
        ExactDecimal local = logicalY.subtract(ExactDecimal.of(originYBlocks()));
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
        o.addProperty("format", 3);
        o.addProperty("sectors", Base64.getEncoder().encodeToString(encoded));
        o.addProperty("yPageOffset", yPageOffset);
        return new Gson().toJson(o);
    }

    public static FrameState fromJson(String json) { return fromJson(json, null); }
    public static FrameState fromJson(String json, Path ownerDirectory) {
        JsonObject o = new Gson().fromJson(json, JsonObject.class);
        if (o == null || o.get("format") == null) throw new IllegalArgumentException("Unknown frame file format");
        if (o.get("format").getAsInt() == 1)
            return new FrameState(new SimulationOrigin(new SpaceId(o.get("space").getAsString()), ExactInteger.parse(o.get("sectorX").getAsString()),
                    ExactInteger.parse(o.get("sectorZ").getAsString())), ExactInteger.parse(o.get("ySector").getAsString()));
        int format = o.get("format").getAsInt();
        if (format != 2 && format != 3) throw new IllegalArgumentException("Unknown frame file format");
        int pageOffset = 0;
        if (format == 3) {
            try { pageOffset = o.get("yPageOffset").getAsBigDecimal().intValueExact(); }
            catch (RuntimeException invalid) { throw new IllegalArgumentException("Invalid vertical page offset", invalid); }
            if (pageOffset < 0 || pageOffset >= VerticalOrigin.PAGES_PER_SECTOR)
                throw new IllegalArgumentException("Noncanonical vertical page offset");
        }
        byte[] encoded = Base64.getDecoder().decode(o.get("sectors").getAsString());
        GameplayPosition p = GameplayAddressPersistence.decode(ownerDirectory == null ? null : store(ownerDirectory), encoded);
        if (p.x().fraction().signum() != 0 || p.y().fraction().signum() != 0 || p.z().fraction().signum() != 0)
            throw new IllegalArgumentException("A frame sector must be an integer");
        return new FrameState(new SimulationOrigin(p.space(), p.x().absoluteBlock(), p.z().absoluteBlock()), p.y().absoluteBlock(), pageOffset);
    }

    /** Vertical window facts that depend on the dimension type's height (3c). */
    public static final class PhysicalWindow {
        private PhysicalWindow() { }
        /** Half the physical window's height in blocks; a vertical rebase keeps |Y| well inside this. */
        public static final int Y_HALF = FrameConstants.Y_WINDOW_HALF_BLOCKS;
    }
}
