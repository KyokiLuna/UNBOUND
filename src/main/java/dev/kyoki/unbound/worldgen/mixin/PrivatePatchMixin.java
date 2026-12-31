package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.PrivatePatchRegion;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomPatchFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RandomPatchFeature.class)
abstract class PrivatePatchMixin {
    @WrapOperation(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/gen/feature/PlacedFeature;generateUnregistered(Lnet/minecraft/world/StructureWorldAccess;Lnet/minecraft/world/gen/chunk/ChunkGenerator;Lnet/minecraft/util/math/random/Random;Lnet/minecraft/util/math/BlockPos;)Z"),
            require = 1, expect = 1, allow = 1)
    private boolean unbound$placeChild(PlacedFeature child, StructureWorldAccess world, ChunkGenerator generator,
                                      Random random, BlockPos pos, Operation<Boolean> original) {
        if (world instanceof PrivatePatchRegion && PrivatePatchRegion.filtered(child))
            return PrivatePatchRegion.place(child, world, generator, random, pos);
        return original.call(child, world, generator, random, pos);
    }
}
