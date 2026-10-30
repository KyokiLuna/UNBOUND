package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.GenerationAtlas;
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
    private final FrameState frame;
    private final GenerationAtlas.Context address;
    private final GenerationAtlas.PositionSeeds physicalSeeds;
    private final GenerationAtlas.PositionSeeds canonicalSeeds;
    private final GenerationStructureCell.Grid structureGrid;

    GenerationContext(LogicalChunkGenerator generator, FrameState frame, GenerationAtlas atlas) {
        this.generator = generator;
        this.frame = frame;
        var terrainOrigin = new SimulationOrigin(new SpaceId(generator.logicalDimension().toString()), frame.origin().sectorX(), frame.origin().sectorZ());
        this.address = atlas.map(terrainOrigin, frame.ySector(), 0, 0);
        this.physicalSeeds = atlas.positionSeeds(terrainOrigin, frame.ySector());
        this.canonicalSeeds = frame.ySector().signum() == 0 ? physicalSeeds : atlas.positionSeeds(terrainOrigin, ExactInteger.ZERO);
        this.structureGrid = new GenerationStructureCell.Grid(frame.origin());
    }

    public static GenerationContext current() { return CURRENT.get(); }
    public FrameState frame() { return frame; }
    public long worldSeed() { return generator.worldSeed(); }
    public LogicalChunkGenerator generator() { return generator; }
    public GenerationAtlas.Context address() { return address; }
    public GenerationStructureCell.Grid structureGrid() { return structureGrid; }
    public int yOffset() { return GenerationProjection.verticalOffset(frame.ySector()); }
    public int logicalFromPhysicalY(int physicalY) { return GenerationProjection.sampleY(frame.ySector(), physicalY); }
    public int sourceY(int physicalY) { return canonicalY() ? physicalY : logicalFromPhysicalY(physicalY); }
    public boolean canonicalY() { return CANONICAL_Y.get(); }

    public <T> T withCanonicalY(Supplier<T> action) { return yScope(true, action); }
    public <T> T withPhysicalY(Supplier<T> action) { return yScope(false, action); }
    private <T> T yScope(boolean canonical, Supplier<T> action) {
        boolean previous = CANONICAL_Y.get();
        CANONICAL_Y.set(canonical);
        try { return action.get(); }
        finally { CANONICAL_Y.set(previous); }
    }

    public long seed(long sourceSeed, long salt, int physicalX, int physicalY, int physicalZ) {
        return (canonicalY() ? canonicalSeeds : physicalSeeds).seed(sourceSeed, salt, physicalX, physicalY, physicalZ);
    }

    public long columnSeed(long sourceSeed, long salt, int physicalX, int physicalZ) {
        return canonicalSeeds.seed(sourceSeed, salt, physicalX, 0, physicalZ);
    }

    public <T> T call(Supplier<T> action) {
        GenerationContext previous = CURRENT.get();
        CURRENT.set(this);
        try { return action.get(); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }

    public void run(Runnable action) { call(() -> { action.run(); return null; }); }
    public Executor executor(Executor executor) { return task -> executor.execute(() -> run(task)); }

    /** Tile samplers are ordinary vanilla samplers: their bounded chart positions must not be remapped twice. */
    public static <T> T raw(Supplier<T> action) {
        GenerationContext previous = CURRENT.get();
        CURRENT.remove();
        try { return action.get(); }
        finally { if (previous != null) CURRENT.set(previous); }
    }
}
