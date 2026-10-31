package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.gameplay.LogicalRaidAnchors;
import java.util.Collection;
import java.util.Map;
import net.minecraft.server.network.DebugInfoSender;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.village.raid.Raid;
import net.minecraft.village.raid.RaidManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Raid identity/state is authoritative; only the registered physical view follows a frame change. */
@Mixin(RaidManager.class)
public abstract class RaidManagerMixin implements PhysicalCache {
    @Shadow @Final private Map<Integer, Raid> raids;

    @Override public void unbound$purgePhysicalCache() {
        LogicalRaidAnchors.projectAll(raids.values());
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/DebugInfoSender;sendRaids(Lnet/minecraft/server/world/ServerWorld;Ljava/util/Collection;)V"))
    private void unbound$debugOnlyCurrentOwners(ServerWorld world, Collection<Raid> values) {
        DebugInfoSender.sendRaids(world, LogicalRaidAnchors.visible(values));
    }
}
