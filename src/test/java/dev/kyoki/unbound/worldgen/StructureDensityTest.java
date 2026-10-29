package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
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
                int[] origin = count(sampling, BigInteger.ZERO, set, placement, salt, frequency, templates, registries);
                int[] distant = count(sampling, farTile, set, placement, salt, frequency, templates, registries);
                System.out.println("P4.5 " + key.getValue() + " 1048576 chunks/population: origin candidates/eligible="
                        + origin[0] + "/" + origin[1] + ", far=" + distant[0] + "/" + distant[1]);
                assertTrue(origin[1] > 0, "no actual eligible " + key.getValue() + " at origin");
                double ratio = (double)distant[1] / origin[1];
                assertTrue(ratio >= .85 && ratio <= 1.15, key.getValue() + " eligible far/near ratio=" + ratio);
            }
        }
    }

    private static int[] count(WorldgenSampling sampling, BigInteger centreTile, StructureSet set,
                               RandomSpreadStructurePlacement placement, int salt, float frequency,
                               StructureTemplateManager templates, DynamicRegistryManager registries) {
        int candidates = 0, eligible = 0;
        java.util.Random positions = new java.util.Random(0x5a_4e1eL);
        for (int chartX = -4; chartX < 4; chartX++) for (int chartZ = -4; chartZ < 4; chartZ++) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(centreTile.add(BigInteger.valueOf(chartX)),
                    centreTile.negate().add(BigInteger.valueOf(chartZ))));
            var noise = sampling.logical.noise(context);
            int baseX = positions.nextInt(WorldgenSampling.TILE / 16 - 128);
            int baseZ = positions.nextInt(WorldgenSampling.TILE / 16 - 128);
            for (int x = baseX; x < baseX + 128; x++) for (int z = baseZ; z < baseZ + 128; z++) {
                if (!LogicalStructures.shouldGenerate(context, placement, sampling.seed, salt, frequency, x, z)) continue;
                candidates++;
                ChunkPos chunk = new ChunkPos(x, z);
                boolean present = context.call(() -> {
                    for (StructureSet.WeightedEntry entry : set.structures()) {
                        Structure structure = entry.structure().value();
                        var input = new Structure.Context(registries, sampling.logical, sampling.biomes, noise, templates,
                                sampling.seed, chunk, WorldgenSampling.HEIGHT, structure.getValidBiomes()::contains);
                        if (structure.getValidStructurePosition(input).isPresent()) return true;
                    }
                    return false;
                });
                if (present) eligible++;
                if (candidates % 256 == 0) System.out.println("Structure density progress: " + candidates + " actual candidates, " + eligible + " eligible");
            }
        }
        return new int[]{candidates, eligible};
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
