package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactPredicateRanges;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.function.Predicate;
import net.minecraft.advancement.criterion.TravelCriterion;
import net.minecraft.predicate.NumberRange;
import net.minecraft.predicate.entity.DistancePredicate;
import net.minecraft.predicate.entity.LocationPredicate;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** Native criterion/player-predicate/grant logic receives exact logical distance and start-location checks. */
public final class LogicalTravelCriteria {
    private LogicalTravelCriteria() { }
    public interface CriterionAccess { void unbound$triggerExact(ServerPlayerEntity player, Predicate<TravelCriterion.Conditions> predicate); }
    public interface ConditionsAccess { LocationPredicate unbound$start(); DistancePredicate unbound$distance(); }
    public interface DistanceAccess {
        NumberRange.FloatRange unbound$x(); NumberRange.FloatRange unbound$y(); NumberRange.FloatRange unbound$z();
        NumberRange.FloatRange unbound$horizontal(); NumberRange.FloatRange unbound$absolute();
    }
    public interface LocationAccess {
        NumberRange.FloatRange unbound$x(); NumberRange.FloatRange unbound$y(); NumberRange.FloatRange unbound$z();
        RegistryKey<World> unbound$dimension(); boolean unbound$requiresGeometry(); LocationPredicate unbound$geometry();
    }
    public static void trigger(TravelCriterion criterion, ServerPlayerEntity player, GameplayPosition start, GameplayPosition end) {
        ((CriterionAccess)criterion).unbound$triggerExact(player, conditions -> matches(conditions, player.getServerWorld(), start, end));
    }
    public static boolean matches(TravelCriterion.Conditions conditions, ServerWorld world, GameplayPosition start, GameplayPosition end) {
        var view = (ConditionsAccess)conditions;
        return location(view.unbound$start(), world, start) && distance(view.unbound$distance(), start, end);
    }
    public static boolean distance(DistancePredicate predicate, GameplayPosition start, GameplayPosition end) {
        if (!start.space().equals(end.space()) && !(LogicalDimensionPredicates.matches(World.OVERWORLD, key(start))
                && LogicalDimensionPredicates.matches(World.OVERWORLD, key(end)))) return false;
        var x = ExactDecimal.of(start.x().absoluteBlock()).add(start.x().fraction()).subtract(ExactDecimal.of(end.x().absoluteBlock()).add(end.x().fraction()));
        var y = ExactDecimal.of(start.y().absoluteBlock()).add(start.y().fraction()).subtract(ExactDecimal.of(end.y().absoluteBlock()).add(end.y().fraction()));
        var z = ExactDecimal.of(start.z().absoluteBlock()).add(start.z().fraction()).subtract(ExactDecimal.of(end.z().absoluteBlock()).add(end.z().fraction()));
        var nativeX = ExactPredicateRanges.nativeDisplacement(x); var nativeY = ExactPredicateRanges.nativeDisplacement(y);
        var nativeZ = ExactPredicateRanges.nativeDisplacement(z);
        if (nativeX.isPresent() && nativeY.isPresent() && nativeZ.isPresent())
            return predicate.test(0, 0, 0, nativeX.getAsDouble(), nativeY.getAsDouble(), nativeZ.getAsDouble());
        var view = (DistanceAccess)predicate;
        return range(x.abs(), view.unbound$x()) && range(y.abs(), view.unbound$y()) && range(z.abs(), view.unbound$z())
                && norm(x, ExactDecimal.ZERO, z, view.unbound$horizontal()) && norm(x, y, z, view.unbound$absolute());
    }
    public static boolean location(LocationPredicate predicate, ServerWorld world, GameplayPosition start) {
        var view = (LocationAccess)predicate;
        var dimension = RegistryKey.of(RegistryKeys.WORLD, new Identifier(start.space().value()));
        if (!LogicalDimensionPredicates.matches(view.unbound$dimension(), dimension)
                || !range(ExactDecimal.of(start.x().absoluteBlock()).add(start.x().fraction()), view.unbound$x()) || !range(ExactDecimal.of(start.y().absoluteBlock()).add(start.y().fraction()), view.unbound$y())
                || !range(ExactDecimal.of(start.z().absoluteBlock()).add(start.z().fraction()), view.unbound$z())) return false;
        if (!view.unbound$requiresGeometry()) return true;
        // Vanilla fails block/biome/light/structure tests when that start chunk is unavailable.
        // A remote logical address must not be replaced with a reused bounded physical slot.
        if (!world.getRegistryKey().equals(dimension)) return false;
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        if (live == null) return false;
        try {
            var at = live.state().project(start);
            return view.unbound$geometry().test(world, at.x(), at.y(), at.z());
        } catch (IllegalArgumentException unavailable) { return false; }
    }
    private static boolean range(ExactDecimal value, NumberRange.FloatRange range) {
        return ExactPredicateRanges.test(value, range.getMin(), range.getMax());
    }
    private static boolean norm(ExactDecimal x, ExactDecimal y, ExactDecimal z, NumberRange.FloatRange range) {
        return ExactPredicateRanges.norm(x, y, z, range.getMin(), range.getMax());
    }
    private static RegistryKey<World> key(GameplayPosition position) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier(position.space().value()));
    }
}
