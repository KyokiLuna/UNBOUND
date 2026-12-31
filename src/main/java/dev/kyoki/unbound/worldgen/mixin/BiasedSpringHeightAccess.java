package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BoundedNetherPlacement;
import net.minecraft.world.gen.YOffset;
import net.minecraft.world.gen.heightprovider.VeryBiasedToBottomHeightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(VeryBiasedToBottomHeightProvider.class)
interface BiasedSpringHeightAccess extends BoundedNetherPlacement.Biased {
    @Override @Accessor("minOffset") YOffset unbound$minOffset();
    @Override @Accessor("maxOffset") YOffset unbound$maxOffset();
    @Override @Accessor("inner") int unbound$inner();
}
