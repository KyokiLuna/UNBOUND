package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BoundedGlowstone;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.world.gen.placementmodifier.CountPlacementModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CountPlacementModifier.class)
interface CountPlacementAccess extends BoundedGlowstone.Count {
    @Override @Accessor("count") IntProvider unbound$countProvider();
}
