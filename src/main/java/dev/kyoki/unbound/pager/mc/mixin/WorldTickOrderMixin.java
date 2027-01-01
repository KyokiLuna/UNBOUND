package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(World.class)
public abstract class WorldTickOrderMixin implements CanonicalTickMetadata.OrderFloor {
    @Shadow private long tickOrder;

    @Override public void unbound$resumeTickOrder(long next) {
        tickOrder = Math.max(tickOrder, next);
    }
}
