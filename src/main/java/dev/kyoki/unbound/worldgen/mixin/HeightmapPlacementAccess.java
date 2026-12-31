package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BoundedNetherPlacement;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.placementmodifier.HeightmapPlacementModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HeightmapPlacementModifier.class)
interface HeightmapPlacementAccess extends BoundedNetherPlacement.Surface {
    @Override @Accessor("heightmap") Heightmap.Type unbound$heightmap();
}
