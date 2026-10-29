package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import java.util.Map;
import net.minecraft.village.raid.Raid;
import net.minecraft.village.raid.RaidManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Raids hold physical centres. Phase 3 ends active raids at a rebase (known gap, DECISIONS D20). */
@Mixin(RaidManager.class)
public abstract class RaidManagerMixin implements PhysicalCache {
    @Shadow @Final private Map<Integer, Raid> raids;

    @Override public void unbound$purgePhysicalCache() {
        if (!this.raids.isEmpty()) {
            this.raids.clear();
            ((net.minecraft.world.PersistentState) (Object) this).markDirty();
        }
    }
}
