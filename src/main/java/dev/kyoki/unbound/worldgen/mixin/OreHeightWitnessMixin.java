package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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
            Operation<Integer> original, FeatureContext<OreFeatureConfig> placement) {
        // Capture the enclosing argument directly. MixinExtras boxes each @Local
        // in this loop even when the world cannot supply a cached floor.
        if (((Object)this).getClass() == OreFeature.class) {
            Integer floor = FeatureIsolation.oreFloor(world, type, placement, x, z);
            if (floor != null) return floor;
        }
        return original.call(world, type, x, z);
    }
}
