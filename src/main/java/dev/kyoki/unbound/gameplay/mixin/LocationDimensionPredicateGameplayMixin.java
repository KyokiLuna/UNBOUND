package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalDimensionPredicates;
import dev.kyoki.unbound.gameplay.LogicalTravelCriteria;
import dev.kyoki.unbound.gameplay.LogicalLocationCoordinates;
import net.minecraft.predicate.NumberRange;
import net.minecraft.predicate.BlockPredicate;
import net.minecraft.predicate.FluidPredicate;
import net.minecraft.predicate.LightPredicate;
import net.minecraft.predicate.entity.LocationPredicate;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** All native block/biome/structure/light checks continue against the real world. */
@Mixin(LocationPredicate.class)
public abstract class LocationDimensionPredicateGameplayMixin implements LogicalTravelCriteria.LocationAccess {
    @Shadow @Final private NumberRange.FloatRange x, y, z;
    @Shadow @Final private RegistryKey<World> dimension;
    @Shadow @Final private RegistryKey<Biome> biome;
    @Shadow @Final private RegistryKey<Structure> feature;
    @Shadow @Final private Boolean smokey;
    @Shadow @Final private LightPredicate light;
    @Shadow @Final private BlockPredicate block;
    @Shadow @Final private FluidPredicate fluid;
    @Override public NumberRange.FloatRange unbound$x() { return x; }
    @Override public NumberRange.FloatRange unbound$y() { return y; }
    @Override public NumberRange.FloatRange unbound$z() { return z; }
    @Override public RegistryKey<World> unbound$dimension() { return dimension; }
    @Override public boolean unbound$requiresGeometry() {
        return biome != null || feature != null || smokey != null || light != LightPredicate.ANY || block != BlockPredicate.ANY || fluid != FluidPredicate.ANY;
    }
    @Override public LocationPredicate unbound$geometry() {
        return new LocationPredicate(NumberRange.FloatRange.ANY, NumberRange.FloatRange.ANY, NumberRange.FloatRange.ANY,
                biome, feature, null, smokey, light, block, fluid);
    }
    @Redirect(method = "test", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;getRegistryKey()Lnet/minecraft/registry/RegistryKey;"))
    private RegistryKey<World> unbound$logicalDimension(ServerWorld world) {
        return LogicalDimensionPredicates.nativeView(dimension, world.getRegistryKey());
    }
    @Redirect(method = "test", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/predicate/NumberRange$FloatRange;test(D)Z", ordinal = 0))
    private boolean unbound$logicalX(NumberRange.FloatRange range, double value, ServerWorld world, double x, double y, double z) {
        return LogicalLocationCoordinates.test(world, 0, range, value);
    }
    @Redirect(method = "test", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/predicate/NumberRange$FloatRange;test(D)Z", ordinal = 1))
    private boolean unbound$logicalY(NumberRange.FloatRange range, double value, ServerWorld world, double x, double y, double z) {
        return LogicalLocationCoordinates.test(world, 1, range, value);
    }
    @Redirect(method = "test", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/predicate/NumberRange$FloatRange;test(D)Z", ordinal = 2))
    private boolean unbound$logicalZ(NumberRange.FloatRange range, double value, ServerWorld world, double x, double y, double z) {
        return LogicalLocationCoordinates.test(world, 2, range, value);
    }
}
