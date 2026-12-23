package dev.kyoki.unbound.perf.mixin;

import dev.kyoki.unbound.worldgen.VeinTrial;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Development-only opt-in for the isolated extension region. */
@Mixin(OreFeature.class)
abstract class VeinTrialMixin {
    @Inject(method = "generateVeinPart", at = @At("HEAD"), cancellable = true, require = 1)
    private void unbound$batch(StructureWorldAccess world, Random random, OreFeatureConfig config,
            double ax, double bx, double az, double bz, double ay, double by,
            int x, int y, int z, int width, int height, CallbackInfoReturnable<Boolean> result) {
        if (((Object)this).getClass() == OreFeature.class && VeinTrial.enabled(world, config))
            result.setReturnValue(VeinTrial.place(world, random, config, ax,bx,az,bz,ay,by,x,y,z,width,height));
    }
}
