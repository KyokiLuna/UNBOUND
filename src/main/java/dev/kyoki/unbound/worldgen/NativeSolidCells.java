package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.ChainedBlockSource;
import net.minecraft.world.gen.OreVeinSampler;
import net.minecraft.world.gen.StructureWeightSampler;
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
                        ChunkNoiseSampler.DensityInterpolator veinToggle, EarlySolid earlySolid) { }

    public record EarlySolid(ChunkNoiseSampler.DensityInterpolator terrain,
                             ChunkNoiseSampler.DensityInterpolator noodleToggle) { }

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

    public static Proof input(ChunkNoiseSampler sampler, DensityFunction finalDensity,
                              List<ChunkNoiseSampler.CellCache> caches,
                              List<ChunkNoiseSampler.DensityInterpolator> interpolators,
                              ChunkNoiseSampler.BlockStateSampler source, Object aquiferBranch,
                              ChunkNoiseSampler.BlockStateSampler oreBranch, DensityFunction oreToggle,
                              boolean oreEnabled, boolean isolatedFinalCache) {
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
        var finalCache = (ChunkNoiseSampler.CellCache)finalDensity;
        double[] density = finalCache.cache;
        var early = isolatedFinalCache && caches.size() == 1 && caches.get(0) == finalCache
                ? earlySolid(finalCache.wrapped(), interpolators) : null;
        return density.length == VOLUME ? new Proof(density, nativeAquifer, interpolators, toggle, early) : null;
    }

    private static EarlySolid earlySolid(DensityFunction density,
                                         List<ChunkNoiseSampler.DensityInterpolator> interpolators) {
        // Pinned constructor: the only consumer of the newly created cache is the aquifer's sign test.
        if (!(density instanceof DensityFunctionTypes.BinaryOperation add)
                || add.type() != DensityFunctionTypes.BinaryOperationLike.Type.ADD
                || !(add.argument2() instanceof StructureWeightSampler weight)
                || weight.getClass() != StructureWeightSampler.class
                || !emptyNativeIterator(weight.pieceIterator)
                || !emptyNativeIterator(weight.junctionIterator)) return null;
        // Pinned Overworld root: min(squeeze(0.64 * interpolated(blend)), noodle).
        if (!(add.argument1() instanceof DensityFunctionTypes.BinaryOperation min)
                || min.type() != DensityFunctionTypes.BinaryOperationLike.Type.MIN
                || !(min.argument1() instanceof DensityFunctionTypes.UnaryOperation squeeze)
                || squeeze.type() != DensityFunctionTypes.UnaryOperation.Type.SQUEEZE
                || !(squeeze.input() instanceof DensityFunctionTypes.LinearOperation scale)
                || scale.type() != DensityFunctionTypes.BinaryOperationLike.Type.MUL || scale.argument() != 0.64
                || !(scale.input() instanceof ChunkNoiseSampler.DensityInterpolator terrain)
                || terrain.getClass() != ChunkNoiseSampler.DensityInterpolator.class || !interpolators.contains(terrain)
                || !(min.argument2() instanceof DensityFunctionTypes.RangeChoice noodle)
                || noodle.minInclusive() != -1000000.0 || noodle.maxExclusive() != 0.0
                || !(noodle.whenInRange() instanceof DensityFunctionTypes.Constant solid) || solid.value() != 64.0
                || !(noodle.input() instanceof ChunkNoiseSampler.DensityInterpolator noodleToggle)
                || noodleToggle.getClass() != ChunkNoiseSampler.DensityInterpolator.class
                || !interpolators.contains(noodleToggle)) return null;
        return new EarlySolid(terrain, noodleToggle);
    }

    private static boolean emptyNativeIterator(ObjectListIterator<?> iterator) {
        var source = ObjectArrayList.class.getProtectionDomain().getCodeSource();
        return source != null && source.equals(iterator.getClass().getProtectionDomain().getCodeSource())
                && !iterator.hasNext() && !iterator.hasPrevious();
    }

    private static boolean cornersHaveSign(ChunkNoiseSampler.DensityInterpolator field, int cellY, int cellZ, int sign) {
        return planeHasSign(field.startDensityBuffer, cellY, cellZ, sign)
                && planeHasSign(field.endDensityBuffer, cellY, cellZ, sign);
    }

    private static boolean planeHasSign(double[][] plane, int y, int z, int sign) {
        return cornerHasSign(plane[z][y], sign) && cornerHasSign(plane[z + 1][y], sign)
                && cornerHasSign(plane[z][y + 1], sign) && cornerHasSign(plane[z + 1][y + 1], sign);
    }

    static boolean cornerHasSign(double value, int sign) {
        // At |corner| <= 1024, the intermediate values stay below 4096 even with rounding.
        // Native lerp3 uses three lerps in series with dyadic weights in [0,1].
        // Each subtraction, product and addition rounds by at most 2^-40.
        // Three levels of convex interpolation plus these errors stay well inside 2^-24.
        // A positive cheese input remains positive after 0.64, clamp and squeeze.
        return Math.abs(value) <= 1024.0 && sign * value >= 0x1.0p-24;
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
        private int earlyCertifiedCells;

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

        public int earlyCertifiedCells() { return earlyCertifiedCells; }

        /** Matches the sole native final cache and certifies only its positive sign. */
        public boolean fillCertifiedDensity(ChunkNoiseSampler sampler, double[] values, int cellY, int cellZ) {
            if (this.sampler != sampler || GenerationContext.current() != context || values != proof.density()
                    || cellY < 0 || cellY >= cellHeight || cellZ < 0 || cellZ >= 16 / WIDTH) return false;
            var early = proof.earlySolid();
            if (early == null || !inactiveVeins(proof.veinToggle(), (minimumCellY + cellY) * HEIGHT, cellY, cellZ)
                    || !cornersHaveSign(early.terrain(), cellY, cellZ, 1)
                    || !cornersHaveSign(early.noodleToggle(), cellY, cellZ, -1)) return false;
            // This unique native cache feeds only AquiferSampler.Impl's strictly-positive branch.
            // The normal late solid-cell proof and scalar aquifer fallback both accept a positive value.
            Arrays.fill(values, 1.0);
            earlyCertifiedCells++;
            return true;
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
