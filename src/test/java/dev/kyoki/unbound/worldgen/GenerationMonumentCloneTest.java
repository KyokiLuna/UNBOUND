package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.OceanMonumentGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

/** A monument's native NBT omits its internal room graph; cloning must invoke vanilla's reconstruction. */
class GenerationMonumentCloneTest {
    @Test void cachedStartsAndCarversKeepNativeMonumentRoomsAndIndependentInstances() throws Exception {
        var sampling = new WorldgenSampling(0x4d4f4e554d454e54L);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var registries = biomes(sampling);
        var structures = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        var structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        ProtoChunk original = new ProtoChunk(new ChunkPos(7, -11), UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, registries, null);
        original.setStatus(ChunkStatus.CARVERS);
        var base = nativeBase(context, original.getPos());
        original.setStructureStart(structure, new StructureStart(structure, original.getPos(), 0, new StructurePiecesList(List.of(base))));
        List<String> expected = rooms(base, structures);
        assertTrue(expected.size() >= 20, "fixture must contain the actual native room/wing/penthouse graph");
        var headers = context.call(() -> new GenerationRawSource.Starts(original, registries, structures));
        var snapshot = context.call(() -> GenerationChunkSnapshot.capture(original, registries, structures));
        ProtoChunk headerCopy = context.call(headers::instantiate);
        ProtoChunk first = context.call(snapshot::instantiate), second = context.call(snapshot::instantiate);
        assertEquals(expected, rooms(base(headerCopy, structure), structures), "STARTS clone discarded native monument rooms");
        assertEquals(expected, rooms(base(first, structure), structures), "CARVERS snapshot discarded native monument rooms");
        children(base(first, structure)).get(0).translate(100, 32, -70);
        assertEquals(expected, rooms(base(second, structure), structures), "private owner room geometry was shared");
        assertEquals(expected, rooms(base, structures), "native captured source room geometry was mutated");
    }

    @Test void bothVerticalProjectionsMoveEveryNativeRoomAndLeaveTheSourceImmutable() throws Exception {
        var sampling = new WorldgenSampling(0x4d4f4e554d454e54L);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var registries = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        Structure structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        ChunkPos pos = new ChunkPos(7, -11);
        var original = new StructureStart(structure, pos, 0, new StructurePiecesList(List.of(nativeBase(context, pos))));
        var expectedSource = rooms((OceanMonumentGenerator.Base) original.getChildren().get(0), registries);
        for (int dy : new int[]{-2048, 2048}) {
            var projected = GenerationStructureClone.copy(original, registries, context, 0, dy, 0);
            assertEquals(shiftedRooms((OceanMonumentGenerator.Base) original.getChildren().get(0), registries, dy),
                    rooms((OceanMonumentGenerator.Base) projected.getChildren().get(0), registries));
            assertEquals(original.getBoundingBox().getMinY() + dy, projected.getBoundingBox().getMinY());
        }
        assertEquals(expectedSource, rooms((OceanMonumentGenerator.Base) original.getChildren().get(0), registries));
    }

    @Test void nativeSavedStartReadRestoresLogicalSeedAndPartialSlabRoomCoordinates() throws Exception {
        var sampling = new WorldgenSampling(0x4d4f4e554d454e54L);
        Structure structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        Registry<Structure> structures = new SimpleRegistry<>(RegistryKeys.STRUCTURE, Lifecycle.stable());
        Registry.register(structures, StructureKeys.MONUMENT, structure);
        var registries = new StructureContext(null, new DynamicRegistryManager.ImmutableImpl(List.of(structures)), null);
        var originalFrame = WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO);
        var frame = originalFrame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ONE);
        var context = sampling.logical.context(frame);
        ChunkPos pos = new ChunkPos(7 - dev.kyoki.unbound.spatial.FrameConstants.SECTOR_CHUNKS,
                -11 + dev.kyoki.unbound.spatial.FrameConstants.SECTOR_CHUNKS);
        var source = new StructureStart(structure, pos, 3, new StructurePiecesList(List.of(nativeBase(context, pos))));
        var projected = GenerationStructureClone.copy(source, registries, context, 0, -2048, 0);
        var serialized = projected.toNbt(registries, pos);
        var originalBytes = serialized.copy();
        NbtCompound starts = new NbtCompound(); starts.put("minecraft:monument", serialized);
        NbtCompound structureData = new NbtCompound(); structureData.put("starts", starts);
        var read = ChunkSerializer.class.getDeclaredMethod("readStructureStarts", StructureContext.class, NbtCompound.class, long.class);
        read.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Structure, StructureStart> decoded = context.call(() -> {
            try { return (Map<Structure, StructureStart>) read.invoke(null, registries, structureData, sampling.seed); }
            catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
        });
        var actual = decoded.get(structure);
        assertNotNull(actual);
        assertEquals(serialized, actual.toNbt(registries, pos));
        assertEquals(3, actual.getReferences());
        assertEquals(rooms((OceanMonumentGenerator.Base) projected.getChildren().get(0), registries),
                rooms((OceanMonumentGenerator.Base) actual.getChildren().get(0), registries),
                "actual native serializer read must preserve hidden room graph and every partial-slab coordinate");
        assertEquals(originalBytes, serialized, "saved input NBT must remain immutable");
    }

    @Test void metadataReplacementRepairsHiddenRoomsAndKeepsLiveReferences() throws Exception {
        var sampling = new WorldgenSampling(0x4d4f4e554d454e54L);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var registries = new StructureContext(null, DynamicRegistryManager.EMPTY, null);
        Structure structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MONUMENT).value();
        ChunkPos pos = new ChunkPos(7, -11);
        var original = new StructureStart(structure, pos, 0, new StructurePiecesList(List.of(nativeBase(context, pos))));
        var changed = GenerationStructureClone.copy(original, registries, context, 0, 32, 0);
        var patch = StructureMetadata.compare(Map.of(structure, original), Map.of(structure, changed), registries);
        var target = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes(sampling), null);
        var published = GenerationStructureClone.copy(original, registries, context, 0, 0, 0);
        published.incrementReferences(); target.setStructureStart(structure, published);
        context.run(() -> StructureMetadata.apply(patch, target, registries));
        assertEquals(1, target.getStructureStart(structure).getReferences());
        assertEquals(rooms((OceanMonumentGenerator.Base) changed.getChildren().get(0), registries), rooms(base(target, structure), registries));
    }

    static OceanMonumentGenerator.Base nativeBase(GenerationContext context, ChunkPos chunk) {
        return context.call(() -> {
            ChunkRandom random = new ChunkRandom(new CheckedRandom(0));
            random.setCarverSeed(context.worldSeed(), chunk.x, chunk.z);
            Direction direction = Direction.Type.HORIZONTAL.random(random);
            return new OceanMonumentGenerator.Base(random, chunk.getStartX() - 29, chunk.getStartZ() - 29, direction);
        });
    }

    static Registry<Biome> biomes(WorldgenSampling sampling) {
        Registry<Biome> result = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        for (var key : List.of(BiomeKeys.PLAINS, BiomeKeys.THE_VOID)) Registry.register(result, key,
                sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(key).value());
        return result;
    }

    static OceanMonumentGenerator.Base base(ProtoChunk chunk, Structure structure) {
        return (OceanMonumentGenerator.Base) chunk.getStructureStart(structure).getChildren().get(0);
    }

    @SuppressWarnings("unchecked")
    static List<StructurePiece> children(OceanMonumentGenerator.Base base) throws Exception {
        Field field = OceanMonumentGenerator.Base.class.getDeclaredField("children");
        field.setAccessible(true);
        return (List<StructurePiece>) field.get(base);
    }

    static List<String> rooms(OceanMonumentGenerator.Base base, StructureContext context) throws Exception {
        List<String> result = new ArrayList<>();
        for (StructurePiece child : children(base)) result.add(child.getClass().getName() + ':' + child.toNbt(context));
        return List.copyOf(result);
    }

    private static List<String> shiftedRooms(OceanMonumentGenerator.Base base, StructureContext context, int dy) throws Exception {
        List<String> result = new ArrayList<>();
        for (StructurePiece child : children(base))
            result.add(child.getClass().getName() + ':' + GenerationNbtProjection.structurePiece(child.toNbt(context), dy));
        return List.copyOf(result);
    }
}
