package dev.kyoki.unbound.worldgen;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.LongFunction;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.light.LightingProvider;

/** Runs vanilla creature population on private complete source terrain and returns only new serialized entities. */
public final class CanonicalPopulation {
    private CanonicalPopulation() { }

    public static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center) {
        // Preserve this existing API's native refresh of its caller-owned source chunks.
        return source.call(() -> source.withPhysicalY(() -> {
            LightingProvider lighting = CanonicalLighting.solveProvider(center, merged, world.getDimension().hasSkyLight());
            return generateWithLight(generator, world, source, merged, center, () -> lighting);
        }));
    }

    /** Native population may finish without asking for light; any actual request gets the exact source solve. */
    public static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center, Supplier<LightingProvider> lighting) {
        Objects.requireNonNull(lighting);
        return source.call(() -> source.withPhysicalY(() -> generateWithLight(generator, world, source, merged, center, lighting)));
    }

    /** Exact native source geometry can prove direct SKY15 without constructing its fallback engine. */
    public static List<NbtCompound> generateNativeSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center, Supplier<LightingProvider> lighting) {
        Objects.requireNonNull(lighting);
        return source.call(() -> source.withPhysicalY(() -> generateWithLight(generator, world, source, merged, center, lighting, true)));
    }

    /** Native reads resolve exact FEATURES neighbors on demand; constructor headers never supply terrain. */
    public static List<NbtCompound> generateNativeSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            ProtoChunk middle, LongFunction<ProtoChunk> neighbors, Supplier<LightingProvider> lighting) {
        Objects.requireNonNull(neighbors);
        Objects.requireNonNull(lighting);
        return source.call(() -> source.withPhysicalY(() -> generateWithLight(generator, world, source,
                new Terrain(world, middle, neighbors), lighting, true)));
    }

    /** Only proved native raw/feature graphs may answer biome-only demand below FEATURES. */
    public static List<NbtCompound> generateNativeSource(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            ProtoChunk middle, LongFunction<ProtoChunk> neighbors, boolean stableBiomePalettes,
            LongFunction<ProtoChunk> biomes, Supplier<LightingProvider> lighting) {
        Objects.requireNonNull(neighbors);
        Objects.requireNonNull(lighting);
        if (stableBiomePalettes) Objects.requireNonNull(biomes);
        return source.call(() -> source.withPhysicalY(() -> generateWithLight(generator, world, source,
                new Terrain(world, middle, neighbors, stableBiomePalettes ? biomes : null), lighting, true)));
    }

    static List<NbtCompound> generate(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
                                      CanonicalLighting.Completed completed) {
        return source.call(() -> source.withPhysicalY(() -> generateWithLight(generator, world, source,
                completed.populationTerrain(), completed.center(), completed::populationLighting)));
    }

    private static List<NbtCompound> generateWithLight(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center, Supplier<LightingProvider> lighting) {
        return generateWithLight(generator, world, source, merged, center, lighting, false);
    }

    private static List<NbtCompound> generateWithLight(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Map<Long, ProtoChunk> merged, ChunkPos center, Supplier<LightingProvider> lighting, boolean nativeSource) {
        return generateWithLight(generator, world, source, new Terrain(merged, center), lighting, nativeSource);
    }

    private static List<NbtCompound> generateWithLight(LogicalChunkGenerator generator, ServerWorld world, GenerationContext source,
            Terrain terrain, Supplier<LightingProvider> lighting, boolean nativeSource) {
        if (source.generator() != generator || source.frame().originYBlocks().signum() != 0)
            throw new IllegalArgumentException("Canonical population requires the generator's source-Y-zero context");
        return source.call(() -> source.withPhysicalY(() -> {
            ProtoChunk middle = terrain.middle;
            ChunkRegion region = new ChunkRegion(world, terrain.ordered, ChunkStatus.SPAWN, -1) {
                @Override public Chunk getChunk(int cx, int cz, ChunkStatus leastStatus, boolean create) {
                    if (!terrain.contains(cx, cz)) return super.getChunk(cx, cz, leastStatus, create);
                    ProtoChunk owner = terrain.require(cx, cz);
                    if (owner.getStatus().isAtLeast(leastStatus)) return owner;
                    if (!create) return null;
                    throw new IllegalStateException("Population requested unavailable source status " + leastStatus + " at " + owner.getPos());
                }
                @Override public net.minecraft.registry.entry.RegistryEntry<net.minecraft.world.biome.Biome> getBiomeForNoiseGen(int x, int y, int z) {
                    int cx = net.minecraft.world.biome.source.BiomeCoords.toChunk(x);
                    int cz = net.minecraft.world.biome.source.BiomeCoords.toChunk(z);
                    if (terrain.biomeNeighbors == null || !terrain.contains(cx, cz))
                        return super.getBiomeForNoiseGen(x, y, z);
                    return terrain.biomes(cx, cz).getBiomeForNoiseGen(x, y, z);
                }
                @Override public net.minecraft.world.LocalDifficulty getLocalDifficulty(BlockPos pos) {
                    return GenerationEnvironment.difficulty(getDifficulty());
                }
                @Override public float getMoonSize() { return GenerationEnvironment.moonSize(); }
                @Override public int getBottomY() { return middle.getBottomY(); }
                @Override public int getHeight() { return middle.getHeight(); }
                private LightingProvider demandedLight;
                private java.util.Set<ProtoChunk> refreshedSky;
                @Override public int getBaseLightLevel(BlockPos pos, int ambientDarkness) {
                    if (nativeSource && demandedLight == null && ambientDarkness == 0
                            && generator.hasSkyLight() && world.getDimension().hasSkyLight()) {
                        ProtoChunk owner = terrain.find(pos.getX() >> 4, pos.getZ() >> 4);
                        if (owner != null && owner.getClass() == ProtoChunk.class && !owner.isOutOfHeightLimit(pos)
                                && owner.getBlendingData() == null && !owner.hasBelowZeroRetrogen()
                                && owner.getChunkSkyLight().getClass() == net.minecraft.world.chunk.light.ChunkSkyLight.class
                                && dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.of(owner.getChunkSkyLight()) == null
                                && dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.attached(owner) == null) {
                            if (refreshedSky == null) refreshedSky = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                            if (!refreshedSky.contains(owner)) {
                                owner.refreshSurfaceY();
                                refreshedSky.add(owner);
                            }
                            // Native propagateLight supplies15 at/above this actual column cutoff.
                            // max(SKY - 0, BLOCK[0..15]) is therefore exactly15, regardless of neighbors.
                            if (pos.getY() >= owner.getChunkSkyLight().get(pos.getX() & 15, pos.getZ() & 15)) return 15;
                        }
                    }
                    return getLightingProvider().getLight(pos, ambientDarkness);
                }
                @Override public LightingProvider getLightingProvider() {
                    if (demandedLight == null) demandedLight = Objects.requireNonNull(lighting.get(), "Population LIGHT cannot be null");
                    return demandedLight;
                }
                @Override public boolean needsBlending(ChunkPos pos, int radius) { return false; }
                @Override public boolean spawnEntity(Entity entity) {
                    ChunkPos pos = entity.getChunkPos();
                    ProtoChunk target = terrain.find(pos.x, pos.z);
                    if (target == null) throw new IllegalStateException("Native population escaped its private source neighborhood");
                    target.addEntity(entity);
                    return true;
                }
                @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags, int maxDepth) {
                    throw new IllegalStateException("Vanilla creature population attempted an unexpected terrain mutation");
                }
            };
            generator.runNativePopulation(source, region);
            List<NbtCompound> added = new ArrayList<>();
            for (int i = 0; i < terrain.loaded.length; i++) {
                ProtoChunk owner = terrain.loaded[i];
                if (owner == null) continue; // Every native read and entity insertion must first resolve its owner.
                var remaining = new ArrayList<>(terrain.before.get(i));
                for (NbtCompound nbt : owner.getEntities())
                    if (!remaining.remove(nbt)) added.add(nbt.copy());
                if (!remaining.isEmpty()) throw new IllegalStateException("Population removed pre-existing generated entities");
            }
            return List.copyOf(added);
        }));
    }

    /** Worker-confined native region ownership; only real source chunks may escape require/find. */
    private static final class Terrain {
        private final ProtoChunk middle;
        private final ChunkPos center;
        private final List<Chunk> ordered = new ArrayList<>(9);
        private final List<List<NbtCompound>> before = new ArrayList<>(9);
        private final ProtoChunk[] loaded = new ProtoChunk[9];
        private final LongFunction<ProtoChunk> neighbors;
        private final LongFunction<ProtoChunk> biomeNeighbors;
        private final ProtoChunk[] biomeViews;

        Terrain(Map<Long, ProtoChunk> merged, ChunkPos center) {
            this.middle = Objects.requireNonNull(merged.get(center.toLong()), "Population center is absent");
            this.center = center;
            this.neighbors = null;
            this.biomeNeighbors = null;
            this.biomeViews = null;
            if (merged.size() != 9) throw new IllegalArgumentException("Canonical population requires three-by-three private source chunks");
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
                ProtoChunk owner = validate(merged.get(ChunkPos.toLong(x, z)), x, z, false);
                ordered.add(owner);
                before.add(null);
                publish(owner, ordered.size() - 1);
            }
        }

        Terrain(ServerWorld world, ProtoChunk middle, LongFunction<ProtoChunk> neighbors) {
            this(world, middle, neighbors, null);
        }

        Terrain(ServerWorld world, ProtoChunk middle, LongFunction<ProtoChunk> neighbors, LongFunction<ProtoChunk> biomeNeighbors) {
            this.middle = Objects.requireNonNull(middle, "Population center is absent");
            this.center = middle.getPos();
            this.neighbors = neighbors;
            this.biomeNeighbors = biomeNeighbors;
            this.biomeViews = biomeNeighbors == null ? null : new ProtoChunk[9];
            validate(middle, center.x, center.z, true);
            var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
            var headers = new GenerationHeaderSections(middle, biomes);
            for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
                // ChunkRegion's constructor reads only native owner positions and center metadata.
                // The EMPTY headers never escape this list: all in-bounds getChunk calls resolve below.
                ordered.add(x == center.x && z == center.z ? middle : headers.instantiate(new ChunkPos(x, z), middle, biomes));
                before.add(null);
            }
            publish(middle, 4);
        }

        boolean contains(int x, int z) {
            return x >= center.x - 1 && x <= center.x + 1 && z >= center.z - 1 && z <= center.z + 1;
        }

        ProtoChunk find(int x, int z) { return contains(x, z) ? require(x, z) : null; }

        ProtoChunk require(int x, int z) {
            int index = x - center.x + 1 + (z - center.z + 1) * 3;
            ProtoChunk owner = loaded[index];
            if (owner == null) {
                // Do not hold a cache monitor or use a reentrant compute callback around private FEATURES.
                owner = validate(neighbors.apply(ChunkPos.toLong(x, z)), x, z, true);
                publish(owner, index);
            }
            return owner;
        }

        ProtoChunk biomes(int x, int z) {
            int index = x - center.x + 1 + (z - center.z + 1) * 3;
            ProtoChunk owner = loaded[index];
            if (owner != null) return owner; // Preserve any already-observed FEATURES palette.
            owner = biomeViews[index];
            if (owner == null) {
                owner = validate(biomeNeighbors.apply(ChunkPos.toLong(x, z)), x, z, false);
                if (!owner.getStatus().isAtLeast(ChunkStatus.BIOMES))
                    throw new IllegalArgumentException("Population biome source is below BIOMES");
                biomeViews[index] = owner;
            }
            // No publication into loaded/ordered: block, height, light and entity reads
            // still resolve complete FEATURES through require(), never this air-only view.
            return owner;
        }

        private ProtoChunk validate(ProtoChunk owner, int x, int z, boolean requireFeatures) {
            if (owner == null || owner.getPos().x != x || owner.getPos().z != z
                    || owner.getBottomY() != middle.getBottomY() || owner.getHeight() != middle.getHeight()
                    || requireFeatures && !owner.getStatus().isAtLeast(ChunkStatus.FEATURES))
                throw new IllegalArgumentException("Canonical population source owner, status or bounds disagree");
            return owner;
        }

        private void publish(ProtoChunk owner, int index) {
            // Snapshot before native code can observe or add entities; preserve the original Z/X extraction order.
            before.set(index, owner.getEntities().stream().map(NbtCompound::copy).toList());
            loaded[index] = owner;
            ordered.set(index, owner);
        }
    }
}
