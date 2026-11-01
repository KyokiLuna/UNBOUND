package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactPredicateRanges;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.predicate.NumberRange;
import net.minecraft.server.world.ServerWorld;

/** Only native predicate coordinate ranges translate; their world/block/light queries stay physical. */
public final class LogicalLocationCoordinates {
    private LogicalLocationCoordinates() { }
    public static boolean test(ServerWorld world, int axis, NumberRange.FloatRange range, double physical) {
        if (range.isDummy() || !Double.isFinite(physical) || !RebaseEngine.isUnbound(world.getRegistryKey())) return range.test(physical);
        var context = GenerationContext.current();
        if (context != null && context.generator() == world.getChunkManager().getChunkGenerator())
            return test(context.frame(), context.canonicalY(), axis, range, physical);
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        return live == null ? range.test(physical) : test(live.state(), false, axis, range, physical);
    }
    static boolean test(FrameState frame, boolean canonicalY, int axis, NumberRange.FloatRange range, double physical) {
        if (range.isDummy() || !Double.isFinite(physical) || canonicalY && axis == 1) return range.test(physical);
        return switch (axis) {
            case 0 -> ExactPredicateRanges.coordinate(frame.origin().sectorX(), FrameConstants.SECTOR_BLOCKS, physical, range.getMin(), range.getMax());
            case 1 -> ExactPredicateRanges.coordinate(frame.originYBlocks(), 1, physical, range.getMin(), range.getMax());
            case 2 -> ExactPredicateRanges.coordinate(frame.origin().sectorZ(), FrameConstants.SECTOR_BLOCKS, physical, range.getMin(), range.getMax());
            default -> throw new IllegalArgumentException("Unknown location axis");
        };
    }
}
