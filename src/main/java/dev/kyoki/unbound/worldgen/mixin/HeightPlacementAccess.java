package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BoundedNetherPlacement;
import net.minecraft.world.gen.heightprovider.HeightProvider;
import net.minecraft.world.gen.placementmodifier.HeightRangePlacementModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HeightRangePlacementModifier.class)
interface HeightPlacementAccess extends BoundedNetherPlacement.Height {
    @Override @Accessor("height") HeightProvider unbound$heightProvider();
}
