package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.Stratum;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.worldgen.CanonicalLighting;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.registry.Registry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.light.LightingProvider;

/** BLOCK uses saved boundary geometry; SKY retains the complete finite source chart rather than its cut. */
public final class CanonicalWindowLighting {
    private CanonicalWindowLighting() { }

    public static Field solve(ChunkPos center, Map<Long, ProtoChunk> geometry, Registry<Biome> biomes,
            Optional<Stratum.PhysicalBand> sourceBand, VerticalTerrain.Window extension, boolean hasSky) {
        return solve(center, geometry, biomes, sourceBand, extension, hasSky, FrameState.zero(new SpaceId("unbound:overworld")), Map.of());
    }

    public static Field solve(ChunkPos center, Map<Long, ProtoChunk> geometry, Registry<Biome> biomes,
            Optional<Stratum.PhysicalBand> sourceBand, VerticalTerrain.Window extension, boolean hasSky,
            FrameState frame, Map<Long, ExactInteger[]> globalRoofs) {
        var block = CanonicalLighting.solveProvider(center, geometry, false);
        LightingProvider sky = null;
        Map<Long, ProtoChunk> skySources = Map.of();
        boolean upperVoid = extension.profile() == VerticalTerrain.Profile.NATIVE
                || extension.profile() == VerticalTerrain.Profile.OVERWORLD
                    && !extension.terrain(geometry.get(center.toLong()).getTopY() - 1);
        var centerGeometry = geometry.get(center.toLong());
        CanonicalSkyDomain.Domain islands = hasSky && extension.profile() == VerticalTerrain.Profile.AMPLIFIED
                && extension.nativeTop() < centerGeometry.getTopY()
                ? CanonicalSkyDomain.Domain.skyIslands(extension.nativeBottom(), extension.nativeTop()) : null;
        if (islands != null || hasSky && upperVoid) skySources = geometry;
        else if (hasSky && sourceBand.isPresent()) {
            var band = sourceBand.orElseThrow();
            var sources = new LinkedHashMap<Long, ProtoChunk>();
            for (var entry : geometry.entrySet()) {
                var original = entry.getValue();
                if (original.getBottomY() > band.minY() || original.getTopY() < band.maxYExclusive())
                    throw new IllegalArgumentException("SKY source must contain the complete finite native band");
                var source = new ProtoChunk(original.getPos(), UpgradeData.NO_UPGRADE_DATA,
                        HeightLimitView.create(band.minY(), band.maxYExclusive() - band.minY()), biomes, null);
                for (int index = 0; index < source.countVerticalSections(); index++) {
                    int y = source.sectionIndexToCoord(index);
                    source.getSectionArray()[index] = original.getSectionArray()[original.sectionCoordToIndex(y)];
                }
                source.setStatus(ChunkStatus.FEATURES);
                sources.put(entry.getKey(), source);
            }
            skySources = sources;
        }
        if (!skySources.isEmpty()) {
            var floors = new LinkedHashMap<Long, int[]>();
            for (var entry : skySources.entrySet()) {
                var source = entry.getValue(); int[] local = new int[256]; java.util.Arrays.fill(local, Integer.MIN_VALUE);
                if (upperVoid) {
                    var exact = globalRoofs.get(entry.getKey());
                    if (exact != null) {
                        int guardTop = source.getTopY() + 32;
                        for (int cell = 0; cell < 256; cell++) if (exact[cell] != null)
                            local[cell] = exact[cell].subtract(frame.originYBlocks()).max(ExactInteger.of(source.getBottomY() - 1))
                                    .min(ExactInteger.of(guardTop + 1)).intValueExact();
                    }
                }
                floors.put(entry.getKey(), local);
            }
            sky = CanonicalSkySources.solve(skySources, floors, islands);
        }
        return new Field(block, sky, skySources, sourceBand.orElse(null), extension, hasSky, islands);
    }

    public static final class Field {
        private final LightingProvider block, sky;
        private final Map<Long, ProtoChunk> skySources;
        private final Stratum.PhysicalBand band;
        private final VerticalTerrain.Window extension;
        private final boolean hasSky;
        private final CanonicalSkyDomain.Domain islands;
        private Field(LightingProvider block, LightingProvider sky, Map<Long, ProtoChunk> skySources, Stratum.PhysicalBand band,
                VerticalTerrain.Window extension, boolean hasSky, CanonicalSkyDomain.Domain islands) {
            this.islands = islands;
            this.block = block; this.sky = sky; this.skySources = skySources; this.band = band; this.extension = extension; this.hasSky = hasSky;
        }
        public int light(LightType type, BlockPos at) {
            if (type == LightType.BLOCK) return block.get(type).getLightLevel(at);
            int mode = skyMode(at.getY());
            return mode < 0 ? sky.get(type).getLightLevel(at) : mode;
        }
        private int skyMode(int y) {
            if (!hasSky) return 0;
            if (islands != null) return islands.light(y) ? -1 : 0;
            // Match D26 projection: native source plus its light halo wins over initialized extension zeros.
            if (sky != null && (band == null || y >= band.minY() - 16 && y < band.maxYExclusive() + 16)) return -1;
            if (extension.terrain(y)) return 0;
            return sky != null ? -1 : extension.below(y) ? 0 : 15;
        }
        /** Use completed native arrays/uniform projection whenever the entire section has the same source. */
        public byte[] section(LightType type, ChunkSectionPos section) {
            if (type == LightType.BLOCK)
                return dev.kyoki.unbound.worldgen.GenerationLightSerialization.effectiveSection(block.get(type), type, section.toChunkPos(), section.getSectionY());
            int mode = skyMode(section.getMinY());
            boolean uniform = true;
            for (int y = 1; y < 16; y++) if (skyMode(section.getMinY() + y) != mode) { uniform = false; break; }
            if (uniform) {
                if (mode < 0) return dev.kyoki.unbound.worldgen.GenerationLightSerialization.effectiveSection(
                        sky.get(type), type, section.toChunkPos(), section.getSectionY());
                var bytes = new byte[ChunkNibbleArray.BYTES_LENGTH];
                if (mode != 0) java.util.Arrays.fill(bytes, (byte)(mode | mode << 4));
                return bytes;
            }
            var bytes = new byte[ChunkNibbleArray.BYTES_LENGTH]; var at = new BlockPos.Mutable();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int index = y * 256 + z * 16 + x;
                bytes[index / 2] |= (byte)(light(type, at.set(section.getMinX() + x, section.getMinY() + y, section.getMinZ() + z)) << ((index & 1) * 4));
            }
            return bytes;
        }
        /** Only excluded blockers become immutable floors; native in-window edits can remove their own roofs. */
        public boolean layered() { return islands != null; }

        public int[] externalFloors(ChunkPos pos, int nativeTopY) {
            if (islands != null) return SkyIslandLight.excluded(skySources.get(pos.toLong()), islands, nativeTopY);
            int[] floors = new int[256]; java.util.Arrays.fill(floors, Integer.MIN_VALUE);
            var source = skySources.get(pos.toLong());
            if (source == null) return floors;
            for (int cell = 0; cell < 256; cell++) {
                int cutoff = source.getChunkSkyLight().get(cell & 15, cell >> 4);
                if (cutoff > nativeTopY) floors[cell] = Math.min(cutoff, nativeTopY + 33);
            }
            return floors;
        }
        public ChunkNibbleArray upperGuard(ChunkPos pos, int nativeTopY) {
            var result = new ChunkNibbleArray(new byte[ChunkNibbleArray.BYTES_LENGTH]); var at = new BlockPos.Mutable();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                at.set(pos.getStartX() + x, nativeTopY + 16 + y, pos.getStartZ() + z);
                result.set(x, y, z, light(LightType.SKY, at));
            }
            return result;
        }
    }
}
