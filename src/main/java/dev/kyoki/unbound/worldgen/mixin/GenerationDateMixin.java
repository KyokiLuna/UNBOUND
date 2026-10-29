package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationEnvironment;
import java.time.LocalDate;
import net.minecraft.entity.mob.AbstractSkeletonEntity;
import net.minecraft.entity.mob.ZombieEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** One shared environment hook for vanilla's two identical initialization-time calendar reads. */
@Mixin({ZombieEntity.class, AbstractSkeletonEntity.class})
public abstract class GenerationDateMixin {
    @Redirect(method = "initialize", at = @At(value = "INVOKE", target = "Ljava/time/LocalDate;now()Ljava/time/LocalDate;"))
    private LocalDate unbound$generationDate() { return GenerationEnvironment.date(); }
}
