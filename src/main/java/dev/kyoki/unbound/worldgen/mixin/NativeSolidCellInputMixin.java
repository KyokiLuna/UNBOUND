package dev.kyoki.unbound.worldgen.mixin;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.AquiferNeighborhood;
import dev.kyoki.unbound.worldgen.NativeSolidCells;
import java.util.List;
import net.minecraft.util.math.random.RandomSplitter;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.densityfunction.DensityFunctionTypes;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkNoiseSampler.class)
abstract class NativeSolidCellInputMixin implements NativeSolidCells.Input {
    @Shadow @Final private GenerationShapeConfig generationShapeConfig;
    @Shadow @Final private Blender blender;
    @Shadow @Final private int startCellX;
    @Shadow @Final private int startCellZ;
    @Shadow @Final int horizontalCellCount;
    @Shadow @Final int verticalCellCount;
    @Shadow @Final int minimumCellY;
    @Shadow @Final int horizontalCellBlockCount;
    @Shadow int cellBlockX;
    @Shadow int cellBlockY;
    @Shadow int cellBlockZ;
    @Shadow int index;
    @Shadow @Final List<ChunkNoiseSampler.CellCache> caches;
    @Shadow @Final List<ChunkNoiseSampler.DensityInterpolator> interpolators;
    @Shadow @Final private ChunkNoiseSampler.BlockStateSampler blockStateSampler;
    @Shadow boolean isInInterpolationLoop;
    @Unique private DensityFunction unbound$finalDensity;
    @Unique private boolean unbound$isolatedFinalCache;
    @Unique private Object unbound$aquiferBranch;
    @Unique private ChunkNoiseSampler.BlockStateSampler unbound$oreBranch;
    @Unique private DensityFunction unbound$oreToggle;
    @Unique private boolean unbound$nativeOreEnabled;
    @Unique private NativeSolidCells.Fill unbound$fill;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/densityfunction/DensityFunction;apply(Lnet/minecraft/world/gen/densityfunction/DensityFunction$DensityFunctionVisitor;)Lnet/minecraft/world/gen/densityfunction/DensityFunction;"),
            require = 1, expect = 1, allow = 1)
    private DensityFunction unbound$nativeFinalDensity(DensityFunction input, DensityFunction.DensityFunctionVisitor visitor,
            Operation<DensityFunction> original) {
        // All other NoiseRouter fields have already been bound. They cannot alias a newly created cache.
        boolean unaliased = caches.isEmpty();
        var density = original.call(input, visitor);
        unbound$finalDensity = density;
        unbound$isolatedFinalCache = unaliased && caches.size() == 1 && caches.get(0) == density;
        return density;
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", ordinal = 0, remap = false, target =
            "Lcom/google/common/collect/ImmutableList$Builder;add(Ljava/lang/Object;)Lcom/google/common/collect/ImmutableList$Builder;"),
            require = 1, expect = 1, allow = 1)
    private ImmutableList.Builder<?> unbound$nativeAquifer(ImmutableList.Builder<?> builder, Object callback,
            Operation<ImmutableList.Builder<?>> original) {
        unbound$aquiferBranch = callback;
        return original.call(builder, callback);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/OreVeinSampler;create(Lnet/minecraft/world/gen/densityfunction/DensityFunction;Lnet/minecraft/world/gen/densityfunction/DensityFunction;Lnet/minecraft/world/gen/densityfunction/DensityFunction;Lnet/minecraft/util/math/random/RandomSplitter;)Lnet/minecraft/world/gen/chunk/ChunkNoiseSampler$BlockStateSampler;"),
            require = 1, expect = 1, allow = 1)
    private ChunkNoiseSampler.BlockStateSampler unbound$nativeOre(DensityFunction toggle, DensityFunction ridged,
            DensityFunction gap, RandomSplitter random, Operation<ChunkNoiseSampler.BlockStateSampler> original) {
        var branch = original.call(toggle, ridged, gap, random);
        unbound$oreBranch = branch;
        unbound$oreToggle = toggle;
        return branch;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void unbound$nativeOreEnabled(int cells, NoiseConfig noise, int x, int z, GenerationShapeConfig shape,
            DensityFunctionTypes.Beardifying beard, ChunkGeneratorSettings settings, AquiferSampler.FluidLevelSampler fluids,
            Blender originalBlender, CallbackInfo ci) {
        unbound$nativeOreEnabled = settings.oreVeins();
    }

    @Override public void unbound$solidCellFill(NativeSolidCells.Fill fill) { unbound$fill = fill; }

    @WrapOperation(method = "onSampledCellCorners", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/densityfunction/DensityFunction;fill([DLnet/minecraft/world/gen/densityfunction/DensityFunction$EachApplier;)V"),
            require = 1, expect = 1, allow = 1)
    private void unbound$fillEarlySolid(DensityFunction density, double[] values, DensityFunction.EachApplier applier,
            Operation<Void> original, @Local(argsOnly = true, ordinal = 0) int cellY,
            @Local(argsOnly = true, ordinal = 1) int cellZ) {
        var sampler = (ChunkNoiseSampler)(Object)this;
        if (applier == sampler && unbound$fill != null && unbound$fill.fillCertifiedDensity(sampler, values, cellY, cellZ)) {
            // Native BinaryOperation.ADD.fill ends with the beard's Base.fill cursor at this exact state.
            cellBlockX = horizontalCellBlockCount - 1;
            cellBlockY = 0;
            cellBlockZ = horizontalCellBlockCount - 1;
            index = values.length;
            return;
        }
        original.call(density, values, applier);
    }

    @Inject(method = "onSampledCellCorners", at = @At("RETURN"))
    private void unbound$certifyCell(int y, int z, CallbackInfo ci) {
        if (unbound$fill == null) return;
        var sampler = (ChunkNoiseSampler)(Object)this;
        ((NativeSolidCells.Emission)sampler).unbound$solidCell(false);
        unbound$fill.beginCell(sampler, y, z);
    }

    @Override public NativeSolidCells.Proof unbound$solidCellInput(Chunk target, int minimumY, int cells) {
        var sampler = (ChunkNoiseSampler)(Object)this;
        boolean nativeShape = generationShapeConfig.horizontalCellBlockCount() == 4
                && generationShapeConfig.verticalCellBlockCount() == 8 && horizontalCellCount == 4
                && verticalCellCount == cells && minimumCellY == minimumY
                && generationShapeConfig.minimumY() == target.getBottomY()
                && generationShapeConfig.height() == target.getHeight();
        if (!nativeShape || blender != Blender.getNoBlending() || isInInterpolationLoop
                || !(sampler instanceof AquiferNeighborhood.Source owner) || !owner.unbound$nativeAquiferOwner()
                || startCellX != Math.floorDiv(target.getPos().getStartX(), 4)
                || startCellZ != Math.floorDiv(target.getPos().getStartZ(), 4)) return null;
        return NativeSolidCells.input(sampler, unbound$finalDensity, caches, interpolators, blockStateSampler,
                unbound$aquiferBranch, unbound$oreBranch, unbound$oreToggle, unbound$nativeOreEnabled,
                unbound$isolatedFinalCache);
    }
}
