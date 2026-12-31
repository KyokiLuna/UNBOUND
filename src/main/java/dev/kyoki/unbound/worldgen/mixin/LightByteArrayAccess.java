package dev.kyoki.unbound.worldgen.mixin;

import net.minecraft.nbt.NbtByteArray;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Replace the private array on first writable access without exposing a shared backing. */
@Mixin(NbtByteArray.class)
public interface LightByteArrayAccess {
    @Accessor("value") void unbound$ownLightBytes(byte[] bytes);
}
