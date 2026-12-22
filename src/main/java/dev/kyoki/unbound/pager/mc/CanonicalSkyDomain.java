package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.LightingProvider;

/** D26's native SKY source and its AIR halo, retained by the existing incremental light engine. */
public final class CanonicalSkyDomain {
    private CanonicalSkyDomain() { }

    public interface Tracked {
        Domain unbound$skyDomain();
        void unbound$skyDomain(Domain domain);
    }

    /** Source geometry and permitted light are separate: the one-section source halo has AIR geometry. */
    public record Domain(int geometryBottom, int geometryTop, int lightBottom, int lightTop, int islandStart) {
        public Domain(int geometryBottom, int geometryTop, int lightBottom, int lightTop) {
            this(geometryBottom, geometryTop, lightBottom, lightTop, Integer.MAX_VALUE);
        }
        public Domain {
            if (geometryBottom > geometryTop || lightBottom > lightTop
                    || Math.floorMod(geometryBottom, 16) != 0 || geometryTop != Integer.MAX_VALUE && Math.floorMod(geometryTop, 16) != 0
                    || Math.floorMod(lightBottom, 16) != 0 || lightTop != Integer.MAX_VALUE && Math.floorMod(lightTop, 16) != 0)
                throw new IllegalArgumentException("SKY source and halo must use aligned bounded chart rows");
        }
        public static Domain amplified(int bottom, int top) {
            return bottom == top ? new Domain(bottom, top, 0, 0)
                    : new Domain(bottom, top, Math.subtractExact(bottom, 16), Math.addExact(top, 16));
        }
        public static Domain overworld(int bottom) { return new Domain(bottom, Integer.MAX_VALUE, Math.subtractExact(bottom, 16), Integer.MAX_VALUE); }
        public static Domain skyIslands(int bottom, int start) {
            return new Domain(bottom, Integer.MAX_VALUE, Math.subtractExact(bottom, 16), Integer.MAX_VALUE, start);
        }
        public boolean layered() { return islandStart != Integer.MAX_VALUE; }
        public boolean island(int y) { return layered() && y >= islandStart; }
        public boolean geometry(int y) { return y >= geometryBottom && y < geometryTop; }
        public boolean light(int y) { return y >= lightBottom && y < lightTop; }
        public boolean section(int y) { long bottom = (long)y * 16; return bottom >= lightBottom && bottom < lightTop; }
    }

    /** Initial setup runs before native refresh/INITIALIZE_LIGHT; private source providers stay ordinary vanilla. */
    public static boolean configure(ServerLightingProvider lighting, Chunk chunk) {
        ServerWorld world = lighting instanceof CanonicalSkyLight.GuardTracked tracked ? tracked.unbound$skyWorld() : null;
        if (world == null || !world.getDimension().hasSkyLight()
                || !(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)) return false;
        GenerationContext active = GenerationContext.current();
        GenerationContext context = active != null && active.generator() == generator ? active : generator.context();
        var terrain = VerticalTerrain.window(generator.verticalProfile(), context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        Domain domain = terrain.skyIslands(chunk.getTopY() - 1) ? Domain.skyIslands(terrain.nativeBottom(), terrain.nativeTop())
                : Domain.overworld(generator.verticalProfile() == VerticalTerrain.Profile.NATIVE
                        ? chunk.getBottomY() : terrain.nativeBottom());
        Domain old = of(chunk.getChunkSkyLight());
        install(lighting, chunk, domain);
        return !domain.equals(old);
    }

    public static void install(LightingProvider lighting, Chunk chunk, Domain domain) {
        ((Tracked)chunk.getChunkSkyLight()).unbound$skyDomain(domain);
        if (lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?> sky && sky instanceof Tracked tracked) {
            tracked.unbound$skyDomain(domain);
            ((Tracked)sky.lightStorage).unbound$skyDomain(domain);
        }
    }
    public static Domain of(Object tracked) { return tracked instanceof Tracked owner ? owner.unbound$skyDomain() : null; }
    public static boolean allowsSection(Object tracked, long section) {
        Domain domain = of(tracked); return domain == null || domain.section(ChunkSectionPos.unpackY(section));
    }
    /** A native SKY decrease can re-enqueue a direct source on the other side of a
     * group floor. Keep both queue directions and sparse downward copies inside
     * the atmosphere used by the original source sweep. BLOCK is independent. */
    public static boolean allowsSkyTransfer(Domain domain, long source, long targetSection) {
        if (domain == null) return true;
        int sectionY = ChunkSectionPos.unpackY(targetSection);
        if (!domain.section(sectionY)) return false;
        if (!domain.layered()) return true;
        int from = BlockPos.unpackLongY(source);
        if ((from >> 4) == sectionY) return true;
        int to = sectionY * 16;
        if (!domain.island(from)) return !domain.island(to);
        return domain.island(to) && SkyIslandLight.groupBottom(from) == SkyIslandLight.groupBottom(to);
    }

    public static boolean allowsBlock(Object tracked, long position) {
        Domain domain = of(tracked); return domain == null || domain.light(BlockPos.unpackLongY(position));
    }

    public static BlockView geometry(BlockView original, Domain domain) {
        if (domain == null) return original;
        return new BlockView() {
            @Override public int getBottomY() { return original.getBottomY(); }
            @Override public int getHeight() { return original.getHeight(); }
            @Override public BlockEntity getBlockEntity(BlockPos position) { return domain.geometry(position.getY()) ? original.getBlockEntity(position) : null; }
            @Override public BlockState getBlockState(BlockPos position) { return domain.geometry(position.getY()) ? original.getBlockState(position) : Blocks.AIR.getDefaultState(); }
            @Override public FluidState getFluidState(BlockPos position) { return getBlockState(position).getFluidState(); }
        };
    }

    /** Native calculateSurfaceY's face predicate and empty-section skip, over only the accepted geometry. */
    public static void refresh(ChunkSkyLight sky, Chunk chunk, Domain domain) {
        BlockView view = CanonicalSkyBoundary.geometry(chunk, domain);
        int bottom = domain == null ? chunk.getBottomSectionCoord() : Math.max(chunk.getBottomSectionCoord(), Math.floorDiv(domain.geometryBottom(), 16));
        int geometryTop = domain == null ? Integer.MAX_VALUE : Math.min(domain.geometryTop(), domain.islandStart());
        int top = geometryTop == Integer.MAX_VALUE ? chunk.getTopSectionCoord() - 1
                : Math.min(chunk.getTopSectionCoord() - 1, Math.floorDiv(geometryTop - 1, 16));
        var upperPos = new BlockPos.Mutable(); var lowerPos = new BlockPos.Mutable();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int cutoff = chunk.getBottomY() - 1;
            // A physical clip inside the native source must retain its actual upper face.
            // At D26's source edge the masked view deliberately supplies canonical AIR.
            BlockState upper = top == chunk.getTopSectionCoord() - 1
                    ? view.getBlockState(upperPos.set(x, chunk.getTopY(), z)) : Blocks.AIR.getDefaultState();
            search: for (int sectionY = top; sectionY >= bottom; sectionY--) {
                var section = chunk.getSection(chunk.sectionCoordToIndex(sectionY));
                if (section.isEmpty()) { upper = Blocks.AIR.getDefaultState(); continue; }
                for (int y = 15; y >= 0; y--) {
                    int blockY = sectionY * 16 + y;
                    BlockState lower = section.getBlockState(x, y, z);
                    upperPos.set(x, blockY + 1, z); lowerPos.set(x, blockY, z);
                    if (ChunkSkyLight.faceBlocksLight(view, upperPos, upper, lowerPos, lower)) { cutoff = blockY + 1; break search; }
                    upper = lower;
                }
            }
            sky.set(x + z * 16, cutoff);
        }
        NativeSkyCutoff.apply(sky);
        if (domain != null && domain.layered()) SkyIslandLight.refresh(sky, chunk, domain);
    }
}
