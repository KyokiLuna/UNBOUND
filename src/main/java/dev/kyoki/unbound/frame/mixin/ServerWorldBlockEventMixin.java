package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.LogicalBlockEvents;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.world.BlockEvent;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Exposes both native block-event buffers to the ordinary logical-address lifecycle helper. */
@Mixin(ServerWorld.class)
abstract class ServerWorldBlockEventMixin implements LogicalBlockEvents.Access {
    @Shadow @Final private ObjectLinkedOpenHashSet<BlockEvent> syncedBlockEventQueue;
    @Shadow @Final private List<BlockEvent> blockEventQueue;
    @Unique private final LogicalBlockEvents.State unbound$logicalBlockEvents = new LogicalBlockEvents.State();

    @Override public LogicalBlockEvents.State unbound$logicalBlockEvents() { return this.unbound$logicalBlockEvents; }
    @Override public Collection<BlockEvent> unbound$queuedBlockEvents() { return this.syncedBlockEventQueue; }
    @Override public Collection<BlockEvent> unbound$deferredBlockEvents() { return this.blockEventQueue; }
}
