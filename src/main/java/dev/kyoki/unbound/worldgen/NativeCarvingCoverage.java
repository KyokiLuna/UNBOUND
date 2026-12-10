package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.carver.Carver;
import net.minecraft.world.gen.carver.CarverConfig;
import net.minecraft.world.gen.carver.CarverContext;
import net.minecraft.world.gen.carver.CarvingMask;
import net.minecraft.world.gen.carver.CaveCarverConfig;
import net.minecraft.world.gen.carver.RavineCarverConfig;

/** Operation-local geometry from the actual native AIR carver loop, with no terrain writes. */
public final class NativeCarvingCoverage {
    private static final ThreadLocal<Recording> ACTIVE = new ThreadLocal<>();
    // Limit the disposable proof's allocation. A larger plan uses the normal terrain path.
    private static final int MAX_REGIONS = 2048;
    private static final Unavailable UNAVAILABLE = new Unavailable();

    private NativeCarvingCoverage() { }

    private static final class Unavailable extends RuntimeException {
        private Unavailable() { super(null, null, false, false); }
    }

    private record Recording(GenerationContext context, ProtoChunk target, List<Region> regions) { }

    /** Check the actual admitted biome graph before executing any configured generator callbacks. */
    static boolean supports(Iterable<RegistryEntry<Biome>> entries) {
        for (var entry : entries) {
            for (var configured : entry.value().getGenerationSettings().getCarversForStep(GenerationStep.Carver.AIR)) {
                var actual = configured.value();
                if (!supports(actual.carver(), actual.config())) return false;
            }
        }
        return true;
    }

    private static boolean supports(Carver<?> carver, CarverConfig config) {
        return (carver == Carver.CAVE && config.getClass() == CaveCarverConfig.class
                || carver == Carver.RAVINE && config.getClass() == RavineCarverConfig.class)
                && !config.debugConfig.isDebugMode();
    }

    /** Only a known fresh source callback owns this scratch capture. Do not publish the scratch chunk. */
    static Optional<Plan> capture(GenerationContext context, ProtoChunk target, Runnable nativeCarvers) {
        if (!GenerationRawSource.active() || GenerationContext.current() != context || context.canonicalY()
                || ACTIVE.get() != null || target.getClass() != ProtoChunk.class || target.getStatus() != ChunkStatus.SURFACE
                || target.getBlendingData() != null || target.hasBelowZeroRetrogen() || target.usesOldNoise()
                || target.getCarvingMask(GenerationStep.Carver.AIR) != null) return Optional.empty();
        var recording = new Recording(context, target, new ArrayList<>());
        ACTIVE.set(recording);
        try {
            nativeCarvers.run();
            return Optional.of(new Plan(context, target.getPos(), target.getBottomY(), target.getTopY(), List.copyOf(recording.regions())));
        } catch (Unavailable failure) {
            if (failure != UNAVAILABLE) throw failure;
            return Optional.empty();
        } finally {
            ACTIVE.remove();
        }
    }

    /** Returns true only when the native traversal should be suppressed for a disposable plan. */
    public static boolean record(Carver<?> carver, CarverContext context, CarverConfig config, Chunk chunk,
            double x, double y, double z, double width, double height, CarvingMask mask, Carver.SkipPredicate skip) {
        var recording = ACTIVE.get();
        if (recording == null || recording.target() != chunk) return false;
        if (GenerationContext.current() != recording.context() || !supports(carver, config)
                || mask != recording.target().getCarvingMask(GenerationStep.Carver.AIR)
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Double.isFinite(width) || width <= 0 || !Double.isFinite(height) || height <= 0)
            throw UNAVAILABLE;
        var pos = chunk.getPos();
        // Carver.carveRegion:73-106. Keep the signed comparisons and operation order.
        double rejectDistance = 16.0 + width * 2.0;
        if (Math.abs(x - pos.getCenterX()) > rejectDistance || Math.abs(z - pos.getCenterZ()) > rejectDistance)
            return true;
        int x0 = pos.getStartX(), z0 = pos.getStartZ();
        int minX = Math.max(MathHelper.floor(x - width) - x0 - 1, 0);
        int maxX = Math.min(MathHelper.floor(x + width) - x0, 15);
        int minYExclusive = Math.max(MathHelper.floor(y - height) - 1, context.getMinY() + 1);
        int maxY = Math.min(MathHelper.floor(y + height) + 1, context.getMinY() + context.getHeight() - 1 - 7);
        int minZ = Math.max(MathHelper.floor(z - width) - z0 - 1, 0);
        int maxZ = Math.min(MathHelper.floor(z + width) - z0, 15);
        if (minX > maxX || minZ > maxZ || minYExclusive >= maxY) return true;
        if (recording.regions().size() == MAX_REGIONS) throw UNAVAILABLE;
        recording.regions().add(new Region(minX + x0, maxX + x0, minYExclusive, maxY, minZ + z0, maxZ + z0,
                x, y, z, width, height, context, skip));
        return true;
    }

    private record Region(int minX, int maxX, int minYExclusive, int maxY, int minZ, int maxZ,
            double centerX, double centerY, double centerZ, double width, double height,
            CarverContext context, Carver.SkipPredicate skip) {
        boolean attempted(int x, int y, int z) {
            if (x < minX || x > maxX || y <= minYExclusive || y > maxY || z < minZ || z > maxZ) return false;
            double relativeX = ((double)x + 0.5 - centerX) / width;
            double relativeZ = ((double)z + 0.5 - centerZ) / width;
            if (relativeX * relativeX + relativeZ * relativeZ >= 1.0) return false;
            double relativeY = ((double)y - 0.5 - centerY) / height;
            return !skip.shouldSkip(context, relativeX, relativeY, relativeZ, y);
        }
    }

    /** Retain only for one native source query. Native predicate closures live as long as this plan. */
    public static final class Plan {
        private final GenerationContext source;
        private final ChunkPos column;
        private final int bottom, top;
        private final List<Region> regions;

        private Plan(GenerationContext source, ChunkPos column, int bottom, int top, List<Region> regions) {
            this.source = source;
            this.column = column;
            this.bottom = bottom;
            this.top = top;
            this.regions = regions;
        }

        /** Match the native geometry union for the same fresh unblended source. */
        public boolean attempted(int x, int y, int z) {
            // Native ravine predicates read their context's minimum Y through the logical hook.
            if (GenerationContext.current() != source || source.canonicalY())
                throw new IllegalStateException("Carving plan queried outside its captured source scope");
            if ((x >> 4) != column.x || (z >> 4) != column.z || y < bottom || y >= top)
                throw new IllegalArgumentException("Position is outside the planned native source column");
            for (var region : regions) if (region.attempted(x, y, z)) return true;
            return false;
        }

        /** Stock Carver.carveAtPoint can also rewrite the DIRT immediately below an attempt. */
        public boolean mayWrite(int x, int y, int z) {
            return attempted(x, y, z) || y < top - 1 && attempted(x, y + 1, z);
        }
    }
}
