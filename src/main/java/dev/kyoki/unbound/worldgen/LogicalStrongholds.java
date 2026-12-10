package dev.kyoki.unbound.worldgen;

import com.mojang.datafixers.util.Pair;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationChunkGeometry;
import dev.kyoki.unbound.spatial.GenerationChunkPosition;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalStrongholdRings;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.Stratum;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructurePresence;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.gen.structure.Structure;

/**
 * Vanilla's finite inner strongholds plus lazy exact outer rings. Source: StructurePlacementCalculator.java:97-136
 * (ring progression and biome adjustment), ConcentricRingsStructurePlacement.java:66-71 (candidate predicate), and
 * ChunkGenerator.java:195-212,235-255 (locate and reference checks), decompiled Yarn 1.20.1+build.10.
 */
public final class LogicalStrongholds {
    private static final Map<LogicalChunkGenerator, Map<ConcentricRingsStructurePlacement, LogicalStrongholds>> CACHE = new WeakHashMap<>();
    private final SpaceId space;
    private final List<VanillaCandidate> vanilla;
    private final int vanillaMinX, vanillaMaxX, vanillaMinZ, vanillaMaxZ;
    private final LogicalStrongholdRings outer;
    private final ConcurrentHashMap<VanillaCandidate, LogicalChunkKey> adjusted = new ConcurrentHashMap<>();
    private static final int OUTER_ADJUSTMENT_CACHE_SIZE = 256;
    private final LinkedHashMap<LogicalChunkKey, LogicalChunkKey> adjustedOuter = new LinkedHashMap<>(16, .75f, true);
    private static final int START_WINDOW_CHUNKS = 64;
    private static final int START_WINDOW_CACHE_SIZE = 256;
    private final LinkedHashMap<StartWindow, Set<GenerationChunkPosition>> startWindows = new LinkedHashMap<>(16, .75f, true);

    private record StartWindow(SimulationOrigin origin, int x, int z) { }

    private LogicalStrongholds(GenerationContext context, ConcentricRingsStructurePlacement placement) {
        this.space = new SpaceId(context.generator().logicalDimension().toString());
        this.vanilla = vanillaCandidates(context.worldSeed(), placement.getDistance(), placement.getSpread(), placement.getCount());
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (VanillaCandidate candidate : vanilla) {
            minX = Math.min(minX, candidate.chunk().x); maxX = Math.max(maxX, candidate.chunk().x);
            minZ = Math.min(minZ, candidate.chunk().z); maxZ = Math.max(maxZ, candidate.chunk().z);
        }
        vanillaMinX = minX; vanillaMaxX = maxX; vanillaMinZ = minZ; vanillaMaxZ = maxZ;
        this.outer = new LogicalStrongholdRings(context.worldSeed(), space, List.of(), context.coordinateIdentity());
    }

    private static LogicalStrongholds of(GenerationContext context, ConcentricRingsStructurePlacement placement) {
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(context.generator(), unused -> new IdentityHashMap<>())
                    .computeIfAbsent(placement, p -> new LogicalStrongholds(context, p));
        }
    }

    /** Finite vanilla geometry, with the same per-candidate split seed. Biome searches are deferred until a local query needs them. */
    public static List<VanillaCandidate> vanillaCandidates(long seed, int distance, int spread, int count) {
        if (count == 0) return List.of();
        if (count < 0 || distance < 0 || spread < 0) throw new IllegalArgumentException("Negative vanilla placement parameter");
        var result = new ArrayList<VanillaCandidate>(count);
        Random random = Random.create(seed);
        double angle = random.nextDouble() * Math.PI * 2;
        int inRing = 0, ring = 0, width = spread;
        for (int n = 0; n < count; n++) {
            double radius = (double) (4 * distance + distance * ring * 6) + (random.nextDouble() - 0.5) * ((double) distance * 2.5);
            int x = (int) Math.round(Math.cos(angle) * radius), z = (int) Math.round(Math.sin(angle) * radius);
            // CheckedRandom.split() is exactly new CheckedRandom(nextLong()); retain that seed to run the search lazily.
            result.add(new VanillaCandidate(new ChunkPos(x, z), random.nextLong()));
            angle += Math.PI * 2 / (double) width;
            if (++inRing != width) continue;
            inRing = 0;
            width += 2 * width / (++ring + 1);
            width = Math.min(width, count - n);
            angle += random.nextDouble() * Math.PI * 2;
        }
        return List.copyOf(result);
    }

    public record VanillaCandidate(ChunkPos chunk, long biomeSeed) { }

    public static boolean isStartChunk(GenerationContext context, ConcentricRingsStructurePlacement placement, int physicalChunkX, int physicalChunkZ) {
        var position = GenerationChunkPosition.query(physicalChunkX, physicalChunkZ);
        var adapter = of(context, placement);
        var window = new StartWindow(context.frame().origin(), Math.floorDiv(physicalChunkX, START_WINDOW_CHUNKS), Math.floorDiv(physicalChunkZ, START_WINDOW_CHUNKS));
        synchronized (adapter.startWindows) {
            Set<GenerationChunkPosition> starts = adapter.startWindows.get(window);
            if (starts == null) {
                int x = Math.addExact(Math.multiplyExact(window.x(), START_WINDOW_CHUNKS), START_WINDOW_CHUNKS / 2);
                int z = Math.addExact(Math.multiplyExact(window.z(), START_WINDOW_CHUNKS), START_WINDOW_CHUNKS / 2);
                // Storage aliases share canonical generation geometry. The candidate envelope admits
                // a tile center just beyond a valid edge query without relaxing the original point.
                var origin = new SimulationOrigin(adapter.space, window.origin().sectorX(), window.origin().sectorZ());
                var center = new GenerationChunkPosition(x, z).logical(origin);
                var selected = new LinkedHashSet<GenerationChunkPosition>();
                for (var candidate : adapter.query(context, placement, center, START_WINDOW_CHUNKS / 2))
                    selected.add(GenerationChunkPosition.project(origin, candidate));
                starts = Set.copyOf(selected);
                adapter.startWindows.put(window, starts);
                if (adapter.startWindows.size() > START_WINDOW_CACHE_SIZE)
                    adapter.startWindows.remove(adapter.startWindows.keySet().iterator().next());
            }
            return starts.contains(position);
        }
    }

    /** A bounded logical query, projected only after candidates have been selected; no entire logical ring is materialized. */
    public static List<ChunkPos> candidates(GenerationContext context, ConcentricRingsStructurePlacement placement,
                                            int physicalChunkX, int physicalChunkZ, int radius) {
        var adapter = of(context, placement);
        var result = new ArrayList<ChunkPos>();
        for (var logical : adapter.query(context, placement, adapter.logical(context, physicalChunkX, physicalChunkZ), radius)) {
            try {
                var physical = GenerationChunkGeometry.physical(context.frame().origin(), adapter.space, logical);
                result.add(new ChunkPos(physical.x(), physical.z()));
            } catch (IllegalArgumentException outsidePhysicalWindow) {
                // A vanilla BlockPos cannot describe a candidate outside this frame; subsequent frames can query the same exact key.
            }
        }
        return List.copyOf(result);
    }

    private List<LogicalChunkKey> query(GenerationContext context, ConcentricRingsStructurePlacement placement, LogicalChunkKey center, int radius) {
        if (radius < 0) throw new IllegalArgumentException("Negative query radius");
        var result = new LinkedHashSet<LogicalChunkKey>();
        if (vanillaMayOverlap(center, radius)) for (VanillaCandidate candidate : vanilla) {
            // Vanilla's 112-block biome search moves the selected chunk by at most seven chunks on either horizontal axis.
            if (!GenerationChunkGeometry.withinSquare(GenerationChunkGeometry.atOrigin(space, candidate.chunk().x, candidate.chunk().z), center, radius, 8)) continue;
            LogicalChunkKey actual = adjusted.computeIfAbsent(candidate, c -> adjust(context, placement, c));
            if (GenerationChunkGeometry.withinSquare(actual, center, radius, 0))
                result.add(actual);
        }
        if (placement.getCount() == 128) for (var raw : outer.query(center, radius, 8)) {
            LogicalChunkKey actual = adjustOuter(context, placement, raw);
            if (GenerationChunkGeometry.withinSquare(actual, center, radius, 0)) result.add(actual);
        }
        return List.copyOf(result);
    }

    private boolean vanillaMayOverlap(LogicalChunkKey center, int radius) {
        if (vanilla.isEmpty()) return false;
        // Preserve the existing inclusive eight-chunk biome margin without subtracting a huge
        // query center from every finite native candidate. Long bounds also avoid radius overflow.
        long reach = (long) radius + 8;
        return center.x().compareTo(ExactInteger.of((long) vanillaMinX - reach)) >= 0
                && center.x().compareTo(ExactInteger.of((long) vanillaMaxX + reach)) <= 0
                && center.z().compareTo(ExactInteger.of((long) vanillaMinZ - reach)) >= 0
                && center.z().compareTo(ExactInteger.of((long) vanillaMaxZ + reach)) <= 0;
    }

    private LogicalChunkKey adjustOuter(GenerationContext context, ConcentricRingsStructurePlacement placement, LogicalChunkKey raw) {
        synchronized (adjustedOuter) {
            var cached = adjustedOuter.get(raw);
            if (cached != null) return cached;
            var chart = GenerationChunkGeometry.chart(context.frame().origin(), space, raw);
            var source = context.generator().context(new FrameState(chart.origin(), BigInteger.ZERO));
            var noise = context.generator().noise(source);
            var found = source.call(() -> context.generator().getBiomeSource().locateBiome(
                    ChunkSectionPos.getOffsetPos(chart.candidate().x(), 8), 0, ChunkSectionPos.getOffsetPos(chart.candidate().z(), 8),
                    112, placement.getPreferredBiomes()::contains, Random.create(outer.biomeSeed(raw)), noise.getMultiNoiseSampler()));
            ChunkPos actual = found == null ? null : new ChunkPos(found.getFirst());
            var result = actual == null ? raw : GenerationChunkGeometry.logical(chart.origin(), space, actual.x, actual.z);
            adjustedOuter.put(raw, result);
            if (adjustedOuter.size() > OUTER_ADJUSTMENT_CACHE_SIZE) adjustedOuter.remove(adjustedOuter.keySet().iterator().next());
            return result;
        }
    }

    private LogicalChunkKey adjust(GenerationContext context, ConcentricRingsStructurePlacement placement, VanillaCandidate candidate) {
        // Biome adjustment is always sampled at the logical origin chart, independent of the live physical frame and slab.
        GenerationContext zero = context.generator().context(FrameState.zero(context.frame().space()));
        var noise = context.generator().noise(zero);
        var found = zero.call(() -> context.generator().getBiomeSource().locateBiome(
                ChunkSectionPos.getOffsetPos(candidate.chunk().x, 8), 0, ChunkSectionPos.getOffsetPos(candidate.chunk().z, 8),
                112, placement.getPreferredBiomes()::contains, Random.create(candidate.biomeSeed()), noise.getMultiNoiseSampler()));
        ChunkPos chunk = found == null ? candidate.chunk() : new ChunkPos(found.getFirst());
        return GenerationChunkGeometry.atOrigin(space, chunk.x, chunk.z);
    }

    private LogicalChunkKey logical(GenerationContext context, int chunkX, int chunkZ) {
        return GenerationChunkGeometry.logical(context.frame().origin(), space, chunkX, chunkZ);
    }

    /** Vanilla's locate checks, applied to progressively larger finite local windows until the nearest hit is proved. */
    public static Pair<BlockPos, RegistryEntry<Structure>> locate(GenerationContext context, Set<RegistryEntry<Structure>> structures,
            ServerWorld world, StructureAccessor accessor, BlockPos center, boolean skipReferenced, ConcentricRingsStructurePlacement placement) {
        if (context.generator().stratum().physicalBand(context.frame().verticalOrigin(), world.getBottomY(), world.getTopY()).isEmpty()) return null;
        int cx = ChunkSectionPos.getSectionCoord(center.getX()), cz = ChunkSectionPos.getSectionCoord(center.getZ());
        int maximum = PhysicalChunkPosition.LIMIT + Math.max(Math.abs(cx), Math.abs(cz));
        var inspected = new LinkedHashSet<ChunkPos>();
        Pair<BlockPos, RegistryEntry<Structure>> best = null;
        double distance = Double.MAX_VALUE;
        for (int radius = Math.min(512, maximum); ; radius = (int) Math.min((long) maximum, 2L * radius)) {
            var candidates = new ArrayList<>(candidates(context, placement, cx, cz, radius));
            candidates.sort(Comparator.comparingDouble(p -> squareDistance(center, p)));
            for (ChunkPos candidate : candidates) {
                double d = squareDistance(center, candidate);
                if (d >= distance || !inspected.add(candidate)) continue;
                Pair<BlockPos, RegistryEntry<Structure>> found = locateCandidate(structures, world, accessor, skipReferenced, placement, candidate);
                if (found != null) { best = found; distance = d; }
            }
            // Outside this square every candidate is farther away than radius*16-16, including center's within-chunk offset.
            double safeDistance = Math.max(0, radius * 16.0 - 16);
            if ((best != null && distance <= safeDistance * safeDistance) || radius == maximum) return best;
        }
    }

    private static double squareDistance(BlockPos center, ChunkPos candidate) {
        return center.getSquaredDistance(new BlockPos(ChunkSectionPos.getOffsetPos(candidate.x, 8), 32, ChunkSectionPos.getOffsetPos(candidate.z, 8)));
    }

    private static Pair<BlockPos, RegistryEntry<Structure>> locateCandidate(Set<RegistryEntry<Structure>> structures, ServerWorld world,
            StructureAccessor accessor, boolean skipReferenced, ConcentricRingsStructurePlacement placement, ChunkPos pos) {
        for (RegistryEntry<Structure> entry : structures) {
            StructurePresence presence = accessor.getStructurePresence(pos, entry.value(), skipReferenced);
            if (presence == StructurePresence.START_NOT_PRESENT) continue;
            if (!skipReferenced && presence == StructurePresence.START_PRESENT) return Pair.of(placement.getLocatePos(pos), entry);
            Chunk chunk = world.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_STARTS);
            StructureStart start = accessor.getStructureStart(ChunkSectionPos.from(chunk), entry.value(), chunk);
            if (start == null || !start.hasChildren()) continue;
            if (skipReferenced) {
                if (!start.isNeverReferenced()) continue;
                accessor.incrementReferences(start);
            }
            return Pair.of(placement.getLocatePos(start.getPos()), entry);
        }
        return null;
    }
}
