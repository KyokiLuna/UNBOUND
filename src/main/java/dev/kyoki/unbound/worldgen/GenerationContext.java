package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.CheckerboardGrid;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.GenerationProjection;
import dev.kyoki.unbound.spatial.GenerationStructureCell;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import dev.kyoki.unbound.spatial.ExactInteger;

/** Immutable frame captured before a generation task is queued, including all its worker continuations. */
public final class GenerationContext {
    private static final ThreadLocal<GenerationContext> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> CANONICAL_Y = ThreadLocal.withInitial(() -> false);
    private final LogicalChunkGenerator generator;
    private final long worldSeed;
    private final Object samplingIdentity;
    private final FrameState frame;
    private final LogicalChunkKey chunkOrigin;
    private final ExactInteger originY;
    private final VerticalTerrain.ProjectedBand terrainBand, nativeBand;
    private final GenerationAtlas.Context address;
    private final VerticalTerrain.FrameMapping extensionTerrain;
    private final GenerationAtlas.PositionSeeds physicalSeeds;
    private final GenerationAtlas.PositionSeeds canonicalSeeds;
    private final GenerationStructureCell.Grid structureGrid;
    private volatile LogicalStructures.Starts structureStarts;
    private final CheckerboardGrid checkerboard;
    private volatile EndGenerationAddress.Projection endProjection;
    private final Integer finiteYOffset;
    private final int skyIslandStart;
    private volatile HeightAnchor seaLevel, minimumY;

    private record HeightAnchor(int source, int bottom, int top, int projected) { }

    GenerationContext(LogicalChunkGenerator generator, FrameState frame, GenerationAtlas atlas) {
        this.generator = generator;
        this.worldSeed = generator.worldSeed();
        this.samplingIdentity = generator.samplingIdentity();
        this.frame = frame;
        this.chunkOrigin = frame.origin().chunkKey(new PhysicalChunkPosition(0, 0));
        this.originY = frame.originYBlocks();
        this.terrainBand = generator.projectTerrain(originY);
        // Native features can extend above the noise shape, notably Nether Y 128..255.
        var band = generator.generationBand();
        var profile = generator.verticalProfile();
        this.nativeBand = generator.superflat() != null || (profile.nativeBottom() == band.getBottomY()
                && profile.nativeTop() == band.getTopY()) ? terrainBand
                : new VerticalTerrain.ProjectedBand(VerticalTerrain.Profile.NATIVE, originY, band.getBottomY(), band.getTopY());
        var terrainOrigin = new SimulationOrigin(new SpaceId(generator.logicalDimension().toString()), frame.origin().sectorX(), frame.origin().sectorZ());
        this.address = atlas.map(terrainOrigin, frame.verticalOrigin(), 0, 0);
        this.extensionTerrain = generator.verticalTerrain().frameMapping(address.address());
        this.physicalSeeds = atlas.positionSeeds(terrainOrigin, frame.verticalOrigin());
        this.canonicalSeeds = originY.signum() == 0 ? physicalSeeds : atlas.positionSeeds(terrainOrigin, ExactInteger.ZERO);
        this.structureGrid = new GenerationStructureCell.Grid(frame.origin());
        var source = generator.checkerboard();
        this.checkerboard = source == null ? null : source.grid(frame.origin());
        Integer offset;
        try { offset = GenerationProjection.verticalOffset(frame.verticalOrigin()); }
        catch (IllegalArgumentException outsideNativeChart) { offset = null; }
        this.finiteYOffset = offset;
        int limit = FrameConstants.Y_WINDOW_HALF_BLOCKS;
        this.skyIslandStart = generator.verticalProfile().hasSkyIslands()
                ? VerticalTerrain.window(generator.verticalProfile(), frame.verticalOrigin(), -limit, limit).nativeTop()
                : Integer.MAX_VALUE;
    }

    public static GenerationContext current() { return CURRENT.get(); }
    public FrameState frame() { return frame; }
    public long worldSeed() { return worldSeed; }
    public CoordinateIdentity coordinateIdentity() { return generator.coordinateIdentity(); }
    public boolean inSkyIslands(int physicalY) { return physicalY >= skyIslandStart; }
    Object samplingIdentity() { return samplingIdentity; }
    public LogicalChunkGenerator generator() { return generator; }
    public GenerationAtlas.Context address() { return address; }
    LogicalChunkKey chunkOrigin() { return chunkOrigin; }
    ExactInteger originYBlocks() { return originY; }
    boolean hasNativeBand(int bottom, int top) {
        // Retain Stratum.physicalBand's checked translation into the sector-local window.
        int offset = frame.yPageOffset() * VerticalOrigin.PAGE_BLOCKS;
        Math.addExact(bottom, offset);
        Math.addExact(top, offset);
        return nativeBand.intersects(bottom, top);
    }
    boolean hasColumnBiome(int y) { return terrainBand.terrain(y) || hasNativeBand(y, Math.addExact(y, 1)); }
    public VerticalTerrain.Window terrainWindow(int bottom, int top) { return terrainBand.window(bottom, top); }
    VerticalTerrain.Context extensionTerrain(int x, int y, int z) { return extensionTerrain.map(x, y, z); }
    CheckerboardGrid checkerboard() { return checkerboard; }
    EndGenerationAddress.Projection endProjection() {
        // Other dimensions need no End state. Racing first reads can only miss the sample cache.
        var projection = endProjection;
        if (projection == null) endProjection = projection = new EndGenerationAddress.Projection(frame.origin());
        return projection;
    }
    public GenerationStructureCell.Grid structureGrid() { return structureGrid; }
    LogicalStructures.Starts structureStarts() {
        var starts = structureStarts;
        if (starts == null) structureStarts = starts = new LogicalStructures.Starts();
        return starts;
    }
    public int yOffset() {
        if (finiteYOffset == null) throw new IllegalArgumentException("Position is outside the finite vanilla-stratum sampling chart");
        return finiteYOffset;
    }
    public int logicalFromPhysicalY(int physicalY) {
        if (finiteYOffset == null) return GenerationProjection.sampleY(frame.verticalOrigin(), physicalY);
        return GenerationProjection.sampleYFromCheckedOffset(finiteYOffset, physicalY);
    }
    public int sourceY(int physicalY) { return canonicalY() ? physicalY : logicalFromPhysicalY(physicalY); }
    /** Only the two native height anchors are reused within this captured generator and frame. */
    int physicalGenerationHeight(int sourceY, int bottom, int top) {
        boolean minimum = sourceY == generator.generationBand().getBottomY();
        var cached = minimum ? minimumY : seaLevel;
        if (cached != null && cached.source == sourceY && cached.bottom == bottom && cached.top == top)
            return cached.projected;
        var origin = frame.verticalOrigin();
        int projected = !hasNativeBand(bottom, top)
                ? GenerationProjection.physicalYClamped(origin, sourceY, bottom, top)
                : GenerationProjection.physicalY(origin, sourceY);
        // Concurrent misses can repeat the same pure projection. Publish its key and value together.
        var anchor = new HeightAnchor(sourceY, bottom, top, projected);
        if (minimum) minimumY = anchor;
        else seaLevel = anchor;
        return projected;
    }

    public boolean canonicalY() { return CANONICAL_Y.get(); }

    public <T> T withCanonicalY(Supplier<T> action) { return yScope(true, action); }
    public <T> T withPhysicalY(Supplier<T> action) { return yScope(false, action); }
    private <T> T yScope(boolean canonical, Supplier<T> action) {
        boolean previous = CANONICAL_Y.get();
        CANONICAL_Y.set(canonical);
        try { return action.get(); }
        finally { CANONICAL_Y.set(previous); }
    }

    // Only the seed projections coincide at zero vertical origin. Keep the
    // actual Y scope intact for all other generation and nested callbacks.
    boolean useCanonicalSeeds() { return physicalSeeds != canonicalSeeds && canonicalY(); }

    public long seed(long sourceSeed, long salt, int physicalX, int physicalY, int physicalZ) {
        return (useCanonicalSeeds() ? canonicalSeeds : physicalSeeds).seed(sourceSeed, salt, physicalX, physicalY, physicalZ);
    }

    public long columnSeed(long sourceSeed, long salt, int physicalX, int physicalZ) {
        return canonicalSeeds.seed(sourceSeed, salt, physicalX, 0, physicalZ);
    }

    public <T> T call(Supplier<T> action) {
        GenerationContext previous = CURRENT.get();
        CURRENT.set(this);
        try { return action.get(); }
        finally { CURRENT.set(previous); }
    }

    public void run(Runnable action) { call(() -> { action.run(); return null; }); }
    public Executor executor(Executor executor) { return task -> executor.execute(() -> run(task)); }

    /** Tile samplers are ordinary vanilla samplers: their bounded chart positions must not be remapped twice. */
    public static <T> T raw(Supplier<T> action) {
        GenerationContext previous = CURRENT.get();
        // Native sampler hooks query this on every noise call. Keep the worker's
        // empty slot instead of removing/reinserting it for every density leaf.
        CURRENT.set(null);
        try { return action.get(); }
        finally { CURRENT.set(previous); }
    }
}
