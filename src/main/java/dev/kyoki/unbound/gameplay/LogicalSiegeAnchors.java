package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.state.LogicalBlockAnchors;
import java.util.Map;
import java.util.Optional;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The native siege's one runtime start position uses the shared exact block-slot registry. */
public final class LogicalSiegeAnchors {
    private static final String START = "siege_start";
    private LogicalSiegeAnchors() { }
    public interface Access {
        State unbound$siegeAnchors();
        boolean unbound$siegeStarted();
        BlockPos unbound$siegeStart();
        void unbound$siegeStart(BlockPos start);
    }
    public static boolean prepare(Access siege, ServerWorld world) {
        if (!LogicalOverworldGameplay.handles(world) || !siege.unbound$siegeStarted()) return true;
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        var projected = siege.unbound$siegeAnchors().project(live == null ? null : live.state(),
                siege.unbound$siegeStart(), world.getBottomY(), world.getTopY());
        if (projected.isEmpty()) return false;
        siege.unbound$siegeStart(projected.get()); return true;
    }
    public static void updated(Access siege, ServerWorld world) {
        if (!LogicalOverworldGameplay.handles(world) || !siege.unbound$siegeStarted()) return;
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        if (live == null) throw new IllegalStateException("Cannot start logical siege without its authoritative frame");
        siege.unbound$siegeAnchors().capture(live.state(), siege.unbound$siegeStart());
    }
    public static final class State {
        private final LogicalBlockAnchors slots = new LogicalBlockAnchors();
        public void capture(FrameState frame, BlockPos start) { slots.capture(frame, Map.of(START, start)); }
        public Optional<BlockPos> project(FrameState frame, BlockPos current, int bottom, int top) {
            slots.observe(Map.of(START, current));
            return slots.project(frame, bottom, top).map(positions -> positions.get(START));
        }
    }
}
