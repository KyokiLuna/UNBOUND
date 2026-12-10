package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.List;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.ChainedBlockSource;
import net.minecraft.world.gen.OreVeinSampler;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;

/** Exact constant emission after native density and before native materialization. */
public final class NativeSolidCells {
    private static final ThreadLocal<Fill> CURRENT = new ThreadLocal<>();
    private static final GenerationShapeConfig NORMAL = new GenerationShapeConfig(-64, 384, 1, 2);
    private static final int WIDTH = NORMAL.horizontalCellBlockCount();
    private static final int HEIGHT = NORMAL.verticalCellBlockCount();
    private static final int VOLUME = WIDTH * WIDTH * HEIGHT;
    private static final OreVeinSampler.VeinType[] VEINS = OreVeinSampler.VeinType.values();

    public interface Input {
        Proof unbound$solidCellInput(Chunk target, int minimumCellY, int cellHeight);
        void unbound$solidCellFill(Fill fill);
    }

    public interface Emission {
        boolean unbound$solidCell();
        void unbound$solidCell(boolean value);
        boolean unbound$consumeSolidCell(DensityFunction.NoisePos position);
    }

    public record Proof(double[] density, AquiferNeighborhood.Native aquifer,
                        List<ChunkNoiseSampler.DensityInterpolator> interpolators,
                        ChunkNoiseSampler.DensityInterpolator veinToggle,
                        DensityFunctionTypes.BinaryOperation emptyWeightAddition) { }

    private NativeSolidCells() { }

    /** A nested noise fill runs scalar and cannot alter the outer sampler's admission. */
    public static Fill open(Blender blender, NoiseConfig noise, Chunk target, int minimumCellY, int cellHeight) {
        Fill previous = CURRENT.get();
        if (previous != null) {
            Fill nested = new Fill(previous, null, null, 0, 0);
            CURRENT.set(nested);
            return nested;
        }
        if (!GenerationRawSource.active() || target.getClass() != ProtoChunk.class
                || target.getStatus() != ChunkStatus.BIOMES || target.getBlendingData() != null
                || target.hasBelowZeroRetrogen() || target.isLightOn() || blender != Blender.getNoBlending()) return null;
        GenerationContext context = GenerationContext.current();
        if (context == null || context.frame().originYBlocks().signum() != 0
                || context.generator().verticalProfile() != VerticalTerrain.Profile.NORMAL
                || !NORMAL.equals(context.generator().settings().value().generationShapeConfig())
                || !context.generator().hasBoundRouter(context, noise.getNoiseRouter())
                || minimumCellY != Math.floorDiv(NORMAL.minimumY(), HEIGHT) || cellHeight != NORMAL.height() / HEIGHT
                || target.getBottomY() != NORMAL.minimumY() || target.getHeight() != NORMAL.height()) return null;
        for (var section : target.getSectionArray())
            if (section.getClass() != ChunkSection.class || section.getBlockStateContainer().getClass() != PalettedContainer.class)
                return null;
        Fill fill = new Fill(null, context, target, minimumCellY, cellHeight);
        CURRENT.set(fill);
        return fill;
    }

    public static void attach(ChunkNoiseSampler sampler, Chunk target) {
        Fill fill = CURRENT.get();
        if (fill == null || target != fill.target || fill.sampler != null || GenerationContext.current() != fill.context
                || sampler.getClass() != ChunkNoiseSampler.class) return;
        Proof proof = ((Input)sampler).unbound$solidCellInput(target, fill.minimumCellY, fill.cellHeight);
        if (proof == null) return;
        fill.sampler = sampler;
        fill.proof = proof;
        ((Input)sampler).unbound$solidCellFill(fill);
    }

    static boolean ownsCellFill(ChunkNoiseSampler sampler) {
        Fill fill = CURRENT.get();
        return fill != null && fill.sampler == sampler && GenerationContext.current() == fill.context;
    }

    public static Proof input(ChunkNoiseSampler sampler, DensityFunction finalDensity,
                              List<ChunkNoiseSampler.CellCache> caches,
                              List<ChunkNoiseSampler.DensityInterpolator> interpolators,
                              ChunkNoiseSampler.BlockStateSampler source, Object aquiferBranch,
                              ChunkNoiseSampler.BlockStateSampler oreBranch, DensityFunction oreToggle,
                              boolean oreEnabled) {
        AquiferSampler aquifer = sampler.getAquiferSampler();
        if (aquifer.getClass() != AquiferSampler.Impl.class || !(aquifer instanceof AquiferNeighborhood.Native nativeAquifer)
                || finalDensity == null || finalDensity.getClass() != ChunkNoiseSampler.CellCache.class
                || !caches.contains(finalDensity) || !(source instanceof ChainedBlockSource chain)
                || !nativeLambda(aquiferBranch, ChunkNoiseSampler.class)) return null;
        var callbacks = chain.samplers();
        if (!NativeBlockSourceSampling.nativeList(callbacks) || callbacks.size() != (oreEnabled ? 2 : 1)
                || callbacks.get(0) != aquiferBranch) return null;
        ChunkNoiseSampler.DensityInterpolator toggle = null;
        if (oreEnabled) {
            if (callbacks.get(1) != oreBranch || !nativeLambda(oreBranch, OreVeinSampler.class)
                    || oreToggle == null || oreToggle.getClass() != ChunkNoiseSampler.DensityInterpolator.class
                    || !interpolators.contains(oreToggle)) return null;
            toggle = (ChunkNoiseSampler.DensityInterpolator)oreToggle;
        } else if (oreBranch != null) return null;
        var cache = (ChunkNoiseSampler.CellCache)finalDensity;
        double[] density = cache.cache;
        return density.length == VOLUME ? new Proof(density, nativeAquifer, interpolators, toggle,
                NativeStructureWeights.emptyAddition(cache.wrapped())) : null;
    }

    private static boolean nativeLambda(Object callback, Class<?> owner) {
        if (callback == null) return false;
        Class<?> type = callback.getClass();
        return type.isHidden() && type.isSynthetic() && type.getNestHost() == owner;
    }

    static boolean allPositive(double[] density) {
        for (double value : density) if (!(value > 0.0)) return false;
        return true;
    }

    private static boolean inactiveVeins(ChunkNoiseSampler.DensityInterpolator toggle, int baseY, int cellY, int cellZ) {
        if (toggle == null || outsideVeins(baseY, baseY + HEIGHT - 1)) return true;
        // The pinned DensityInterpolator loads these eight corners in onSampledCellCorners before
        // the cache fill. Its voxel read is a pure result read. A CacheOnce wrapper would differ.
        return smallCorners(toggle.startDensityBuffer, cellY, cellZ) && smallCorners(toggle.endDensityBuffer, cellY, cellZ);
    }

    static boolean outsideVeins(int minY, int maxY) {
        for (var vein : VEINS) if (minY <= vein.maxY && vein.minY <= maxY) return false;
        return true;
    }

    private static boolean smallCorners(double[][] plane, int y, int z) {
        return smallCorner(plane[z][y]) && smallCorner(plane[z + 1][y])
                && smallCorner(plane[z][y + 1]) && smallCorner(plane[z + 1][y + 1]);
    }

    static boolean smallCorner(double value) {
        // The three native lerps use a + t*(b-a) with exact dyadic t in [0,1]. For this hull,
        // each of the nine rounded operations loses at most 2^-51. The resulting magnitude is
        // below the native (double)0.4f threshold even before the nonpositive liminal adjustment.
        return Math.abs(value) <= 0.375;
    }

    public static final class Fill implements AutoCloseable {
        private final Fill previous;
        private final GenerationContext context;
        private final Chunk target;
        private final int minimumCellY;
        private final int cellHeight;
        private final boolean suspendedCell;
        private ChunkNoiseSampler sampler;
        private Proof proof;

        private Fill(Fill previous, GenerationContext context, Chunk target, int minimumCellY, int cellHeight) {
            this.previous = previous;
            this.context = context;
            this.target = target;
            this.minimumCellY = minimumCellY;
            this.cellHeight = cellHeight;
            if (previous == null || previous.sampler == null) {
                suspendedCell = false;
            } else {
                Emission emission = (Emission)previous.sampler;
                suspendedCell = emission.unbound$solidCell();
                previous.bindSampler(null);
                emission.unbound$solidCell(false);
            }
        }

        public boolean fillWithoutEmptyWeights(ChunkNoiseSampler owner, DensityFunction root, double[] densities,
                DensityFunction.EachApplier applier) {
            var addition = proof == null ? null : proof.emptyWeightAddition();
            if (addition == null || applier != owner || root != addition || densities != proof.density()
                    || !activeCacheFill(owner)) return false;
            addition.argument1().fill(densities, applier);
            // A stateful delegate can invoke another sampler. Never replay the left operand.
            if (!activeCacheFill(owner)) {
                NativeStructureWeights.finishNativeAddition(addition.argument2(), densities, applier);
            } else {
                ((NativeCellInterpolation.Cursor)owner).unbound$completeCellCacheCursor();
                NativeStructureWeights.addZeros(densities);
            }
            return true;
        }

        private boolean activeCacheFill(ChunkNoiseSampler owner) {
            return CURRENT.get() == this && sampler == owner && GenerationContext.current() == context
                    && ((NativeCellInterpolation.Cursor)owner).unbound$samplesCellCache();
        }

        public void beginCell(ChunkNoiseSampler sampler, int cellY, int cellZ) {
            if (this.sampler != sampler || GenerationContext.current() != context
                    || cellY < 0 || cellY >= cellHeight || cellZ < 0 || cellZ >= 16 / WIDTH) return;
            if (!inactiveVeins(proof.veinToggle(), (minimumCellY + cellY) * HEIGHT, cellY, cellZ)
                    || !allPositive(proof.density()) || !NativeInterpolation.nativeCallbacks(sampler, proof.interpolators())) return;
            proof.aquifer().unbound$fluidTick(false);
            ((Emission)sampler).unbound$solidCell(true);
        }

        private void bindSampler(Fill fill) {
            ((Input)sampler).unbound$solidCellFill(fill);
        }

        @Override public void close() {
            if (sampler != null) {
                ((Emission)sampler).unbound$solidCell(false);
                bindSampler(null);
            }
            if (previous != null && previous.sampler != null) {
                previous.bindSampler(previous);
                ((Emission)previous.sampler).unbound$solidCell(suspendedCell);
            }
            CURRENT.set(previous);
        }
    }
}
