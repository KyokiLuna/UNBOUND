package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.spatial.GameplayPosition;
import java.util.Collection;
import java.util.LinkedHashSet;
import net.minecraft.block.Block;
import net.minecraft.server.world.BlockEvent;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Keeps vanilla's transient block events at exact logical addresses when physical slots are reused. */
public final class LogicalBlockEvents {
    private LogicalBlockEvents() { }

    public interface Access {
        State unbound$logicalBlockEvents();
        Collection<BlockEvent> unbound$queuedBlockEvents();
        Collection<BlockEvent> unbound$deferredBlockEvents();
    }

    private record Event(GameplayPosition position, Block block, int type, int data) { }

    /** Attached to the native world, with the same process lifetime as vanilla's transient event queue. */
    public static final class State {
        private FrameState nativeFrame;
        private final LinkedHashSet<Event> parked = new LinkedHashSet<>();
    }

    /**
     * Call after an origin commit on the server thread, before the world resumes processing events.
     * This also serves live translation: the state records which frame its native queues currently use,
     * so retrying a completed or interrupted commit cannot translate an event twice.
     */
    public static void translateAfterCommit(ServerWorld world, FrameState from, FrameState to) {
        if (!(world instanceof Access access)) throw new IllegalStateException("Native block-event queue hook is missing");
        State state = access.unbound$logicalBlockEvents();
        FrameState nativeFrame = state.nativeFrame == null ? from : state.nativeFrame;
        for (BlockEvent event : access.unbound$queuedBlockEvents()) capture(state, nativeFrame, event);
        for (BlockEvent event : access.unbound$deferredBlockEvents()) capture(state, nativeFrame, event);
        access.unbound$queuedBlockEvents().clear();
        access.unbound$deferredBlockEvents().clear();
        state.nativeFrame = to;
        for (var iterator = state.parked.iterator(); iterator.hasNext();) {
            Event event = iterator.next();
            if (!event.position().space().equals(to.space())) continue;
            BlockPos physical;
            try {
                var position = to.project(event.position());
                physical = BlockPos.ofFloored(position.x(), position.y(), position.z());
            } catch (IllegalArgumentException outsideWindow) {
                continue;
            }
            if (world.isOutOfHeightLimit(physical)) continue;
            world.addSyncedBlockEvent(physical, event.block(), event.type(), event.data());
            iterator.remove();
        }
    }

    private static void capture(State state, FrameState nativeFrame, BlockEvent event) {
        BlockPos position = event.pos();
        state.parked.add(new Event(nativeFrame.capture(position.getX(), position.getY(), position.getZ()),
                event.block(), event.type(), event.data()));
    }
}
