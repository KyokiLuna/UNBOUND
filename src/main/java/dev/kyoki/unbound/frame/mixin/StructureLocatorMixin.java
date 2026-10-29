package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PhysicalCache;
import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.Map;
import net.minecraft.world.StructureLocator;
import net.minecraft.world.gen.structure.Structure;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Structure presence caches are keyed by physical chunk position. */
@Mixin(StructureLocator.class)
public abstract class StructureLocatorMixin implements PhysicalCache {
    @Shadow @Final private Long2ObjectMap<Object2IntMap<Structure>> cachedStructuresByChunkPos;
    @Shadow @Final private Map<Structure, Long2BooleanMap> generationPossibilityByStructure;

    @Override public void unbound$purgePhysicalCache() {
        this.cachedStructuresByChunkPos.clear();
        this.generationPossibilityByStructure.clear();
    }
}
