package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationOrdering;
import dev.kyoki.unbound.worldgen.LogicalTickScheduler;
import java.util.List;
import java.util.ArrayList;
import java.util.Queue;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.nbt.NbtList;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkTickScheduler.class)
public abstract class GenerationTickSchedulerMixin<T> implements LogicalTickScheduler<T>, dev.kyoki.unbound.simulation.SimulationCatchUp.PendingScheduler {
    @Shadow private List<Tick<T>> ticks;
    @Shadow @Final private Queue<OrderedTick<T>> tickQueue;
    @Shadow @Final private Set<OrderedTick<?>> queuedTicks;
    @Unique private boolean unbound$logical;

    @Override public void unbound$restoreSavedEpoch(long savedTime) {
        ((ChunkTickScheduler<T>)(Object)this).disable(savedTime);
    }

    @Override public void unbound$logical() { unbound$logical = true; }
    @Override public void unbound$normalizeFresh(Function<T, String> names) { ticks = GenerationOrdering.freshTicks(ticks, names); }

    @Inject(method = "scheduleTick(Lnet/minecraft/world/tick/OrderedTick;)V", at = @At("HEAD"), cancellable = true)
    private void unbound$keepUnactivatedGenerationDelay(OrderedTick<T> tick, CallbackInfo ci) {
        if (!unbound$logical || ticks == null) return;
        Tick<T> relative = GenerationOrdering.relativePostProcessingTick(tick);
        if (relative == null) return;
        // ChunkTickScheduler.disable:118-125 unpacks this native relative list at the recipient's
        // activation time. Existing absolute gameplay queues and loaded entries are never rewritten.
        if (queuedTicks.add(tick)) {
            var pending = new ArrayList<>(ticks); // Native FULL deserialization may supply an immutable list.
            pending.add(relative);
            ticks = pending;
        }
        ci.cancel();
    }

    @Inject(method = "toNbt(JLjava/util/function/Function;)Lnet/minecraft/nbt/NbtList;", at = @At("HEAD"), cancellable = true)
    private void unbound$saveExecutionOrder(long time, Function<T, String> names, CallbackInfoReturnable<NbtList> cir) {
        if (unbound$logical) cir.setReturnValue(GenerationOrdering.serialize(time, names, ticks, tickQueue));
    }
}
