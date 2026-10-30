package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.datafixer.Schemas;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.structure.JigsawJunction;
import net.minecraft.structure.PoolStructurePiece;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.StructureTemplateManager;
import net.minecraft.structure.pool.StructurePool;
import net.minecraft.structure.pool.StructurePoolElement;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.world.level.storage.LevelStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Native jigsaw reservations can exceed their template; a private clone must keep their full bounds. */
class GenerationPieceBoundsTest {
    @TempDir Path scratch;

    @Test void nativeJigsawReservedBoundsAndMutableStateSurviveIndependentCopies() throws Exception {
        withFixture((registries, templates, context) -> {
            var source = nativeReservedPiece(templates, 12);
            var structure = registries.get(RegistryKeys.STRUCTURE).get(StructureKeys.VILLAGE_PLAINS);
            var structures = new StructureContext(null, registries, templates);
            var original = new StructureStart(structure, new ChunkPos(24, 29), 3,
                    new StructurePiecesList(List.of(source)));
            var serialized = source.toNbt(structures).copy();
            // PoolStructurePiece:60 recomputes template bounds, discarding the reservation added by
            // StructurePoolBasedGenerator:249-257. This is the native constructor, not a fake codec.
            var nativeRead = new PoolStructurePiece(structures, serialized.copy());
            assertEquals(source.getBoundingBox().getMaxY() - 12, nativeRead.getBoundingBox().getMaxY());
            var first = GenerationStructureClone.copy(original, structures, context, 0, 0, 0);
            var second = GenerationStructureClone.copy(original, structures, context, 0, 0, 0);
            assertEquals(serialized, first.getChildren().get(0).toNbt(structures));
            assertEquals(serialized, second.getChildren().get(0).toNbt(structures));
            assertEquals(3, first.getReferences());
            first.getChildren().get(0).getBoundingBox().move(7, -9, 11);
            ((PoolStructurePiece) first.getChildren().get(0)).getJunctions().clear();
            assertEquals(serialized, second.getChildren().get(0).toNbt(structures));
            assertEquals(serialized, source.toNbt(structures), "copy state must not alias the captured STARTS piece");
        });
    }

    @Test void nativeReservedBoundsAndJunctionCoordinatesFollowBothFiniteSlabProjections() throws Exception {
        withFixture((registries, templates, context) -> {
            var structures = new StructureContext(null, registries, templates);
            var structure = registries.get(RegistryKeys.STRUCTURE).get(StructureKeys.VILLAGE_PLAINS);
            var source = nativeReservedPiece(templates, 2);
            var original = new StructureStart(structure, new ChunkPos(24, 29), 1,
                    new StructurePiecesList(List.of(source)));
            var serialized = source.toNbt(structures).copy();
            for (int sign : new int[]{-1, 1}) {
                int dx = sign * 2048, dy = -dx, dz = -dx;
                var copied = GenerationStructureClone.copy(original, structures, context, dx, dy, dz);
                var piece = (PoolStructurePiece) copied.getChildren().get(0);
                assertEquals(source.getBoundingBox().offset(dx, dy, dz), piece.getBoundingBox());
                assertEquals(source.getPos().add(dx, dy, dz), piece.getPos());
                assertEquals(source.getChainLength(), piece.getChainLength());
                assertEquals(source.getFacing(), piece.getFacing());
                assertEquals(source.getGroundLevelDelta(), piece.getGroundLevelDelta());
                var before = source.getJunctions().get(0); var after = piece.getJunctions().get(0);
                assertEquals(before.getSourceX() + dx, after.getSourceX());
                assertEquals(before.getSourceGroundY() + dy, after.getSourceGroundY());
                assertEquals(before.getSourceZ() + dz, after.getSourceZ());
                assertEquals(before.getDeltaY(), after.getDeltaY());
                assertEquals(before.getDestProjection(), after.getDestProjection());
                assertEquals(serialized, source.toNbt(structures));
            }
        });
    }

    @Test void actualChunkSerializerPreservesLogicalSavedBoundsAndLeavesOrdinaryNativeReadsUnchanged() throws Exception {
        withFixture((registries, templates, context) -> {
            var structures = new StructureContext(null, registries, templates);
            var structure = registries.get(RegistryKeys.STRUCTURE).get(StructureKeys.VILLAGE_PLAINS);
            var source = nativeReservedPiece(templates, 12);
            var pos = new ChunkPos(24, 29);
            var original = new StructureStart(structure, pos, 2, new StructurePiecesList(List.of(source)));
            var serialized = original.toNbt(structures, pos);
            var immutableInput = serialized.copy();
            var starts = new NbtCompound(); starts.put("minecraft:village_plains", serialized);
            var data = new NbtCompound(); data.put("starts", starts);
            var logical = context.call(() -> readStarts(structures, data, context.worldSeed())).get(structure);
            assertNotNull(logical);
            assertEquals(serialized, logical.toNbt(structures, pos), "actual logical disk reads must retain complete native piece state");
            assertEquals(2, logical.getReferences());
            assertNull(GenerationContext.current());
            var ordinary = readStarts(structures, data, context.worldSeed()).get(structure);
            assertNotNull(ordinary);
            assertEquals(source.getBoundingBox().getMaxY() - 12, ordinary.getChildren().get(0).getBoundingBox().getMaxY(),
                    "outside logical generation the actual native serializer must retain vanilla decoding");
            assertEquals(immutableInput, serialized, "reading must not mutate saved NBT");
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<Structure, StructureStart> readStarts(StructureContext structures, NbtCompound data, long seed) {
        try {
            var method = ChunkSerializer.class.getDeclaredMethod("readStructureStarts", StructureContext.class, NbtCompound.class, long.class);
            method.setAccessible(true);
            return (Map<Structure, StructureStart>) method.invoke(null, structures, data, seed);
        } catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
    }

    private static PoolStructurePiece nativeReservedPiece(StructureTemplateManager templates, int extraY) {
        var id = new Identifier("minecraft", "village/plains/streets/straight_01");
        assertTrue(templates.getTemplate(id).isPresent(), "the fixture requires an actual vanilla jigsaw template");
        var pool = StructurePoolElement.ofLegacySingle(id.toString()).apply(StructurePool.Projection.RIGID);
        var pos = new BlockPos(369, 63, 480);
        BlockBox bounds = pool.getBoundingBox(templates, pos, BlockRotation.NONE);
        bounds.encompass(new BlockPos(bounds.getMinX(), bounds.getMaxY() + extraY, bounds.getMinZ()));
        var piece = new PoolStructurePiece(templates, pool, pos, 2, BlockRotation.NONE, bounds);
        piece.setChainLength(7); piece.setOrientation(Direction.WEST);
        piece.addJunction(new JigsawJunction(372, 66, 485, -2, StructurePool.Projection.TERRAIN_MATCHING));
        return piece;
    }

    @FunctionalInterface private interface Check {
        void run(DynamicRegistryManager registries, StructureTemplateManager templates, GenerationContext context) throws Exception;
    }

    private void withFixture(Check check) throws Exception {
        WorldgenSampling.registries();
        var pack = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(pack));
             var session = LevelStorage.create(scratch).createSession("reserved-bounds")) {
            var vanilla = DynamicRegistryManager.of(Registries.REGISTRIES);
            var loaded = RegistryLoader.load(resources, vanilla, RegistryLoader.DYNAMIC_REGISTRIES);
            var registries = new DynamicRegistryManager.ImmutableImpl(Stream.concat(vanilla.streamAllRegistries(), loaded.streamAllRegistries()));
            var templates = new StructureTemplateManager(resources, session, Schemas.getFixer(), registries.getWrapperOrThrow(RegistryKeys.BLOCK));
            var sampling = new WorldgenSampling(0x57_2c7_4eL, registries);
            check.run(registries, templates, sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO)));
        }
    }
}
