package dev.kyoki.unbound.pager.mc;

import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;

/** Native SKY over complete bounded geometry, supplied source cutoffs, and a real tracked upper guard. */
final class CanonicalSkySources {
    private CanonicalSkySources() { }
    static LightingProvider solve(Map<Long, ProtoChunk> chunks, Map<Long, int[]> floors) {
        return solve(chunks, floors, null);
    }

    static LightingProvider solve(Map<Long, ProtoChunk> chunks, Map<Long, int[]> floors, CanonicalSkyDomain.Domain domain) {
        var middle = chunks.values().iterator().next();
        var provider = new LightingProvider(new Source(chunks, middle.getBottomY(), middle.getHeight()), false, true);
        for (var chunk : chunks.values()) {
            NativeSkyCutoff.clear(chunk.getChunkSkyLight());
            if (domain != null) CanonicalSkyDomain.install(provider, chunk, domain);
            chunk.refreshSurfaceY();
            int[] supplied = floors.get(chunk.getPos().toLong());
            if (supplied != null) NativeSkyCutoff.install(chunk.getChunkSkyLight(), supplied);
            // The serialized top halo must lie below the highest tracked row. Otherwise native
            // SkyLightStorage returns15 above its highest array regardless of a saved zero field.
            for (int y = chunk.getBottomSectionCoord() - 1; y <= chunk.getTopSectionCoord() + 1; y++) {
                var section = ChunkSectionPos.from(chunk.getPos(), y);
                provider.setSectionStatus(section, false);
                provider.enqueueSectionData(LightType.SKY, section, new ChunkNibbleArray());
            }
        }
        drain(provider);
        for (var chunk : chunks.values()) provider.propagateLight(chunk.getPos());
        // Native propagateLight writes copy-on-write nibble arrays directly. In an entirely
        // open column it need not enqueue a propagation event, so hasUpdates() can be false
        // while those new arrays still await notifyChanges(). Publish that native work once.
        provider.doLightUpdates();
        drain(provider); return provider;
    }
    private static void drain(LightingProvider provider) { while (provider.hasUpdates()) provider.doLightUpdates(); }
    private static final class Source implements ChunkProvider {
        final Map<Long, ProtoChunk> chunks;
        final BlockView view;
        Source(Map<Long, ProtoChunk> chunks, int bottom, int height) {
            this.chunks = chunks;
            this.view = new BlockView() {
                @Override public int getBottomY() { return bottom; }
                @Override public int getHeight() { return height; }
                @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
                @Override public BlockState getBlockState(BlockPos pos) {
                    var chunk = chunks.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4));
                    return chunk == null ? Blocks.BEDROCK.getDefaultState() : chunk.getBlockState(pos);
                }
                @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            };
        }
        @Override public LightSourceView getChunk(int x, int z) { return chunks.get(ChunkPos.toLong(x, z)); }
        @Override public BlockView getWorld() { return view; }
    }
}
