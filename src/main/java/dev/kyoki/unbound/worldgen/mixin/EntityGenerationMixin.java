package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EntityGeneration;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reset constructor RNG before subclasses consume it, only inside the two explicit worldgen scopes. */
@Mixin(Entity.class)
public abstract class EntityGenerationMixin {
    @Shadow @Final protected Random random;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$deterministicConstruction(EntityType<?> type, World world, CallbackInfo callback) {
        EntityGeneration.initialize((Entity)(Object)this, random);
    }
}
