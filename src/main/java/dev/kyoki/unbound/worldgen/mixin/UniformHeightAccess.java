package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.BoundedGlowstone;
import net.minecraft.world.gen.YOffset;
import net.minecraft.world.gen.heightprovider.UniformHeightProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(UniformHeightProvider.class)
interface UniformHeightAccess extends BoundedGlowstone.Range {
    @Override @Accessor("minOffset") YOffset unbound$minOffset();
    @Override @Accessor("maxOffset") YOffset unbound$maxOffset();
}
