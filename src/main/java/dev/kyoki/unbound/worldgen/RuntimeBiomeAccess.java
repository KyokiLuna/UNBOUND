package dev.kyoki.unbound.worldgen;

import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;

/** Resolves the owner of runtime Voronoi sampling without scoping unrelated native world work. */
public final class RuntimeBiomeAccess {
    private RuntimeBiomeAccess() { }

    public static GenerationContext context(BiomeAccess.Storage storage) {
        if (storage instanceof ServerWorld world) return forGenerator(world.getChunkManager().getChunkGenerator());
        // Client frames arrive with the later frame protocol. Never borrow a server's active frame.
        if (storage instanceof World) return null;
        // Private generation regions and withSource lambdas already carry their exact captured scope.
        return GenerationContext.current();
    }

    static GenerationContext forGenerator(ChunkGenerator generator) {
        if (!(generator instanceof LogicalChunkGenerator logical)) return null;
        var active = GenerationContext.current();
        return active != null && active.generator() == logical ? active : logical.context();
    }
}
