package dev.kyoki.unbound.worldgen;

import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;

/** The two native NOISE heightmaps see at most one ascending update per source column. */
public final class NativeNoiseHeightmaps {
    private record Source(GenerationContext context, ProtoChunk chunk) { }
    private static final ThreadLocal<Source> CURRENT = new ThreadLocal<>();

    private NativeNoiseHeightmaps() { }

    /** Only the private raw producer calls this. Nested runs must not inherit its owner. */
    static void withPrivateSource(GenerationContext context, ProtoChunk chunk, boolean trusted, Runnable noise) {
        Source previous = CURRENT.get();
        Source source = previous == null && trusted && pristine(chunk) ? new Source(context, chunk) : null;
        if (source == null && previous == null) {
            noise.run();
            return;
        }
        CURRENT.set(source);
        try { noise.run(); }
        finally { CURRENT.set(previous); }
    }

    private static boolean pristine(ProtoChunk chunk) {
        if (chunk.getClass() != ProtoChunk.class || chunk.getStatus() != ChunkStatus.BIOMES
                || chunk.getBlendingData() != null || chunk.hasBelowZeroRetrogen() || chunk.isLightOn()
                || !chunk.getHeightmaps().isEmpty()) return false;
        for (var section : chunk.getSectionArray())
            if (section.getClass() != ChunkSection.class || section.getBlockStateContainer().getClass() != PalettedContainer.class
                    || !section.isEmpty() || section.hasAny(state -> state != Blocks.AIR.getDefaultState())) return false;
        return true;
    }

    /** The wrapper is a NOISE method local. All readers of the chunk still see the original map. */
    public static Heightmap writer(Chunk chunk, Heightmap.Type type, Heightmap actual, ChunkNoiseSampler sampler) {
        Source source = CURRENT.get();
        if (source == null || chunk != source.chunk() || GenerationContext.current() != source.context()
                || actual.getClass() != Heightmap.class || (type != Heightmap.Type.OCEAN_FLOOR_WG && type != Heightmap.Type.WORLD_SURFACE_WG))
            return actual;
        // The native fill creates its sampler before obtaining the maps. Use the same exact
        // invocation/shape/callback admission as its existing cell optimizations.
        NativeSolidCells.attach(sampler, chunk);
        if (!NativeSolidCells.ownsCellFill(sampler)) return actual;
        for (long word : actual.asLongArray()) if (word != 0L) return actual;
        return new FirstHeight(chunk, type, actual);
    }

    private static final class FirstHeight extends Heightmap {
        private final Heightmap actual;
        private final Predicate<BlockState> predicate;
        private final long[] complete = new long[4];

        FirstHeight(Chunk chunk, Heightmap.Type type, Heightmap actual) {
            super(chunk, type);
            this.actual = actual;
            this.predicate = type.getBlockPredicate();
        }

        @Override public boolean trackUpdate(int x, int y, int z, BlockState state) {
            // For each XZ, the pinned NOISE loop visits each Y at most once in descending order.
            // Before a hit the map is empty. After it, all native trackUpdate calls return false.
            int column = x + z * 16;
            int word = column >>> 6;
            long mask = 1L << column;
            if ((complete[word] & mask) != 0 || !predicate.test(state)) return false;
            actual.set(x, z, y + 1);
            complete[word] |= mask;
            return true;
        }
    }
}
