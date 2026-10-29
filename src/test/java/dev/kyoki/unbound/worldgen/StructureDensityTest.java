package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.kyoki.unbound.spatial.GenerationStructureCell;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.datafixer.Schemas;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagGroupLoader;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.registry.tag.TagManagerLoader;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.structure.StructureSet;
import net.minecraft.structure.StructureSetKeys;
import net.minecraft.structure.StructureTemplateManager;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacement;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.level.storage.LevelStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** P4.5: candidate placement AND actual vanilla structure biome/terrain/template eligibility. */
class StructureDensityTest {
    @TempDir Path scratch;

    @Test @Timeout(value = 20, unit = TimeUnit.MINUTES)
    void eligibleVanillaStructuresAtFarCoordinatesStayWithinFifteenPercentOfOrigin() throws Exception {
        WorldgenSampling.registries(); // Bootstrap before vanilla's resource-pack and data-fixer static initializers.
        var pack = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        try (var resources = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(pack));
             var session = LevelStorage.create(scratch).createSession("density")) {
            var vanillaRegistries = DynamicRegistryManager.of(Registries.REGISTRIES);
            var loaded = RegistryLoader.load(resources, vanillaRegistries, RegistryLoader.DYNAMIC_REGISTRIES);
            var registries = new DynamicRegistryManager.ImmutableImpl(Stream.concat(vanillaRegistries.streamAllRegistries(), loaded.streamAllRegistries()));
            registries.streamAllRegistries().forEach(entry -> loadTags(entry, resources));
            assertFalse(registries.get(RegistryKeys.BIOME).streamTags().findAny().isEmpty(), "real vanilla biome tags were not loaded");
            var templates = new StructureTemplateManager(resources, session, Schemas.getFixer(), registries.getWrapperOrThrow(RegistryKeys.BLOCK));
            assertTrue(templates.getTemplate(new net.minecraft.util.Identifier("minecraft", "village/plains/town_centers/plains_fountain_01")).isPresent(),
                    "real village NBT templates are missing; an empty template manager is not structure evidence");
            var sampling = new WorldgenSampling(0x57_2c7_4eL, registries);
            BigInteger farTile = BigInteger.TEN.pow(12).divide(BigInteger.valueOf(WorldgenSampling.TILE));
            var sets = registries.getWrapperOrThrow(RegistryKeys.STRUCTURE_SET);
            var keys = List.of(StructureSetKeys.VILLAGES, StructureSetKeys.DESERT_PYRAMIDS,
                    StructureSetKeys.JUNGLE_TEMPLES, StructureSetKeys.MINESHAFTS);
            for (var key : keys) {
                StructureSet set = sets.getOrThrow(key).value();
                assertInstanceOf(RandomSpreadStructurePlacement.class, set.placement());
                var placement = (RandomSpreadStructurePlacement)set.placement();
                JsonObject metadata = StructurePlacement.TYPE_CODEC.encodeStart(JsonOps.INSTANCE, placement).result().orElseThrow().getAsJsonObject();
                int salt = metadata.get("salt").getAsInt();
                float frequency = metadata.has("frequency") ? metadata.get("frequency").getAsFloat() : 1;
                boolean temple = key.equals(StructureSetKeys.DESERT_PYRAMIDS) || key.equals(StructureSetKeys.JUNGLE_TEMPLES);
                // Fixed before measurement: 131072 complete cells/population for rare temples, >=1M chunks otherwise.
                int columns = temple ? 32 : (128 + placement.getSpacing() - 1) / placement.getSpacing();
                int rows = temple ? 64 : columns;
                SurfaceBiomePruning pruning = temple ? new SurfaceBiomePruning(sampling,
                        biome -> set.structures().stream().anyMatch(entry -> entry.structure().value().getValidBiomes().contains(biome))) : null;
                Counts origin = count(sampling, BigInteger.ZERO, set, placement, salt, frequency, columns, rows, pruning, templates, registries);
                Counts distant = count(sampling, farTile, set, placement, salt, frequency, columns, rows, pruning, templates, registries);
                System.out.println("P4.5 " + key.getValue() + " fixed complete-cell coverage: origin=" + origin + ", far=" + distant);
                assertEquals(origin.chunks(), distant.chunks());
                assertTrue(origin.eligible() > 0, "no actual eligible " + key.getValue() + " at origin");
                double ratio = ((double)distant.eligible() / distant.chunks()) / ((double)origin.eligible() / origin.chunks());
                assertTrue(ratio >= .85 && ratio <= 1.15, key.getValue() + " eligible far/near ratio=" + ratio);
            }
        }
    }

    private record Counts(long cells, long chunks, int candidates, int eligible, int biomeRejected) { }

    private static Counts count(WorldgenSampling sampling, BigInteger centreTile, StructureSet set,
                               RandomSpreadStructurePlacement placement, int salt, float frequency,
                               int columns, int rows, SurfaceBiomePruning pruning,
                               StructureTemplateManager templates, DynamicRegistryManager registries) {
        int candidates = 0, eligible = 0, biomeRejected = 0;
        long cells = 0;
        java.util.Random positions = new java.util.Random(0x5a_4e1eL);
        for (int chartX = -4; chartX < 4; chartX++) for (int chartZ = -4; chartZ < 4; chartZ++) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(centreTile.add(BigInteger.valueOf(chartX)),
                    centreTile.negate().add(BigInteger.valueOf(chartZ))));
            var noise = sampling.logical.noise(context);
            int spacing = placement.getSpacing();
            int baseX = positions.nextInt(WorldgenSampling.TILE / 16 - (columns + 1) * spacing);
            int baseZ = positions.nextInt(WorldgenSampling.TILE / 16 - (rows + 1) * spacing);
            var first = GenerationStructureCell.containing(context.frame().origin(), baseX, baseZ, spacing);
            int firstX = first.physicalBlockX() / 16, firstZ = first.physicalBlockZ() / 16;
            for (int column = 0; column < columns; column++) for (int row = 0; row < rows; row++) {
                int x = firstX + column * spacing, z = firstZ + row * spacing;
                cells++;
                ChunkPos chunk = LogicalStructures.start(context, sampling.seed, placement, x, z, salt);
                assertTrue(chunk.x >= x && chunk.x < x + spacing && chunk.z >= z && chunk.z < z + spacing);
                if (!LogicalStructures.shouldGenerate(context, placement, sampling.seed, salt, frequency, chunk.x, chunk.z)) continue;
                candidates++;
                if (pruning != null && !pruning.mayContain(context, noise, chunk)) { biomeRejected++; continue; }
                boolean present = context.call(() -> {
                    for (StructureSet.WeightedEntry entry : set.structures()) {
                        Structure structure = entry.structure().value();
                        if (structure.createStructureStart(registries, sampling.logical, sampling.biomes, noise, templates,
                                sampling.seed, chunk, 0, WorldgenSampling.HEIGHT, structure.getValidBiomes()::contains).hasChildren()) return true;
                    }
                    return false;
                });
                if (present) eligible++;
                if (candidates % 256 == 0) System.out.println("Structure density progress: " + candidates + " actual candidates, " + eligible + " eligible");
            }
            System.out.println("Structure density fixed-coverage progress: " + cells + " cells, " + candidates + " candidates, "
                    + biomeRejected + " impossible-biome rejects, " + eligible + " actual nonempty starts");
        }
        return new Counts(cells, cells * placement.getSpacing() * placement.getSpacing(), candidates, eligible, biomeRejected);
    }

    private static <T> void loadTags(DynamicRegistryManager.Entry<T> entry, net.minecraft.resource.ResourceManager resources) {
        var registry = entry.value();
        var loader = new TagGroupLoader<RegistryEntry<T>>(id -> registry.getEntry(net.minecraft.registry.RegistryKey.of(entry.key(), id)),
                TagManagerLoader.getPath(entry.key()));
        Map<TagKey<T>, List<RegistryEntry<T>>> tags = loader.load(resources).entrySet().stream().collect(Collectors.toMap(
                tag -> TagKey.of(entry.key(), tag.getKey()), tag -> List.copyOf(tag.getValue())));
        registry.populateTags(tags);
    }
}
