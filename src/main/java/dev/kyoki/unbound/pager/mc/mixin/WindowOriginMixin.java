package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.RuntimeWindows;
import net.minecraft.world.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Server-only provenance on the generated object. Never part of the type codec or an authored type. */
@Mixin(DimensionType.class)
abstract class WindowOriginMixin implements RuntimeWindows.Origin {
    @Unique private DimensionType unbound$source;

    @Override public DimensionType unbound$windowSource() { return unbound$source; }

    @Override public void unbound$setWindowSource(DimensionType source) {
        if (unbound$source != null) throw new IllegalStateException("Cannot replace a runtime window source");
        unbound$source = source;
    }
}
