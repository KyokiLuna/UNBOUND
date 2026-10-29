package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.EntityGeneration;
import java.util.UUID;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Fresh attribute IDs are persisted gameplay state, including MobEntity's random spawn bonus. */
@Mixin(EntityAttributeModifier.class)
public abstract class ModifierGenerationMixin {
    // The delegation's arguments are evaluated before this/super, so the redirect must be static.
    @Redirect(method = "<init>(Ljava/lang/String;DLnet/minecraft/entity/attribute/EntityAttributeModifier$Operation;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/MathHelper;randomUuid(Lnet/minecraft/util/math/random/Random;)Ljava/util/UUID;"),
            require = 1, expect = 1)
    private static UUID unbound$freshModifierId(Random vanilla, String name, double value,
                                               EntityAttributeModifier.Operation operation) {
        return EntityGeneration.modifierUuid(vanilla, name);
    }
}
