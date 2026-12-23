package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightNotifications;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import net.minecraft.world.chunk.light.LightStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep native writes/propagation; avoid reinserting an already covered notification range. */
@Mixin(LightStorage.class)
public abstract class LightStorageNotificationsMixin {
    @Shadow @Final protected LongSet notifySections;
    @Unique private final GenerationLightNotifications unbound$notifications = new GenerationLightNotifications();
    // In 1.20.1 set passes notifySections::add on every write. Keep one
    // equivalent consumer per storage so that captured reference need not escape.
    @Unique private final LongConsumer unbound$addNotification = section -> notifySections.add(section);

    @Redirect(method = "set", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/util/math/ChunkSectionPos;forEachChunkSectionAround(JLit/unimi/dsi/fastutil/longs/LongConsumer;)V"))
    private void unbound$coveredNotifications(long position, LongConsumer ignored) {
        unbound$notifications.around(position, unbound$addNotification);
    }

    // Pinned LightStorage.notifyChanges clears dirtySections first, then notifySections.
    // Reset at that exact clear rather than method entry/return: onLightUpdate callbacks
    // may reenter, and a failed callback leaves the existing native set unconsumed.
    @Redirect(method = "notifyChanges", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongSet;clear()V", ordinal = 1))
    private void unbound$consumedNotifications(LongSet sections) {
        unbound$notifications.cleared();
        sections.clear();
    }
}
