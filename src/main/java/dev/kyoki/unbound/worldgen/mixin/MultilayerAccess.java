package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherFlora;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.world.gen.placementmodifier.CountMultilayerPlacementModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CountMultilayerPlacementModifier.class)
interface MultilayerAccess extends NetherFlora.Layers {
    @Override @Accessor("count") IntProvider unbound$layers();
}
