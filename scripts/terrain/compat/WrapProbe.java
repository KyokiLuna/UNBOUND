package probe.ore;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.OreCallbackTest;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig.Target;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(OreFeature.class)
abstract class WrapProbe {
    @WrapOperation(method = "generateVeinPart", at = @At(value = "INVOKE",
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;", remap = false), require = 1, allow = 1)
    private Iterator<Target> observe(List<Target> list, Operation<Iterator<Target>> original) {
        return OreCallbackTest.intercept(list, original.call(list));
    }
}
