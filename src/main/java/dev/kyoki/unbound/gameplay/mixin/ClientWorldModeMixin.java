package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.frame.DimensionMode;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ClientWorld.class)
public abstract class ClientWorldModeMixin implements DimensionMode.View {
    @Unique private final DimensionMode unbound$dimensionMode = new DimensionMode();
    @Override public DimensionMode unbound$mode() { return unbound$dimensionMode; }
}
