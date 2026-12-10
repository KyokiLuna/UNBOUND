package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.FeatureIsolation;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(OreFeature.class)
abstract class OreHeightWitnessMixin {
    @WrapOperation(method = "generate(Lnet/minecraft/world/gen/feature/util/FeatureContext;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/StructureWorldAccess;getTopY(Lnet/minecraft/world/Heightmap$Type;II)I"),
            require = 1, expect = 1, allow = 1)
    private int unbound$oreFloorWitness(StructureWorldAccess world, Heightmap.Type type, int x, int z,
            Operation<Integer> original, @Local(argsOnly = true) FeatureContext<OreFeatureConfig> placement,
            @Local(index = 22) int minX, @Local(index = 23) int minY, @Local(index = 24) int minZ, @Local(index = 25) int extent) {
        // Yarn OreFeature:42–54. The only consumer compares this sample to minY. The selected
        // column never enters generateVeinPart, and all preceding native random draws have run.
        if (((Object)this).getClass() == OreFeature.class) {
            if (x == minX && z == minZ
                    && FeatureIsolation.hasOreFloorWitness(world, type, placement, minX, minY, minZ, extent)) return minY;
            Integer completed = FeatureIsolation.completedOreFloor(world, type, x, z);
            if (completed != null) return completed;
        }
        return original.call(world, type, x, z);
    }
}
