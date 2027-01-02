package probe.ore;

import dev.kyoki.unbound.worldgen.OreCallbackTest;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig.Target;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(OreFeature.class)
abstract class RedirectProbe {
    @Redirect(method = "generateVeinPart", at = @At(value = "INVOKE",
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;", remap = false), require = 1, allow = 1)
    private Iterator<Target> observe(List<Target> list) {
        return OreCallbackTest.intercept(list, list.iterator());
    }
}
