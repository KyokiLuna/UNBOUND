package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationOrdering;
import dev.kyoki.unbound.worldgen.LogicalTickScheduler;
import java.util.List;
import java.util.Queue;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkTickScheduler.class)
public abstract class GenerationTickSchedulerMixin<T> implements LogicalTickScheduler<T> {
    @Shadow private List<Tick<T>> ticks;
    @Shadow @Final private Queue<OrderedTick<T>> tickQueue;
    @Unique private boolean unbound$logical;

    @Override public void unbound$logical() { unbound$logical = true; }
    @Override public void unbound$normalizeFresh(Function<T, String> names) { ticks = GenerationOrdering.freshTicks(ticks, names); }

    @Inject(method = "toNbt(JLjava/util/function/Function;)Lnet/minecraft/nbt/NbtList;", at = @At("HEAD"), cancellable = true)
    private void unbound$saveExecutionOrder(long time, Function<T, String> names, CallbackInfoReturnable<NbtList> cir) {
        if (unbound$logical) cir.setReturnValue(GenerationOrdering.serialize(time, names, ticks, tickQueue));
    }
}
