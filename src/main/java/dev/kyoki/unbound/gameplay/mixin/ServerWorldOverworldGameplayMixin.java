package dev.kyoki.unbound.gameplay.mixin;

import dev.kyoki.unbound.gameplay.LogicalOverworldGameplay;
import java.util.List;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.spawner.Spawner;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep native world ticking and spawners; restore only the omitted Overworld entry points. */
@Mixin(ServerWorld.class)
public abstract class ServerWorldOverworldGameplayMixin {
    @Shadow @Final @Mutable private List<Spawner> spawners;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$overworldSpawners(CallbackInfo ci) {
        spawners = LogicalOverworldGameplay.spawners((ServerWorld)(Object)this, spawners);
    }
    @Inject(method = "setTimeOfDay", at = @At("HEAD"), cancellable = true)
    private void unbound$explicitTime(long time, CallbackInfo ci) {
        if (LogicalOverworldGameplay.setTimeOfDay((ServerWorld)(Object)this, time)) ci.cancel();
    }
    @Inject(method = "setWeather", at = @At("HEAD"), cancellable = true)
    private void unbound$explicitWeather(int clear, int rain, boolean raining, boolean thundering, CallbackInfo ci) {
        if (LogicalOverworldGameplay.setWeather((ServerWorld)(Object)this, clear, rain, raining, thundering)) ci.cancel();
    }
    @Inject(method = "resetWeather", at = @At("HEAD"), cancellable = true)
    private void unbound$sleepWeather(CallbackInfo ci) {
        if (LogicalOverworldGameplay.resetWeather((ServerWorld)(Object)this)) ci.cancel();
    }
}
