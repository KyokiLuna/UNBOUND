package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.InitializedDarkSky;
import dev.kyoki.unbound.spatial.Stratum;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;

/** A real vanilla light solve over complete source columns, then bounded projection of its native section data. */
public final class CanonicalLighting {
    private CanonicalLighting() { }

    public static boolean needsProjection(GenerationContext context, HeightLimitView physicalWindow) {
        return context.originYBlocks().signum() != 0
                && context.hasNativeBand(physicalWindow.getBottomY(), physicalWindow.getTopY());
    }

    public static boolean extensionTerrain(GenerationContext context, HeightLimitView window) {
        var profile = context.terrainWindow(window.getBottomY(), window.getTopY());
        return profile.terrain(window.getBottomY()) || profile.terrain(window.getTopY() - 1);
    }

    public static boolean layeredSky(GenerationContext context, HeightLimitView view) {
        var profile = context.generator().verticalProfile();
        if (!profile.hasSkyIslands()) return false;
        var window = context.terrainWindow(view.getBottomY(), view.getTopY());
        return window.skyIslands(view.getTopY() - 1);
    }

    /** A complete known source band can use native LIGHT over its actual physical geometry. */
    public static boolean nativeCompleteBand(GenerationContext context, Chunk chunk) {
        if (context == null || chunk.getClass() != ProtoChunk.class || chunk.isLightOn()
                || !chunk.getStatus().isAtLeast(net.minecraft.world.chunk.ChunkStatus.FEATURES)
                || chunk.getStatus().isAtLeast(net.minecraft.world.chunk.ChunkStatus.FULL)
                || chunk.getBlendingData() != null || chunk.hasBelowZeroRetrogen()) return false;
        var settings = context.generator().settings();
        var shape = settings.value().generationShapeConfig();
        var band = context.generator().generationBand();
        boolean surface = settings.matchesKey(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.OVERWORLD)
                || settings.matchesKey(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.LARGE_BIOMES)
                || settings.matchesKey(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.AMPLIFIED);
        // The Nether has cross-column emitters whose native publication order can leave
        // different BLOCK values at the same logical edge. Keep its canonical source solve.
        boolean end = settings.matchesKey(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.END);
        // Native End density is 128 high. The complete feature source band remains 256.
        if (surface) {
            if (shape.minimumY() != -64 || shape.height() != 384 || shape.horizontalSize() != 1 || shape.verticalSize() != 2
                    || band.getBottomY() != -64 || band.getTopY() != 320) return false;
        } else if (end) {
            if (shape.minimumY() != 0 || shape.height() != 128 || shape.horizontalSize() != 2
                    || shape.verticalSize() != 1 || band.getBottomY() != 0 || band.getTopY() != 256) return false;
        } else return false;
        final int bottom, top;
        try {
            bottom = Math.subtractExact(band.getBottomY(), context.yOffset());
            top = Math.subtractExact(band.getTopY(), context.yOffset());
        } catch (IllegalArgumentException | ArithmeticException outsideSourceChart) { return false; }
        return (long)chunk.getBottomY() <= (long)bottom - 16 && (long)chunk.getTopY() >= (long)top + 16;
    }

    /** Unsupported light engines retain the existing import path, including its native repair. */
    public static boolean nativeCompleteBand(LightingProvider lighting, GenerationContext context, Chunk chunk) {
        if (!nativeCompleteBand(context, chunk)
                || lighting.getClass() != LightingProvider.class && lighting.getClass() != ServerLightingProvider.class
                || lighting.get(LightType.BLOCK).getClass() != net.minecraft.world.chunk.light.ChunkBlockLightProvider.class) return false;
        var sky = lighting.get(LightType.SKY);
        return context.generator().hasSkyLight() ? sky.getClass() == net.minecraft.world.chunk.light.ChunkSkyLightProvider.class
                : sky == net.minecraft.world.chunk.light.ChunkLightingView.Empty.INSTANCE;
    }

    /** Capture range/owner before native enqueue; the existing INITIALIZE POST future is the barrier. */
    public static void initializeCompleteBand(LightingProvider lighting, Chunk chunk) {
        GenerationContext context = GenerationContext.current();
        if (lighting instanceof ServerLightingProvider) {
            var world = lighting instanceof dev.kyoki.unbound.pager.mc.CanonicalSkyLight.GuardTracked owner ? owner.unbound$skyWorld() : null;
            if (world == null || !(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)) return;
            if (context == null || context.generator() != generator) context = generator.context();
        }
        if (context == null) return;
        if (!(lighting.get(LightType.SKY) instanceof net.minecraft.world.chunk.light.ChunkLightProvider<?, ?> sky)) return;
        var domain = dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.of(sky);
        if (domain != null && domain.layered()) {
            int first = Math.max(chunk.getBottomSectionCoord(), domain.islandStart() / 16);
            int end = chunk.getTopSectionCoord();
            GenerationLightRestore.enqueuePreUpdate(lighting, chunk.getPos(), first * 16, () -> {
                for (int section = first; section < end; section++)
                    sky.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), section), false);
            });
            return;
        }
        if (!nativeCompleteBand(lighting, context, chunk)) return;
        if (domain == null || domain.geometryTop() == Integer.MAX_VALUE) return;
        var terrain = context.terrainWindow(chunk.getBottomY(), chunk.getTopY());
        if (!terrain.terrain(domain.geometryTop()) || terrain.below(domain.geometryTop())) return;
        var band = context.generator().generationBand();
        final int bottom = Math.subtractExact(band.getBottomY(), context.yOffset()) / 16;
        final int top = Math.subtractExact(band.getTopY(), context.yOffset()) / 16;
        final ChunkPos position = chunk.getPos();
        // Mark source AIR as native data before initialize's update. Otherwise Amplified's
        // higher dark exterior arrays can supply0 through native sparse upper-row fallback.
        GenerationLightRestore.enqueuePreUpdate(lighting, position, bottom * 16, () -> {
            // BLOCK retains vanilla's nonempty sections and one-section propagation halo.
            // An adjacent upper BODY can raise this column's metadata too, so keep every source AIR row.
            for (int section = bottom; section < top; section++)
                sky.setSectionStatus(ChunkSectionPos.from(position, section), false);
        });
    }

    public static boolean needsSourceLight(GenerationContext context, Chunk chunk) {
        return !nativeCompleteBand(context, chunk) && (needsProjection(context, chunk) || extensionTerrain(context, chunk));
    }

    public static boolean needsSourceLight(LightingProvider lighting, GenerationContext context, Chunk chunk) {
        return !nativeCompleteBand(lighting, context, chunk) && (needsProjection(context, chunk) || extensionTerrain(context, chunk));
    }

    public static boolean extensionOnly(GenerationContext context, HeightLimitView window) {
        return !context.hasNativeBand(window.getBottomY(), window.getTopY())
                && context.generator().stratum().physicalBand(context.frame().verticalOrigin(), window.getBottomY(), window.getTopY()).isPresent();
    }

    public static void projectExtensions(LightingProvider lighting, GenerationContext context, Chunk target) {
        GenerationLightRestore.enqueuePreUpdate(lighting, target.getPos(), target.getBottomY(),
                extensionTask(lighting, context, target));
    }

    static Runnable extensionTask(LightingProvider lighting, GenerationContext context, Chunk target) {
        var writes = extensionWrites(new ImportWriter(lighting), context, target);
        return GenerationLightRestore.projectedTask(lighting, target, writes, context);
    }

    /** Standalone solvers can prepare their own batch. Live imports must include the repair. */
    public static void prepareExtensions(LightingProvider lighting, GenerationContext context, Chunk target) {
        if (lighting instanceof ServerLightingProvider) projectExtensions(lighting, context, target);
        else extensionWrites(new ImportWriter(lighting), context, target).run();
    }

    // Only touch the engines in the existing PRE callback. Invoking the server facade
    // here would enqueue a second, independently scheduled set of priority-zero writes.
    private record ImportWriter(LightingProvider lighting) {
        void ready(ChunkSectionPos pos) {
            if (lighting instanceof ServerLightingProvider) {
                lighting.get(LightType.BLOCK).setSectionStatus(pos, false);
                lighting.get(LightType.SKY).setSectionStatus(pos, false);
            } else lighting.setSectionStatus(pos, false);
        }

        void enable(ChunkPos pos) {
            if (lighting instanceof ServerLightingProvider) {
                lighting.get(LightType.BLOCK).setColumnEnabled(pos, true);
                lighting.get(LightType.SKY).setColumnEnabled(pos, true);
            } else lighting.setColumnEnabled(pos, true);
        }

        void put(LightType type, ChunkSectionPos pos, ChunkNibbleArray data) {
            if (lighting instanceof ServerLightingProvider) {
                var view = lighting.get(type);
                if (view == ChunkLightingView.Empty.INSTANCE) return;
                if (!(view instanceof ChunkLightProvider<?, ?> engine))
                    throw new IllegalStateException("Cannot install projected " + type + " into " + view.getClass());
                engine.enqueueSectionData(pos.asLong(), data);
            } else lighting.enqueueSectionData(type, pos, data);
        }
    }

    private static Runnable extensionWrites(ImportWriter writer, GenerationContext context, Chunk target) {
        // Resolve the exact frame on the submitting worker. Only the bounded physical
        // interval, policy and column identity travel to the light thread.
        var window = context.terrainWindow(target.getBottomY(), target.getTopY());
        var band = context.generator().nativeStratum().physicalBand(context.frame().verticalOrigin(),
                target.getBottomY(), target.getTopY()).orElse(null);
        boolean sky = context.generator().hasSkyLight();
        int bottom = target.getBottomSectionCoord(), top = target.getTopSectionCoord();
        int first = writer.lighting().getBottomY(), end = writer.lighting().getTopY();
        ChunkPos column = target.getPos();
        return () -> {
            for (int section = first; section < end; section++) {
                int y = section * 16;
                if (band != null && (band.minY() <= y && y < band.maxYExclusive() || !window.terrain(y))) continue;
                var pos = ChunkSectionPos.from(column, section);
                if (section >= bottom && section < top) writer.ready(pos);
                // Native enabling treats uniform uninitialized SKY as missing.
                if (sky) writer.put(LightType.SKY, pos, new InitializedDarkSky());
                writer.put(LightType.BLOCK, pos, new ChunkNibbleArray());
            }
            writer.enable(column);
        };
    }

    public static LightingProvider solveProvider(ChunkPos center, Map<Long, ProtoChunk> neighbors) {
        return solveProvider(center, neighbors, true);
    }

    public static LightingProvider solveProvider(ChunkPos center, Map<Long, ProtoChunk> neighbors, boolean hasSkyLight) {
        ProtoChunk middle = neighbors.get(center.toLong());
        if (middle == null || neighbors.size() != 9) throw new IllegalArgumentException("Canonical lighting requires a full three-by-three source neighborhood");
        int bottom = middle.getBottomY(), height = middle.getHeight();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            ProtoChunk chunk = neighbors.get(ChunkPos.toLong(center.x + x, center.z + z));
            if (chunk == null || chunk.getBottomY() != bottom || chunk.getHeight() != height)
                throw new IllegalArgumentException("Canonical lighting source columns have inconsistent bounds");
            chunk.refreshSurfaceY();
        }
        LightingProvider lighting = new LightingProvider(new Source(neighbors, bottom, height), true, hasSkyLight);
        GenerationLightColumns.configureWriters(lighting, false);
        for (ProtoChunk chunk : neighbors.values()) for (int section = 0; section < chunk.getSectionArray().length; section++)
            if (!chunk.getSectionArray()[section].isEmpty())
                lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(section)), false);
        drain(lighting);
        for (ProtoChunk chunk : neighbors.values()) lighting.propagateLight(chunk.getPos());
        drain(lighting);
        return lighting;
    }

    public static Snapshot solve(ChunkPos center, Map<Long, ProtoChunk> neighbors) {
        return solve(center, neighbors, true);
    }

    public static Snapshot solve(ChunkPos center, Map<Long, ProtoChunk> neighbors, boolean hasSkyLight) {
        LightingProvider lighting = solveProvider(center, neighbors, hasSkyLight);
        ProtoChunk middle = neighbors.get(center.toLong());
        return snapshot(center, middle, lighting, hasSkyLight, cutoffs(middle), true);
    }

    /** One completed private solve supplies both LIGHT projection and later creature population. */
    static Completed complete(ChunkPos center, Map<Long, GenerationChunkSnapshot> terrain, boolean hasSkyLight) {
        Map<Long, ProtoChunk> geometry = instantiate(center, terrain, false);
        LightingProvider solved = solveProvider(center, geometry, hasSkyLight);
        ProtoChunk middle = geometry.get(center.toLong());
        // Do not retain the working engine's possibly large propagation queues or its
        // mutable source chunks. Native storage rebuilt from the same ready sections
        // and actual arrays preserves its sparse SKY metadata and fallback rules.
        LightingProvider retained = new LightingProvider(new Source(Map.of(), middle.getBottomY(), middle.getHeight()), true, hasSkyLight);
        for (ProtoChunk chunk : geometry.values()) for (int section = 0; section < chunk.getSectionArray().length; section++)
            if (!chunk.getSectionArray()[section].isEmpty())
                retained.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(section)), false);
        for (ProtoChunk chunk : geometry.values()) retained.setColumnEnabled(chunk.getPos(), true);
        for (int z = center.z - 2; z <= center.z + 2; z++) for (int x = center.x - 2; x <= center.x + 2; x++)
            for (int section = solved.getBottomY(); section < solved.getTopY(); section++) {
                var position = ChunkSectionPos.from(x, section, z);
                for (LightType type : LightType.values()) {
                    if (type == LightType.SKY && !hasSkyLight) continue;
                    var data = solved.get(type).getLightSection(position);
                    if (data != null) retained.enqueueSectionData(type, position, data.copy());
                }
            }
        drain(retained);
        Snapshot projection = snapshot(center, middle, retained, hasSkyLight, cutoffs(middle), false);
        return new Completed(center, Map.copyOf(terrain), retained, projection, hasSkyLight);
    }

    private static Map<Long, ProtoChunk> instantiate(ChunkPos center, Map<Long, GenerationChunkSnapshot> terrain, boolean privateMutable) {
        if (terrain.size() != 9) throw new IllegalArgumentException("Completed source lighting requires nine immutable columns");
        Map<Long, ProtoChunk> result = new LinkedHashMap<>();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            long key = ChunkPos.toLong(x, z);
            var snapshot = terrain.get(key);
            if (snapshot == null || !snapshot.pos().equals(new ChunkPos(x, z)))
                throw new IllegalArgumentException("Completed source lighting has another neighborhood");
            result.put(key, privateMutable ? snapshot.featureView() : snapshot.lightingView());
        }
        return result;
    }

    private static int[] cutoffs(Chunk chunk) {
        int[] cutoffs = new int[256];
        for (int cell = 0; cell < 256; cell++) cutoffs[cell] = chunk.getChunkSkyLight().get(cell & 15, cell >> 4);
        return cutoffs;
    }

    private static Snapshot snapshot(ChunkPos center, Chunk middle, LightingProvider lighting, boolean hasSkyLight, int[] cutoffs, boolean copyGeometry) {
        Map<Integer, ChunkNibbleArray> sky = new HashMap<>(), block = new HashMap<>();
        for (int section = lighting.getBottomY(); section < lighting.getTopY(); section++) {
            sky.put(section, hasSkyLight ? section(lighting, LightType.SKY, center, section) : new ChunkNibbleArray());
            block.put(section, section(lighting, LightType.BLOCK, center, section));
        }
        var geometry = new ArrayList<PalettedContainer<BlockState>>();
        if (hasSkyLight) for (var section : middle.getSectionArray()) {
            var states = section.getBlockStateContainer();
            geometry.add(copyGeometry ? ((GenerationPaletteAccess<BlockState>)states).unbound$independentCopy() : states);
        }
        return new Snapshot(center, middle.getBottomY(), middle.getHeight(), Map.copyOf(sky), Map.copyOf(block), cutoffs, List.copyOf(geometry), copyGeometry);
    }

    private static void drain(LightingProvider provider) { while (provider.hasUpdates()) provider.doLightUpdates(); }

    private static ChunkNibbleArray section(LightingProvider provider, LightType type, ChunkPos chunk, int section) {
        return GenerationLightSerialization.snapshotSection(provider.get(type), type, chunk, section);
    }

    static final class Completed {
        private final ChunkPos center;
        private final Map<Long, GenerationChunkSnapshot> terrain;
        private final LightingProvider lighting;
        private final Snapshot projection;
        private final long retainedBytes;

        private Completed(ChunkPos center, Map<Long, GenerationChunkSnapshot> terrain, LightingProvider lighting,
                          Snapshot projection, boolean hasSkyLight) {
            this.center = center; this.terrain = terrain; this.lighting = lighting; this.projection = projection;
            // Terrain snapshots may also be present in the shared stage cache. Counting
            // their full payload here safely accounts for eviction of those entries.
            long bytes = 32L << 10;
            for (var snapshot : terrain.values()) bytes = StructureMetadata.retainedSum(bytes, snapshot.retainedBytes());
            for (int z = center.z - 2; z <= center.z + 2; z++) for (int x = center.x - 2; x <= center.x + 2; x++)
                for (int section = lighting.getBottomY(); section < lighting.getTopY(); section++)
                    for (LightType type : LightType.values()) {
                        if (type == LightType.SKY && !hasSkyLight) continue;
                        var data = lighting.get(type).getLightSection(ChunkSectionPos.from(x, section, z));
                        if (data != null) bytes = StructureMetadata.retainedSum(bytes, 256L + nibbleBytes(data));
                    }
            this.retainedBytes = StructureMetadata.retainedSum(bytes, projection.retainedBytes());
        }

        ChunkPos center() { return center; }
        Snapshot projection() { return projection; }
        Map<Long, ProtoChunk> populationTerrain() { return instantiate(center, terrain, true); }
        /** Kept private to the completed stage and the read-only native population region. */
        LightingProvider populationLighting() { return lighting; }
        long retainedBytes() { return retainedBytes; }
    }

    private static long nibbleBytes(ChunkNibbleArray data) { return data.isArrayUninitialized() ? 32L : 32L + ChunkNibbleArray.BYTES_LENGTH; }

    public static final class Snapshot {
        private final ChunkPos center;
        private final int bottom, height;
        private final Map<Integer, ChunkNibbleArray> sky, block;
        private final int[] cutoffs;
        private final List<PalettedContainer<BlockState>> geometry;
        private final boolean ownsGeometry;
        private Snapshot(ChunkPos center, int bottom, int height, Map<Integer, ChunkNibbleArray> sky, Map<Integer, ChunkNibbleArray> block, int[] cutoffs,
                List<PalettedContainer<BlockState>> geometry, boolean ownsGeometry) {
            this.center = center; this.bottom = bottom; this.height = height; this.sky = sky; this.block = block; this.cutoffs = cutoffs.clone();
            this.geometry = geometry; this.ownsGeometry = ownsGeometry;
        }

        public int light(LightType type, int x, int sourceY, int z) {
            var data = (type == LightType.SKY ? sky : block).get(Math.floorDiv(sourceY, 16));
            if (data == null) throw new IllegalArgumentException("Outside captured source light sections");
            return data.get(Math.floorMod(x, 16), Math.floorMod(sourceY, 16), Math.floorMod(z, 16));
        }

        /** Reuses the source solve's actual cached cutoff; no native height scan or second solve. */
        public int[] externalFloors(GenerationContext context, Chunk target) {
            int[] result = new int[256]; java.util.Arrays.fill(result, Integer.MIN_VALUE);
            if (!context.generator().hasSkyLight()) return result;
            int offset = context.yOffset();
            for (int cell = 0; cell < 256; cell++) if (cutoffs[cell] != Integer.MIN_VALUE) {
                int physical = Math.subtractExact(cutoffs[cell], offset);
                if (physical > target.getTopY()) result[cell] = Math.min(physical, target.getTopY() + 33);
            }
            return result;
        }

        /** Projects only cached source SKY; D26 extension/void policy supplies the excluded remainder. */
        public ChunkNibbleArray upperGuard(GenerationContext context, Chunk target) {
            var guard = new ChunkNibbleArray(new byte[ChunkNibbleArray.BYTES_LENGTH]);
            if (!context.generator().hasSkyLight()) return guard;
            var window = context.terrainWindow(target.getTopY() + 16, target.getTopY() + 32);
            int offset = context.yOffset();
            for (int y = 0; y < 16; y++) {
                int physical = target.getTopY() + 16 + y, sourceY = Math.addExact(physical, offset);
                var data = sky.get(Math.floorDiv(sourceY, 16));
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                    guard.set(x, y, z, data != null ? data.get(x, Math.floorMod(sourceY, 16), z) : window.terrain(physical) || window.below(physical) ? 0 : 15);
            }
            return guard;
        }

        long retainedBytes() {
            long bytes = 160L + 4L * cutoffs.length + 64L * (sky.size() + block.size()) + 8L * geometry.size();
            for (var data : sky.values()) bytes = StructureMetadata.retainedSum(bytes, nibbleBytes(data));
            for (var data : block.values()) bytes = StructureMetadata.retainedSum(bytes, nibbleBytes(data));
            // Production borrows its immutable completed center, already counted among the nine terrain inputs.
            if (ownsGeometry) for (var states : geometry) bytes = StructureMetadata.retainedSum(bytes, 256L + 4L * states.getPacketSize());
            return bytes;
        }

        private PalettedContainer<BlockState> geometry(int sourceSection) {
            int index = sourceSection - Math.floorDiv(bottom, 16);
            return index >= 0 && index < geometry.size() ? geometry.get(index)
                    : new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        }

        private void bindBoundaryGeometry(GenerationContext context, Chunk target) {
            var existing = dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.attached(target);
            if (existing != null && existing.matchesWindow(context.frame(), target.getPos(), target.getBottomSectionCoord(), target.getTopSectionCoord())) return;
            int shift = context.yOffset() / 16;
            dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.attach(target, dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.fromPalettes(
                    context.frame(), target.getPos(), target.getBottomSectionCoord() - 1, geometry(target.getBottomSectionCoord() - 1 + shift),
                    target.getTopSectionCoord(), geometry(target.getTopSectionCoord() + shift)));
        }

        private static ChunkNibbleArray projectedLayer(ChunkNibbleArray source) {
            // Native initialization and packet masks distinguish an explicit zero from missing light.
            var owned = source.copy();
            owned.asByteArray();
            return owned;
        }

        private record Layer(ChunkSectionPos pos, ChunkNibbleArray sky, ChunkNibbleArray block) { }

        /** Called after native INITIALIZE_LIGHT. Native LIGHT excludes its redundant propagation. */
        public void projectTo(LightingProvider lighting, GenerationContext context, Chunk target) {
            GenerationLightRestore.enqueuePreUpdate(lighting, target.getPos(), target.getBottomY(),
                    projectionTask(lighting, context, target));
        }

        Runnable projectionTask(LightingProvider lighting, GenerationContext context, Chunk target) {
            if (!center.equals(target.getPos())) throw new IllegalArgumentException("Canonical light belongs to another chunk");
            int offset = context.yOffset();
            if (Math.floorMod(offset, 16) != 0) throw new IllegalArgumentException("Vertical frame is not section aligned");
            int sections = offset / 16;
            var writer = new ImportWriter(lighting);
            var extensions = extensionWrites(writer, context, target);
            int first = Math.max(target.getBottomSectionCoord(), Math.floorDiv(bottom, 16) - sections);
            int end = Math.min(target.getTopSectionCoord(), Math.floorDiv(bottom + height, 16) - sections);
            boolean hasSkyLight = context.generator().hasSkyLight();
            // Stage owned copies here. Do not pin the source snapshot or its geometry in the queue.
            var layers = new ArrayList<Layer>(sky.size());
            for (int source : sky.keySet()) {
                int physical = source - sections;
                if (physical < lighting.getBottomY() || physical >= lighting.getTopY()) continue;
                layers.add(new Layer(ChunkSectionPos.from(center, physical),
                        hasSkyLight ? projectedLayer(sky.get(source)) : null, projectedLayer(block.get(source))));
            }
            int[] floors = externalFloors(context, target);
            if (hasSkyLight) bindBoundaryGeometry(context, target);
            var column = target.getPos();
            return GenerationLightRestore.projectedTask(lighting, target, () -> {
                extensions.run();
                // Include real source AIR rows. The native engine manages its own one-section halo.
                for (int section = first; section < end; section++)
                    writer.ready(ChunkSectionPos.from(column, section));
                writer.enable(column);
                for (var layer : layers) {
                    if (layer.sky() != null) writer.put(LightType.SKY, layer.pos(), layer.sky());
                    writer.put(LightType.BLOCK, layer.pos(), layer.block());
                }
                if (hasSkyLight) dev.kyoki.unbound.pager.mc.NativeSkyCutoff.replace(target, floors);
            }, context);
        }
    }

    private static final class Source implements ChunkProvider {
        private final Map<Long, ProtoChunk> chunks;
        private final BlockView view;
        Source(Map<Long, ProtoChunk> chunks, int bottom, int height) {
            this.chunks = Map.copyOf(chunks);
            this.view = new BlockView() {
                @Override public int getBottomY() { return bottom; }
                @Override public int getHeight() { return height; }
                @Override public BlockEntity getBlockEntity(BlockPos pos) {
                    var chunk = getChunkAt(pos); return chunk == null ? null : chunk.getBlockEntity(pos);
                }
                @Override public BlockState getBlockState(BlockPos pos) {
                    var chunk = getChunkAt(pos);
                    return chunk == null ? Blocks.BEDROCK.getDefaultState() : chunk.getBlockState(pos);
                }
                @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            };
        }
        private ProtoChunk getChunkAt(BlockPos pos) { return chunks.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4)); }
        @Override public LightSourceView getChunk(int x, int z) { return chunks.get(ChunkPos.toLong(x, z)); }
        @Override public BlockView getWorld() { return view; }
    }
}
