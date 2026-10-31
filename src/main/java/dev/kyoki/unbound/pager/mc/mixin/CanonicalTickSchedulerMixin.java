package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import dev.kyoki.unbound.pager.mc.CanonicalTickScheduler;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.Tick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserve the native queue's deadlines and tie order before ordinary activation can replace them. */
@Mixin(ChunkTickScheduler.class)
public abstract class CanonicalTickSchedulerMixin<T> implements CanonicalTickScheduler<T> {
    @Shadow private List<Tick<T>> ticks;
    @Shadow protected abstract void queueTick(OrderedTick<T> tick);
    @Unique private CanonicalTickMetadata.Saved<T> unbound$saved;
    @Override public void unbound$canonicalTicks(CanonicalTickMetadata.Saved<T> saved) { unbound$saved = saved; }
    @Override public CanonicalTickMetadata.Saved<T> unbound$canonicalTicks() { return unbound$saved; }

    @Inject(method = "create", at = @At("RETURN"))
    private static <T> void unbound$readOrder(NbtList entries, Function<String, Optional<T>> types, ChunkPos pos,
            CallbackInfoReturnable<ChunkTickScheduler<T>> cir) {
        var saved = CanonicalTickMetadata.read(entries, types, pos);
        if (!saved.isEmpty()) ((CanonicalTickScheduler<T>)cir.getReturnValue()).unbound$canonicalTicks(saved);
    }

    @Inject(method = "disable", at = @At("HEAD"), cancellable = true)
    private void unbound$activateOrder(long time, CallbackInfo ci) {
        if (unbound$saved == null || ticks == null) return;
        unbound$saved.activate(ticks, time, this::queueTick);
        ticks = null;
        unbound$saved = null;
        ci.cancel();
    }
}
