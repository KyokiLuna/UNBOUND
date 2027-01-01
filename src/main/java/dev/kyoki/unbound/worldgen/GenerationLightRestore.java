package dev.kyoki.unbound.worldgen;

import java.util.function.Supplier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.light.BlockLightStorage;
import net.minecraft.world.chunk.light.ChunkBlockLightProvider;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.LightStorage;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import net.minecraft.world.chunk.light.SkyLightStorage;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;

/** Revalidate imported light through the native solver and the currently installed geometry. */
public final class GenerationLightRestore {
    private static final ThreadLocal<Boolean> LOADING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Runnable> EDGE_TASK = new ThreadLocal<>();
    private static final Direction[] FACES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final long SOURCE_FLAG = ChunkLightProvider.class_8531.method_51573(0, false)
            ^ ChunkLightProvider.class_8531.packWithAllDirectionsSet(0);
    private GenerationLightRestore() { }

    public static boolean loading() { return LOADING.get(); }

    /** Captured before the native load task schedules work; loading must retain saved edited/slab light. */
    public static <T> T load(GenerationContext context, Supplier<T> nativeTask) {
        boolean previous = LOADING.get();
        LOADING.set(true);
        try { return context.call(nativeTask); }
        finally { LOADING.set(previous); }
    }

    /** The existing ServerLightingProvider PRE_UPDATE task retains native thread and per-chunk queue ordering. */
    public static Runnable edgeTask(Runnable nativeTask) {
        Runnable task = EDGE_TASK.get();
        return task == null ? nativeTask : task;
    }

    public static void reconcileEdges(LightingProvider lighting, Chunk target) {
        enqueuePreUpdate(lighting, target.getPos(), target.getBottomY(), restoreTask(lighting, target));
    }

    /** Capture the frame's boundary policy now, before the native executor loses the generation context. */
    public static Runnable restoreTask(LightingProvider lighting, Chunk target) {
        var bounds = Bounds.capture(target, GenerationContext.current());
        return () -> reconcileEdgesOnLightThread(lighting, bounds);
    }

    /** Fresh imports also revalidate adjoining light against real initialized geometry. */
    public static void reconcileProjectedBlockLight(LightingProvider lighting, Chunk target) {
        reconcileProjectedBlockLight(lighting, target, () -> { });
    }

    public static void reconcileProjectedBlockLight(LightingProvider lighting, Chunk target, Runnable sourceSetup) {
        enqueuePreUpdate(lighting, target.getPos(), target.getBottomY(), projectedTask(lighting, target, sourceSetup));
    }

    /** Captures the original bounds before the existing native PRE_UPDATE admission. */
    public static Runnable projectedTask(LightingProvider lighting, Chunk target, Runnable sourceSetup) {
        return projectedTask(lighting, target, sourceSetup, GenerationContext.current());
    }

    static Runnable projectedTask(LightingProvider lighting, Chunk target, Runnable sourceSetup, GenerationContext context) {
        var bounds = Bounds.capture(target, context);
        return () -> GenerationLightBatch.projected(lighting, target, bounds, sourceSetup,
                () -> reconcileEdgesOnLightThread(lighting, bounds, true));
    }

    public static void enqueuePreUpdate(LightingProvider lighting, net.minecraft.util.math.ChunkPos chunk, int y, Runnable work) {
        if (!(lighting instanceof ServerLightingProvider)) { work.run(); return; }
        Runnable previous = EDGE_TASK.get();
        EDGE_TASK.set(work);
        try { lighting.checkBlock(new BlockPos(chunk.getStartX(), y, chunk.getStartZ())); }
        finally { EDGE_TASK.set(previous); }
    }

    /** A standalone native provider has no executor; callers must otherwise use reconcileEdges. Returns queued SKY edges. */
    public static int reconcileEdgesOnLightThread(LightingProvider lighting, Chunk target) {
        return reconcileEdgesOnLightThread(lighting, Bounds.capture(target, GenerationContext.current()));
    }

    private static int reconcileEdgesOnLightThread(LightingProvider lighting, Bounds bounds) {
        return reconcileEdgesOnLightThread(lighting, bounds, true);
    }

    private static int reconcileEdgesOnLightThread(LightingProvider lighting, Bounds bounds, boolean restoreSky) {
        GenerationLightBatch.flush(lighting);
        return reconcileEdgesOnLightThread(lighting, bounds, restoreSky, null);
    }

    /** The native PRE batch has already installed every incoming geometry/array command. */
    static void reconcileProjectedBatch(LightingProvider lighting, List<Bounds> pending) {
        var scan = new BatchScan();
        for (Bounds bounds : pending) reconcileEdgesOnLightThread(lighting, bounds, true, scan);
    }

    private static final class BatchScan {
        boolean blockInstalled, skyInstalled;
        final Set<Bounds> columns = new HashSet<>();
        final Set<Face> faces = new HashSet<>();
    }
    private record Face(int x, int section, int z, Direction.Axis axis) { }

    private static int reconcileEdgesOnLightThread(LightingProvider lighting, Bounds bounds, boolean restoreSky, BatchScan scan) {
        var block = lighting.get(LightType.BLOCK);
        var blockEngine = block instanceof ChunkLightProvider<?, ?> provider ? provider : null;
        // Native checks/increases precede queued-array installation. Finish that BLOCK
        // batch first, so checks read the installed imports and no later target import
        // overwrites their repair. This PRE callback is outside the engine update loop.
        // One update leaves queued, unallocated sections parked for their native owner.
        if (blockEngine != null && (scan == null || !scan.blockInstalled)) blockEngine.doLightUpdates();
        if (scan != null) scan.blockInstalled = true;
        var sky = restoreSky && lighting.get(LightType.SKY) instanceof ChunkLightProvider<?, ?> provider ? provider : null;
        var chunk = bounds.chunk();
        if (blockEngine != null) {
            // Checking only an imported boundary can reseed obsolete neighboring
            // gradients. Validate all positive real data before native decreases and
            // increases run together. A 16-block halo covers BLOCK's 14-block reach.
            // Only extension padding belongs to this solve. Projected or saved outside
            // geometry can contain hidden emitters and must never be checked as AIR.
            var at = new BlockPos.Mutable();
            long[] emitterRows = new long[256];
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                var column = new net.minecraft.util.math.ChunkPos(chunk.x + dx, chunk.z + dz);
                var geometry = blockEngine.getChunk(column.x, column.z);
                if (geometry == null) continue;
                // Read-only wrappers expose wrapped blocks but enumerate empty
                // wrapper sections. Enumerate the real FULL chunk instead.
                if (geometry instanceof WrapperProtoChunk wrapper) geometry = wrapper.getWrappedChunk();
                boolean ready = geometry instanceof Chunk owner && owner.getStatus().isAtLeast(ChunkStatus.INITIALIZE_LIGHT);
                // Standalone providers may initialize data directly. Halo-only
                // FEATURES views still lack an initialized owner and stay inactive.
                for (int section = bounds.bottom(); !ready && section < bounds.top(); section++)
                    ready = blockEngine.getStatus(ChunkSectionPos.asLong(column.x, section, column.z)) == LightStorage.Status.LIGHT_AND_DATA;
                if (!ready) continue;
                if (scan != null && !scan.columns.add(bounds.at(column))) continue;
                blockEngine.setColumnEnabled(column, true);
                Chunk owner = geometry instanceof Chunk c ? c : null;
                boolean nativeBlock = owner != null && blockEngine.getClass() == ChunkBlockLightProvider.class
                        && blockEngine.lightStorage.getClass() == BlockLightStorage.class;
                // Only vanilla's own chunks enumerate exactly the section palettes. Custom views
                // and chunk subclasses can override forEachBlockMatchingPredicate.
                boolean scanSources = nativeBlock && (owner.getClass() == ProtoChunk.class || owner.getClass() == WorldChunk.class);
                // A dark import can overwrite an earlier increase from a neighbor's
                // LIGHT_ONLY layer. Recheck positives there with vanilla's decrease
                // and increase queues, just as for an empty in-window section.
                int first = scanSources && bounds.lowerPadding() ? bounds.bottom() - 1 : bounds.bottom();
                int limit = scanSources && bounds.upperPadding() ? bounds.top() + 1 : bounds.top();
                for (int section = first; section < limit; section++) {
                    var sectionPos = ChunkSectionPos.from(column, section);
                    var status = blockEngine.getStatus(sectionPos.asLong());
                    if (status == LightStorage.Status.EMPTY) continue;
                    var data = block.getLightSection(sectionPos);
                    ChunkSection states = nativeBlock && section >= owner.getBottomSectionCoord() && section < owner.getTopSectionCoord()
                            ? owner.getSection(owner.sectionCoordToIndex(section)) : null;
                    boolean sources = scanSources && states != null && status == LightStorage.Status.LIGHT_AND_DATA
                            && states.hasAny(state -> state.getLuminance() != 0);
                    if (!sources && (data == null || data.isUninitialized())) continue;
                    // A queued section can differ from getLightLevel's published array. In that
                    // case retain native checks for positives and use published light for sources.
                    var published = states == null ? null : blockEngine.lightStorage.uncachedStorage.get(sectionPos.asLong());
                    scanBlockSection(blockEngine, owner, sectionPos, states, data, published, sources, at, emitterRows);
                }
                if (scanSources) continue;
                geometry.forEachLightSource((position, state) -> {
                    int section = ChunkSectionPos.getSectionCoord(position.getY());
                    // Positive installed values were handled above. Missing/dark emission
                    // still needs native activation even when the entire array was absent.
                    if (section < bounds.bottom() || section >= bounds.top()
                            || nativeBlock && block.getLightLevel(position) > 0
                            || blockEngine.getStatus(ChunkSectionPos.fromBlockPos(position.asLong())) != LightStorage.Status.LIGHT_AND_DATA)
                        return;
                    if (nativeBlock && section >= owner.getBottomSectionCoord() && section < owner.getTopSectionCoord()) {
                        activateSource(blockEngine, owner, owner.getSection(owner.sectionCoordToIndex(section)), position, state);
                    } else {
                        block.checkBlock(position);
                    }
                });
            }
        }
        if (sky == null) return 0;
        // Checks must see the completed imports, not queued arrays that could overwrite repair.
        if (scan == null || !scan.skyInstalled) sky.doLightUpdates();
        if (scan != null) scan.skyInstalled = true;
        var ownGeometry = initializedGeometry(sky, chunk, bounds);
        if (ownGeometry == null) return 0;
        ChunkSkyLightProvider nativeSky = sky instanceof ChunkSkyLightProvider provider
                && provider.getClass() == ChunkSkyLightProvider.class && provider.lightStorage.getClass() == SkyLightStorage.class
                ? provider : null;
        var position = new BlockPos.Mutable();
        var source = new BlockPos.Mutable();
        var domain = CanonicalSkyDomain.of(nativeSky);
        var ownSky = ownGeometry.getChunkSkyLight();
        int skyEdges = 0;
        for (int section = bounds.bottom(); section < bounds.top(); section++) {
            if (!CanonicalSkyDomain.allowsSection(sky, ChunkSectionPos.from(chunk, section).asLong())) continue;
            boolean skyReady = sky.getStatus(ChunkSectionPos.from(chunk, section).asLong()) != LightStorage.Status.EMPTY;
            boolean island = domain != null && domain.island(section * 16);
            boolean ownIsland = island && domain.equals(CanonicalSkyDomain.of(ownSky));
            boolean checkedOwn = false;
            GenerationLightSerialization.PublishedSky ownField = null;
            for (Direction face : FACES) {
                var neighbor = new net.minecraft.util.math.ChunkPos(chunk.x + face.getOffsetX(), chunk.z + face.getOffsetZ());
                boolean skyNeighbor = skyReady && sky.getStatus(ChunkSectionPos.from(neighbor, section).asLong()) != LightStorage.Status.EMPTY;
                if (!skyNeighbor) continue;
                var neighborGeometry = initializedGeometry(sky, neighbor, bounds);
                if (neighborGeometry == null) continue;
                if (scan != null && !scan.faces.add(new Face(Math.min(chunk.x, neighbor.x), section,
                        Math.min(chunk.z, neighbor.z), face.getAxis()))) continue;
                // The loop queues checks/increases. The published arrays stay fixed until
                // the native update after this PRE task, so section resolution can be shared.
                if (nativeSky != null && ownField == null)
                    ownField = GenerationLightSerialization.publishedSky(nativeSky, chunk, section);
                var neighborField = nativeSky == null ? null : GenerationLightSerialization.publishedSky(nativeSky, neighbor, section);
                var neighborSky = neighborGeometry.getChunkSkyLight();
                boolean neighborIsland = island && domain.equals(CanonicalSkyDomain.of(neighborSky));
                if (ownField != null && (!island || ownIsland && neighborIsland)
                        && stableUniformFace(ownField, neighborField, ownSky, neighborSky, section * 16, face)) continue;
                boolean checkedNeighbor = false;
                for (int y = 0; y < 16; y++) for (int along = 0; along < 16; along++) {
                    int x = face == Direction.WEST ? 0 : face == Direction.EAST ? 15 : along;
                    int z = face == Direction.NORTH ? 0 : face == Direction.SOUTH ? 15 : along;
                    position.set(chunk.getStartX() + x, section * 16 + y, chunk.getStartZ() + z);
                    source.set(position.getX() + face.getOffsetX(), position.getY(), position.getZ() + face.getOffsetZ());
                    int outgoing = ownField == null ? sky.getLightLevel(position) : ownField.get(x, y, z);
                    int incoming = neighborField == null ? sky.getLightLevel(source)
                            : neighborField.get(source.getX() & 15, y, source.getZ() & 15);
                    boolean directOwn = (island ? ownIsland : outgoing == 15) && directSky(ownSky, position);
                    boolean directNeighbor = (island ? neighborIsland : incoming == 15) && directSky(neighborSky, source);
                    // One stale direct cell invalidates the source classification of
                    // the import. Propagation from a corrected face cannot supply 15
                    // to other direct cells inside the same section.
                    if (ownIsland && !checkedOwn && directOwn != (outgoing == 15)) {
                        skyEdges += repairIslandSources(nativeSky, chunk, section, ownSky, ownField);
                        checkedOwn = true;
                    }
                    if (neighborIsland && !checkedNeighbor && directNeighbor != (incoming == 15)) {
                        skyEdges += repairIslandSources(nativeSky, neighbor, section, neighborSky, neighborField);
                        checkedNeighbor = true;
                    }
                    // Imported indirect light is not a source. Native decreases must run before
                    // surviving direct columns refill it through the actual neighboring geometry.
                    if (outgoing > 0 && !directOwn) { sky.checkBlock(position); skyEdges++; }
                    if (incoming > 0 && !directNeighbor) { sky.checkBlock(source); skyEdges++; }
                    if (incoming == 15 && incoming > outgoing + 1 && directNeighbor) {
                        // A real direct source may have effective15 above a raw stale array. The
                        // native source flag publishes that valid source before its directional increase.
                        long flags = ChunkLightProvider.class_8531.method_51579(incoming, false, face.getOpposite()) | SOURCE_FLAG;
                        sky.method_51566(source.asLong(), flags); skyEdges++;
                    }
                    if (outgoing == 15 && outgoing > incoming + 1 && directOwn) {
                        long flags = ChunkLightProvider.class_8531.method_51579(outgoing, false, face) | SOURCE_FLAG;
                        sky.method_51566(position.asLong(), flags); skyEdges++;
                    }
                }
            }
        }
        return skyEdges;
    }

    private static void scanBlockSection(ChunkLightProvider<?, ?> engine, Chunk owner, ChunkSectionPos section,
            ChunkSection states, ChunkNibbleArray data, ChunkNibbleArray published, boolean sources, BlockPos.Mutable at,
            long[] emitterRows) {
        int x0 = section.getMinX(), y0 = section.getMinY(), z0 = section.getMinZ();
        boolean installed = data == published;
        boolean packed = sources && states.getClass() == ChunkSection.class
                && BlockLightCandidates.emitters(states.getBlockStateContainer(), emitterRows);
        // Do not allocate a byte array for a uniform section. Unknown implementations
        // must still observe every native read, even if they expose an empty backing array.
        boolean nativeData = data != null && data.getClass() == ChunkNibbleArray.class;
        byte[] bytes = nativeData && !data.isArrayUninitialized() ? data.asByteArray() : null;
        long uniform = data == null || nativeData && data.isUninitialized() ? 0L : BlockLightCandidates.ALL;
        for (int row = 0; row < 256; row++) {
            long candidates = bytes == null ? uniform : BlockLightCandidates.positive(bytes, row);
            if (sources) candidates |= packed ? emitterRows[row] : BlockLightCandidates.ALL;
            int y = row >>> 4, z = row & 15;
            for (; candidates != 0; candidates &= candidates - 1) {
                int x = Long.numberOfTrailingZeros(candidates) >>> 2;
                int level = data == null ? 0 : data.get(x, y, z);
                if (sources && (installed ? level == 0 : published == null || published.get(x, y, z) == 0)) {
                    var state = states.getBlockState(x, y, z);
                    if (state.getLuminance() != 0)
                        activateSource(engine, owner, states, at.set(x0 + x, y0 + y, z0 + z), state);
                }
                if (level == 0) continue;
                if (states == null || !installed || !supported(states, data, x, y, z, level)) {
                    engine.checkBlock(at.set(x0 + x, y0 + y, z0 + z));
                } else if (level > 1 && exposed(states, data, x, y, z, level)) {
                    // Vanilla drops this non-source increase if a decrease removes it.
                    engine.method_51566(BlockPos.asLong(x0 + x, y0 + y, z0 + z),
                            ChunkLightProvider.class_8531.packWithAllDirectionsSet(level));
                }
            }
        }
    }

    private static void activateSource(ChunkLightProvider<?, ?> engine, Chunk owner, ChunkSection states,
            BlockPos position, BlockState state) {
        // Seed fresh geometry like native propagateLight. Mutable FULL chunks
        // retain the deferred state read in checkBlock for intervening edits.
        if (owner instanceof ProtoChunk && !owner.getStatus().isAtLeast(ChunkStatus.FULL)
                && dominatesIncoming(state, state.getLuminance())) {
            engine.method_51566(position.asLong(), emissionFlags(states, position, state));
        } else {
            engine.checkBlock(position);
        }
    }

    private static long emissionFlags(ChunkSection states, BlockPos position, BlockState state) {
        int level = state.getLuminance();
        boolean trivial = !state.isOpaque() || !state.hasSidedTransparency();
        long flags = ChunkLightProvider.class_8531.method_51573(level, trivial);
        // Keep the native source bit even if every neighbor lights itself. The entire
        // section is enabled and enumerated. Always send unknown faces to vanilla.
        for (var direction : DIRECTIONS) {
            int x = (position.getX() & 15) + direction.getOffsetX();
            int y = (position.getY() & 15) + direction.getOffsetY();
            int z = (position.getZ() & 15) + direction.getOffsetZ();
            if (((x | y | z) & ~15) != 0) continue;
            var adjacent = states.getBlockState(x, y, z);
            if (adjacent.getLuminance() + opacityFloor(adjacent) >= level)
                flags &= ~ChunkLightProvider.class_8531.method_51579(0, false, direction);
        }
        return flags;
    }

    // Each witness is strictly brighter and in the same checked section. A chain must
    // terminate at a real emitter or a native check, whose decreases visit dimmer neighbors.
    private static boolean supported(ChunkSection states, ChunkNibbleArray light, int x, int y, int z, int level) {
        var state = states.getBlockState(x, y, z);
        if (state.getLuminance() == level) return dominatesIncoming(state, level);
        if (level == 15) return false;
        if (state != Blocks.AIR.getDefaultState() && state != Blocks.CAVE_AIR.getDefaultState()
                && state != Blocks.VOID_AIR.getDefaultState()) return false;
        int above = level + 1;
        return x > 0 && feedsAir(states, light, x - 1, y, z, above)
                || x < 15 && feedsAir(states, light, x + 1, y, z, above)
                || z > 0 && feedsAir(states, light, x, y, z - 1, above)
                || z < 15 && feedsAir(states, light, x, y, z + 1, above)
                || y > 0 && feedsAir(states, light, x, y - 1, z, above)
                || y < 15 && feedsAir(states, light, x, y + 1, z, above);
    }

    private static boolean feedsAir(ChunkSection states, ChunkNibbleArray light, int x, int y, int z, int above) {
        if (light.get(x, y, z) != above) return false;
        var state = states.getBlockState(x, y, z);
        return !state.isOpaque() || !state.hasSidedTransparency();
    }

    // The brightest possible neighbor is 15. Static shape caches use the same
    // opacity as the native solver, and every propagation loses at least one.
    private static boolean dominatesIncoming(BlockState state, int level) {
        return level >= 14 || level + opacityFloor(state) >= 15;
    }

    private static int opacityFloor(BlockState state) {
        return state.getBlock().hasDynamicBounds() ? 1 : Math.max(1, state.getOpacity(EmptyBlockView.INSTANCE, BlockPos.ORIGIN));
    }

    private static boolean exposed(ChunkSection states, ChunkNibbleArray light, int x, int y, int z, int level) {
        return x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15
                || canIncrease(states, light, x - 1, y, z, level) || canIncrease(states, light, x + 1, y, z, level)
                || canIncrease(states, light, x, y - 1, z, level) || canIncrease(states, light, x, y + 1, z, level)
                || canIncrease(states, light, x, y, z - 1, level) || canIncrease(states, light, x, y, z + 1, level);
    }

    private static boolean canIncrease(ChunkSection states, ChunkNibbleArray light, int x, int y, int z, int level) {
        int difference = level - light.get(x, y, z);
        return difference > 1 && difference > opacityFloor(states.getBlockState(x, y, z));
    }

    static boolean stableUniformFace(GenerationLightSerialization.PublishedSky own, GenerationLightSerialization.PublishedSky neighbor,
            ChunkSkyLight ownSky, ChunkSkyLight neighborSky, int bottomY, Direction face) {
        boolean dark = own.uniform(0) && neighbor.uniform(0);
        if (dark) {
            var domain = CanonicalSkyDomain.of(ownSky);
            if (domain == null || !domain.island(bottomY)) return true;
        } else if (!own.uniform(15) || !neighbor.uniform(15)) return false;
        for (int along = 0; along < 16; along++) {
            int x = face == Direction.WEST ? 0 : face == Direction.EAST ? 15 : along;
            int z = face == Direction.NORTH ? 0 : face == Direction.SOUTH ? 15 : along;
            int here = skyFloor(ownSky, x, bottomY, z);
            int there = skyFloor(neighborSky, (x + face.getOffsetX()) & 15, bottomY, (z + face.getOffsetZ()) & 15);
            if (here == Integer.MAX_VALUE || there == Integer.MAX_VALUE) return false;
            if (dark ? bottomY + 15 >= Math.min(here, there) : bottomY < Math.max(here, there)) return false;
        }
        return true;
    }

    private static boolean directSky(ChunkSkyLight geometry, BlockPos position) {
        return position.getY() >= skyFloor(geometry,
                position.getX() & 15, position.getY(), position.getZ() & 15);
    }

    private static int repairIslandSources(ChunkSkyLightProvider sky, ChunkPos chunk,
            int section, ChunkSkyLight geometry, GenerationLightSerialization.PublishedSky field) {
        var domain = CanonicalSkyDomain.of(geometry);
        int bottom = section * 16;
        if (domain == null || !domain.island(bottom)) return 0;
        var pos = new BlockPos.Mutable();
        int queued = 0;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int floor = SkyIslandLight.floor(geometry, domain, x, bottom, z, Integer.MAX_VALUE);
            if (floor == Integer.MAX_VALUE) continue;
            for (int y = 0; y < 16; y++) {
                boolean direct = bottom + y >= floor;
                if (direct == (field.get(x, y, z) == 15)) continue;
                pos.set(chunk.getStartX() + x, bottom + y, chunk.getStartZ() + z);
                if (direct) sky.method_51566(pos.asLong(), ChunkLightProvider.class_8531.method_51573(15, false));
                else sky.checkBlock(pos);
                queued++;
            }
        }
        return queued;
    }

    private static int skyFloor(ChunkSkyLight sky, int x, int y, int z) {
        // A native cutoff only describes the lower atmosphere. Each island group
        // has its own roof, including the saved guard above a clipped window.
        var domain = CanonicalSkyDomain.of(sky);
        return domain == null ? sky.get(x, z) : SkyIslandLight.floor(sky, domain, x, y, z, Integer.MAX_VALUE);
    }

    private static LightSourceView initializedGeometry(ChunkLightProvider<?, ?> light, net.minecraft.util.math.ChunkPos column, Bounds bounds) {
        var geometry = light.getChunk(column.x, column.z);
        if (geometry instanceof WrapperProtoChunk wrapper) geometry = wrapper.getWrappedChunk();
        if (!(geometry instanceof Chunk owner)) return null;
        if (owner.getStatus().isAtLeast(ChunkStatus.INITIALIZE_LIGHT)) return geometry;
        for (int section = bounds.bottom(); section < bounds.top(); section++)
            if (light.getStatus(ChunkSectionPos.from(column, section).asLong()) == LightStorage.Status.LIGHT_AND_DATA) return geometry;
        return null;
    }

    record Bounds(net.minecraft.util.math.ChunkPos chunk, int bottom, int top,
                  boolean lowerPadding, boolean upperPadding) {
        static Bounds capture(Chunk target, GenerationContext context) {
            int bottom = target.getBottomSectionCoord(), top = target.getTopSectionCoord();
            // Paged storage reconstructs BLOCK from saved boundary geometry. Without
            // a frame we likewise have no proof that the outer layers are padding.
            if (context == null || context.generator().pagedSections())
                return new Bounds(target.getPos(), bottom, top, false, false);
            var generator = context.generator();
            int lo = target.getBottomY(), hi = target.getTopY();
            var terrain = context.terrainWindow(lo, hi);
            // The native feature source can be taller than the density band (Nether).
            // Exclude both that source and the extra light section projected on each side.
            var source = generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), lo - 16, hi + 16)
                    .orElse(null);
            return new Bounds(target.getPos(), bottom, top,
                    terrain.terrain(lo) && (source == null || source.minY() >= lo + 16),
                    terrain.terrain(hi - 1) && (source == null || source.maxYExclusive() <= hi - 16));
        }

        Bounds at(net.minecraft.util.math.ChunkPos column) {
            return new Bounds(column, bottom, top, lowerPadding, upperPadding);
        }
    }
}
