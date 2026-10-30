package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.FrameConstants;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

/** Native reference traversal assigns a shared decorator RNG to multiple starts of the same structure. */
class GenerationStructureOrderTest {
    private static final List<ChunkPos> STARTS = List.of(new ChunkPos(-2, -3), new ChunkPos(-1, 2),
            new ChunkPos(0, 0), new ChunkPos(1, -2), new ChunkPos(2, 1), new ChunkPos(3, 3));

    @Test void actualAccessorAssignsTheSameDecoratorDrawsAfterAFrameTranslation() {
        var sampling = new WorldgenSampling(0x57a47L);
        var frame = WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO);
        var a = fixture(sampling, 0, 0);
        int delta = FrameConstants.SECTOR_CHUNKS;
        var b = fixture(sampling, -delta, delta);
        var beforeA = a.references().toLongArray(); var beforeB = b.references().toLongArray();
        assertNotEquals(a.relativeOrder(), b.relativeOrder(),
                "the fixed native packed-reference fixture must expose a real physical hash iteration difference");
        var contextA = sampling.logical.context(frame);
        var contextB = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        var first = contextA.call(a::draws);
        var second = contextB.call(b::draws);
        assertEquals(first, second, "actual StructureAccessor reference order changed the per-start shared decorator RNG draws");
        assertEquals(STARTS, contextA.call(a::relativeOrder), "logical generation must visit signed chunk X then Z");
        assertEquals(STARTS, contextB.call(b::relativeOrder));
        assertArrayEquals(beforeA, a.references().toLongArray(), "canonical traversal must not mutate native reference sets");
        assertArrayEquals(beforeB, b.references().toLongArray());
    }

    @Test void ordinaryAccessorKeepsNativeOrderAndStillFiltersMissingAndEmptyStarts() {
        var sampling = new WorldgenSampling(0x57a47L);
        var fixture = fixture(sampling, 0, 0);
        var ordinary = fixture.relativeOrder();
        assertEquals(fixture.nativeValidOrder(), ordinary, "ordinary gameplay must retain the actual native reference iteration");
        assertEquals(STARTS.size(), ordinary.size(), "missing and DEFAULT starts must remain filtered by vanilla");
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        assertEquals(STARTS, context.call(fixture::relativeOrder));
        assertNull(GenerationContext.current());
        assertEquals(ordinary, fixture.relativeOrder(), "generation scope must not leak into later gameplay lookups");
    }

    private record Fixture(StructureAccessor accessor, Structure structure, ChunkSectionPos query,
            LongSet references, int dx, int dz) {
        List<ChunkPos> relativeOrder() {
            return accessor.getStructureStarts(query, structure).stream()
                    .map(start -> new ChunkPos(start.getPos().x - dx, start.getPos().z - dz)).toList();
        }

        Map<String, Long> draws() {
            // ChunkGenerator.generateFeatures:287 seeds once per structure, then :291 visits this
            // exact accessor list with that same RNG; each native start consumes from the stream.
            var random = new ChunkRandom(new CheckedRandom(0)); random.setDecoratorSeed(0x47a3L, 2, 3);
            Map<String, Long> result = new TreeMap<>();
            for (var start : accessor.getStructureStarts(query, structure)) {
                var relative = new ChunkPos(start.getPos().x - dx, start.getPos().z - dz);
                result.put(relative.toString(), random.nextLong());
            }
            return result;
        }

        List<ChunkPos> nativeValidOrder() {
            List<ChunkPos> result = new ArrayList<>();
            for (long value : references) {
                var pos = new ChunkPos(value);
                var relative = new ChunkPos(pos.x - dx, pos.z - dz);
                if (STARTS.contains(relative)) result.add(relative);
            }
            return List.copyOf(result);
        }
    }

    private static Fixture fixture(WorldgenSampling sampling, int dx, int dz) {
        Structure structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.DESERT_PYRAMID).value();
        var biomes = GenerationMonumentCloneTest.biomes(sampling);
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        LongSet references = new LongOpenHashSet();
        for (ChunkPos relative : STARTS) {
            var pos = new ChunkPos(relative.x + dx, relative.z + dz);
            var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
            chunk.setStatus(ChunkStatus.STRUCTURE_STARTS);
            var piece = new DesertTempleGenerator(new CheckedRandom(1), pos.getStartX(), pos.getStartZ());
            chunk.setStructureStart(structure, new StructureStart(structure, pos, 0, new StructurePiecesList(List.of(piece))));
            chunks.put(pos.toLong(), chunk); references.add(pos.toLong());
        }
        // Native acceptStructureStarts must continue filtering both null headers and empty starts.
        for (int sign : new int[]{-1, 1}) {
            var pos = new ChunkPos(sign * 4 + dx, -sign + dz);
            var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
            chunk.setStatus(ChunkStatus.STRUCTURE_STARTS);
            if (sign > 0) chunk.setStructureStart(structure, StructureStart.DEFAULT);
            chunks.put(pos.toLong(), chunk); references.add(pos.toLong());
        }
        var query = new ChunkPos(dx, dz);
        chunks.get(query.toLong()).setStatus(ChunkStatus.STRUCTURE_REFERENCES);
        chunks.get(query.toLong()).setStructureReferences(Map.of(structure, references));
        WorldAccess world = (WorldAccess) Proxy.newProxyInstance(WorldAccess.class.getClassLoader(), new Class<?>[]{WorldAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getChunk" -> {
                        var chunk = chunks.get(ChunkPos.toLong((Integer) args[0], (Integer) args[1]));
                        assertNotNull(chunk, "unexpected native accessor chunk lookup");
                        yield chunk;
                    }
                    case "getBottomSectionCoord" -> -4;
                    default -> throw new UnsupportedOperationException("Unexpected native accessor dependency: " + method);
                });
        return new Fixture(new StructureAccessor(world, null, null), structure, ChunkSectionPos.from(query, -4), references, dx, dz);
    }
}
