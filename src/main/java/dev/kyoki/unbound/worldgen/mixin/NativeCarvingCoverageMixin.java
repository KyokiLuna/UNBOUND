package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeCarvingCoverage;
import java.util.function.Function;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.carver.Carver;
import net.minecraft.world.gen.carver.CarverConfig;
import net.minecraft.world.gen.carver.CarverContext;
import net.minecraft.world.gen.carver.CarvingMask;
import net.minecraft.world.gen.chunk.AquiferSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Carver.class)
abstract class NativeCarvingCoverageMixin {
    @Inject(method = "carveRegion", at = @At("HEAD"), cancellable = true, require = 1)
    private void unbound$recordGeometry(CarverContext context, CarverConfig config, Chunk chunk,
            Function<BlockPos, RegistryEntry<Biome>> biomes, AquiferSampler aquifer, double x, double y, double z,
            double width, double height, CarvingMask mask, Carver.SkipPredicate skip, CallbackInfoReturnable<Boolean> result) {
        // Stock CaveCarver and RavineCarver ignore this return value at every call site.
        if (NativeCarvingCoverage.record((Carver<?>)(Object)this, context, config, chunk, x, y, z, width, height, mask, skip))
            result.setReturnValue(false);
    }
}
