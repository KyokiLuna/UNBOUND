package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.simulation.CanonicalPageSimulation;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The canonical page clocks belong to the same retained native chunk object as their sections. */
@Mixin(WorldChunk.class)
public abstract class PageSimulationChunkMixin implements CanonicalPageSimulation.Tracked {
    @Unique private CanonicalPageSimulation.State unbound$pages;
    @Override public CanonicalPageSimulation.State unbound$pageSimulation() { return unbound$pages; }
    @Override public void unbound$pageSimulation(CanonicalPageSimulation.State state) { unbound$pages = state; }
}
