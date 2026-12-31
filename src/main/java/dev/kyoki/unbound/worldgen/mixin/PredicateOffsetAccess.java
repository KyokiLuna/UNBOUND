package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherSimplePatch;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.gen.blockpredicate.OffsetPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(OffsetPredicate.class)
interface PredicateOffsetAccess extends NetherSimplePatch.Offset {
    @Override @Accessor("offset") Vec3i unbound$offset();
}
