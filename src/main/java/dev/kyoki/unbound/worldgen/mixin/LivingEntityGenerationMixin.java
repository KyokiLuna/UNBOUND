package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EntityGeneration;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Close LivingEntity's constructor-only global RNG path, including yaw saved by feature-created entities. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityGenerationMixin extends Entity {
    protected LivingEntityGenerationMixin(EntityType<?> type, World world) { super(type, world); }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/lang/Math;random()D"), require = 3, expect = 3)
    private double unbound$constructorRandom() {
        return EntityGeneration.constructorDouble(this.random);
    }
}
