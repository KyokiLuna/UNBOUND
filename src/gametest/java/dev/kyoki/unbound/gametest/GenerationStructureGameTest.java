package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.StructureMetadata;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.structure.MineshaftStructure;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** A private biome guarantees a real 21x21 temple spanning four native chunks without changing other test worlds. */
public final class GenerationStructureGameTest implements FabricGameTest {
    private static final String STRUCTURE = "unbound:geometry_fixture_temple";
    record Fixture(int x, int z) { }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNativeMetadataPrefix(TestContext c) {
        if (skip(c, "genNativeMetadataPrefix", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("testgenstructurea"));
        run(c, List.of(once(() -> {
            calm(world.getServer());
            Fixture fixture = selectFixture(c, world);
            MetadataOracle oracle = metadataOracle(c, world);
            int changed = 0;
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) {
                int cx = fixture.x() + x, cz = fixture.z() + z;
                var prefix = oracle.prefix(cx, cz); var full = oracle.full(cx, cz);
                var owners = new HashSet<Long>(prefix.keySet()); owners.addAll(full.keySet());
                for (long owner : owners) {
                    ChunkPos position = new ChunkPos(owner);
                    ProtoChunk expected = oracle.source().structures(position.x, position.z);
                    ProtoChunk actual = oracle.source().structures(position.x, position.z);
                    oracle.apply(full.get(owner), expected); oracle.apply(prefix.get(owner), actual);
                    c.assertTrue(startNbt(expected, world).equals(startNbt(actual, world)),
                            "actual native prefix/full piece NBT for temple decoration owner " + cx + "," + cz + " start " + position);
                }
                changed += prefix.size();
            }
            c.assertTrue(changed > 0, "the native temple oracle must exercise real persisted piece mutations");
        })));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genNativeMineshaftMetadataOwners(TestContext c) {
        if (skip(c, "genNativeMineshaftMetadataOwners", "single", "verify")) return;
        ServerWorld world = GenerationGameTest.world(c, GenerationGameTest.key("perf_normal"));
        run(c, List.of(once(() -> {
            calm(world.getServer());
            c.assertTrue(world.getSeed() == 0, "problematic cold target4480,4224 uses the matched seed0 fixture");
            MetadataOracle oracle = metadataOracle(c, world);
            StructureContext registries = StructureContext.from(world);
            ProtoChunk header = null; StructureStart selected = null;
            List<BlockBox> selectedBoxes = null;
            for (int z = 4223; z <= 4225 && selected == null; z++) for (int x = 4479; x <= 4481 && selected == null; x++) {
                ProtoChunk candidate = oracle.source().structures(x, z);
                for (var start : candidate.getStructureStarts().values()) {
                    if (!start.hasChildren() || start.getStructure().getClass() != MineshaftStructure.class) continue;
                    List<BlockBox> boxes = metadataBoxes(start, registries);
                    if (!boxes.isEmpty()) { header = candidate; selected = start; selectedBoxes = boxes; break; }
                }
            }
            c.assertTrue(selected != null, "the retained seed0 target must contain a real unplaced spider corridor");
            ChunkPos start = header.getPos();
            var allOwners = metadataOwners(start, List.of(selected.getBoundingBox()));
            var optimizedOwners = metadataOwners(start, selectedBoxes);
            c.assertTrue(allOwners.size() > optimizedOwners.size() && !optimizedOwners.isEmpty(),
                    "actual mineshaft fixture must exercise omitted inert owners and selected mutable owners");
            ProtoChunk expected = oracle.source().structures(start.x, start.z);
            ProtoChunk actual = oracle.source().structures(start.x, start.z);
            NbtCompound original = selected.toNbt(registries, start);
            for (ChunkPos owner : allOwners) oracle.apply(oracle.full(owner.x, owner.z).get(start.toLong()), expected);
            for (ChunkPos owner : optimizedOwners) oracle.apply(oracle.prefix(owner.x, owner.z).get(start.toLong()), actual);
            NbtCompound expectedNbt = expected.getStructureStart(selected.getStructure()).toNbt(registries, start);
            NbtCompound actualNbt = actual.getStructureStart(selected.getStructure()).toNbt(registries, start);
            c.assertTrue(expectedNbt.equals(actualNbt), "actual native full-bbox/full-feature metadata equals selected-owner native prefixes at " + start);
            c.assertTrue(!original.equals(expectedNbt), "the oracle must exercise actual native hps mutation, not only immutable pieces");
            dev.kyoki.unbound.Unbound.LOGGER.info("P5 metadata mineshaft {} native full owners={} selected={} exact piece NBT agrees",
                    start, allOwners.size(), optimizedOwners.size());
        })));
    }

    private record MetadataOracle(ServerWorld world, Object isolation, GenerationRawSource source,
                                  Method prefixMethod, Method fullMethod, Method recipeMetadata) {
        @SuppressWarnings("unchecked") Map<Long, StructureMetadata.Patch> prefix(int x, int z) {
            return source.context().withPhysicalY(() -> source.context().call(() ->
                    (Map<Long, StructureMetadata.Patch>)invoke(prefixMethod, isolation, x, z)));
        }
        @SuppressWarnings("unchecked") Map<Long, StructureMetadata.Patch> full(int x, int z) {
            return source.context().withPhysicalY(() -> source.context().call(() ->
                    (Map<Long, StructureMetadata.Patch>)invoke(recipeMetadata, invoke(fullMethod, isolation, x, z))));
        }
        void apply(StructureMetadata.Patch patch, ProtoChunk target) {
            if (patch != null) source.context().withPhysicalY(() -> source.context().call(() -> {
                StructureMetadata.apply(patch, target, StructureContext.from(world)); return null;
            }));
        }
    }

    private static MetadataOracle metadataOracle(TestContext c, ServerWorld world) {
        try {
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            Class<?> type = Class.forName("dev.kyoki.unbound.worldgen.FeatureIsolation");
            var constructor = type.getDeclaredConstructor(LogicalChunkGenerator.class, ServerWorld.class,
                    dev.kyoki.unbound.worldgen.GenerationContext.class);
            constructor.setAccessible(true);
            Object isolation = constructor.newInstance(generator, world, generator.context());
            var supported = type.getDeclaredField("metadataPrefix"); supported.setAccessible(true);
            c.assertTrue(supported.getBoolean(isolation), "native fixture must exercise the proven prefix, never its full fallback");
            var source = type.getDeclaredField("source"); source.setAccessible(true);
            var prefix = type.getDeclaredMethod("buildMetadata", int.class, int.class); prefix.setAccessible(true);
            var full = type.getDeclaredMethod("buildRecipe", int.class, int.class); full.setAccessible(true);
            var metadata = Class.forName("dev.kyoki.unbound.worldgen.FeatureIsolation$Recipe").getDeclaredMethod("metadata");
            metadata.setAccessible(true);
            return new MetadataOracle(world, isolation, (GenerationRawSource)source.get(isolation), prefix, full, metadata);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Native metadata oracle setup", failure); }
    }

    private static Object invoke(Method method, Object target, Object... arguments) {
        try { return method.invoke(target, arguments); }
        catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IllegalStateException("Native metadata oracle", failure.getCause());
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Native metadata oracle", failure); }
    }

    @SuppressWarnings("unchecked")
    private static List<BlockBox> metadataBoxes(StructureStart start, StructureContext registries) {
        try {
            var method = Class.forName("dev.kyoki.unbound.worldgen.NativeStructureMetadataOwners")
                    .getDeclaredMethod("boxes", StructureStart.class, boolean.class, StructureContext.class);
            method.setAccessible(true);
            return (List<BlockBox>)invoke(method, null, start, true, registries);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Native metadata owner oracle", failure); }
    }

    private static TreeSet<ChunkPos> metadataOwners(ChunkPos start, List<BlockBox> boxes) {
        var owners = new TreeSet<ChunkPos>(java.util.Comparator.comparingInt((ChunkPos pos) -> pos.z).thenComparingInt(pos -> pos.x));
        for (BlockBox box : boxes) for (int z = Math.max(start.z - 8, Math.floorDiv(box.getMinZ(), 16));
                z <= Math.min(start.z + 8, Math.floorDiv(box.getMaxZ(), 16)); z++)
            for (int x = Math.max(start.x - 8, Math.floorDiv(box.getMinX(), 16));
                    x <= Math.min(start.x + 8, Math.floorDiv(box.getMaxX(), 16)); x++) owners.add(new ChunkPos(x, z));
        return owners;
    }

    private static NbtCompound startNbt(ProtoChunk chunk, ServerWorld world) {
        var result = new NbtCompound(); var registry = world.getRegistryManager().get(RegistryKeys.STRUCTURE);
        chunk.getStructureStarts().forEach((structure, start) -> result.put(registry.getId(structure).toString(),
                start.toNbt(StructureContext.from(world), chunk.getPos())));
        return result;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genStraddlingStructure(TestContext c) {
        if (skip(c, "genStraddlingStructure", "single", "verify")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testgenstructurea"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testgenstructureb"));
        NbtCompound[] reference = new NbtCompound[4];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> { calm(a.getServer()); move[0] = engine(b).request(b, 1, -1, 0); }));
        steps.add(until(() -> move[0].isDone()));
        steps.add(once(() -> {
            c.assertTrue(move[0].join().ok(), "structure fixture frame transaction: " + move[0].join().message());
            // Placement is exact at these cell anchors, but native BasicTempleStructure still rejects ocean terrain.
            // Select from at most16 fixed anchors using real native STRUCTURE_STARTS before asking for any FULL chunks.
            Fixture fixture = selectFixture(c, a);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) GenerationGameTest.generated(a, fixture.x() + x, fixture.z() + z);
            for (int z = 1; z >= 0; z--) for (int x = 1; x >= 0; x--)
                GenerationGameTest.generated(b, fixture.x() + x - FrameConstants.SECTOR_CHUNKS, fixture.z() + z + FrameConstants.SECTOR_CHUNKS);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) reference[z * 2 + x] = GenerationGameTest.generated(a, fixture.x() + x, fixture.z() + z);
            assertCompletedTemple(c, reference[0]);
            for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++)
                GenerationGameTest.compare(c, reference[z * 2 + x], GenerationGameTest.generated(b,
                        fixture.x() + x - FrameConstants.SECTOR_CHUNKS, fixture.z() + z + FrameConstants.SECTOR_CHUNKS), "straddling temple chunk " + x + "," + z);
            assertCompletedTemple(c, GenerationGameTest.generated(b, fixture.x() - FrameConstants.SECTOR_CHUNKS, fixture.z() + FrameConstants.SECTOR_CHUNKS));
        }));
        run(c, steps);
    }

    static Fixture selectFixture(TestContext c, ServerWorld world) {
        c.assertTrue(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator, "structure fixture needs the production generator");
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var structure = world.getRegistryManager().get(RegistryKeys.STRUCTURE).get(new Identifier(STRUCTURE));
        c.assertTrue(structure != null, "fixture structure must be registered");
        var source = new GenerationRawSource(generator, world, generator.context());
        int[] cells = {0, 1, -1, 2};
        int searched = 0;
        for (int z : cells) for (int x : cells) {
            int cx = x * 32, cz = z * 32;
            var header = source.structures(cx, cz);
            var start = header.getStructureStart(structure);
            searched++;
            var shape = generator.settings().value().generationShapeConfig();
            var view = HeightLimitView.create(shape.minimumY(), shape.height());
            int minimumGround = source.context().call(() -> {
                int minimum = Integer.MAX_VALUE;
                for (int dz : new int[]{0, 21}) for (int dx : new int[]{0, 21})
                    minimum = Math.min(minimum, generator.getHeightInGround(cx * 16 + dx, cz * 16 + dz,
                            Heightmap.Type.WORLD_SURFACE_WG, view, world.getChunkManager().getNoiseConfig()));
                return minimum;
            });
            dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 temple fixture anchor {},{} native ground={} sea={} valid={}",
                    cx, cz, minimumGround, generator.getSeaLevel(), start != null && start.hasChildren());
            if (start != null && start.hasChildren()) {
                dev.kyoki.unbound.Unbound.LOGGER.info("P4.7 temple fixture selected {},{} after {} native candidates; header={}",
                        cx, cz, searched, start.toNbt(StructureContext.from(world), header.getPos()));
                return new Fixture(cx, cz);
            }
        }
        throw new IllegalStateException("No native terrain-valid temple in16 fixed placement cells; see ground/sea diagnostics");
    }

    private static void assertCompletedTemple(TestContext c, NbtCompound chunk) {
        NbtCompound start = chunk.getCompound("structures").getCompound("starts").getCompound(STRUCTURE);
        c.assertTrue(start.getString("id").equals(STRUCTURE), "fixture must produce its real native structure start");
        var children = start.getList("Children", NbtElement.COMPOUND_TYPE);
        c.assertTrue(children.size() == 1, "fixture temple has one real native piece");
        NbtCompound piece = children.getCompound(0);
        int[] bounds = piece.getIntArray("BB");
        c.assertTrue(bounds.length == 6 && bounds[3] >= 16 && bounds[5] >= 16, "real temple must cross both native chunk boundaries");
        c.assertTrue(piece.getInt("HPos") >= 0, "completed structure must persist initialized terrain height");
        for (int chest = 0; chest < 4; chest++)
            c.assertTrue(piece.getBoolean("hasPlacedChest" + chest), "completed structure must persist chest flag " + chest);
        c.assertTrue(chunk.getList("block_entities", NbtElement.COMPOUND_TYPE).size() >= 4,
                "start chunk must retain the four actual generated temple chests");
    }
}
