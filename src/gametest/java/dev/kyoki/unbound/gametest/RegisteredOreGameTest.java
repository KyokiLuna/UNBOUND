package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.feature.PlacedFeature;

/** A mod-style Fabric biome addition backed by ordinary configured and placed feature datapack data. */
public class RegisteredOreGameTest implements FabricGameTest, ModInitializer {
    private static final RegistryKey<PlacedFeature> ASSIGNED = feature("extension_test_ore");
    private static final RegistryKey<PlacedFeature> UNASSIGNED = feature("unassigned_test_ore");
    private static final int SOURCE_HEIGHT = 384;
    // At this frame's -2048 origin the registered native Y0 maps to physical Y128, far below the native band.
    private static final int LAYER = 128;

    private static RegistryKey<PlacedFeature> feature(String name) {
        return RegistryKey.of(RegistryKeys.PLACED_FEATURE, new Identifier("unbound_test", name));
    }

    @Override
    public void onInitialize() {
        // A focused native-vanilla benchmark also uses the GameTest launcher. Keep its
        // biome registry stock unless this actual datapack regression is selected.
        String only = System.getProperty("unbound.test.only", "");
        if (!only.isBlank() && java.util.Arrays.stream(only.split(","))
                .noneMatch(name -> name.strip().equalsIgnoreCase("genRegisteredExtensionOreFull"))) return;
        BiomeModifications.addFeature(BiomeSelectors.includeByKey(BiomeKeys.LUSH_CAVES),
                GenerationStep.Feature.UNDERGROUND_ORES, ASSIGNED);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genRegisteredExtensionOreFull(TestContext c) {
        if (skip(c, "genRegisteredExtensionOreFull", "single", "verify")) return;
        ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("testregisteredorea"));
        ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("testregisteredoreb"));
        var placed = a.getRegistryManager().get(RegistryKeys.PLACED_FEATURE);
        var biomes = a.getRegistryManager().get(RegistryKeys.BIOME);
        var assigned = placed.entryOf(ASSIGNED).value();
        var unassigned = placed.entryOf(UNASSIGNED).value();
        var lush = biomes.entryOf(BiomeKeys.LUSH_CAVES).value().getGenerationSettings();
        c.assertTrue(lush.isFeatureAllowed(assigned) && !lush.isFeatureAllowed(unassigned)
                        && !biomes.entryOf(BiomeKeys.DEEP_DARK).value().getGenerationSettings().isFeatureAllowed(assigned),
                "ordinary registries loaded both datapack features, with Fabric attaching only one to lush caves");
        var generator = (LogicalChunkGenerator)a.getChunkManager().getChunkGenerator();
        FrameState first = FrameState.zero(state(a).space()).moved(ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ONE.negate());
        FrameState second = FrameState.zero(state(b).space()).moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ONE.negate());
        ChunkPos admitted = solidColumn(generator, first, true, null);
        ChunkPos translated = new ChunkPos(admitted.x - FrameConstants.SECTOR_CHUNKS, admitted.z + FrameConstants.SECTOR_CHUNKS);
        ChunkPos excluded = solidColumn(generator, first, false, admitted);
        CompletableFuture<RebaseEngine.Result>[] moves = new CompletableFuture[2];
        var absent = new ArrayList<CompletableFuture<?>>();
        run(c, List.of(
                once(() -> {
                    calm(a.getServer());
                    moves[0] = engine(a).requestUnoccupied(a, first);
                    moves[1] = engine(b).requestUnoccupied(b, second);
                }),
                until(() -> moves[0].isDone() && moves[1].isDone()),
                once(() -> {
                    c.assertTrue(moves[0].join().ok() && moves[1].join().ok()
                                    && state(a).equals(first) && state(b).equals(second),
                            "both independent underground projection frames were committed");
                    for (int i = 0; i < 3; i++) {
                        ServerWorld world = i == 1 ? b : a;
                        ChunkPos target = i == 0 ? admitted : i == 1 ? translated : excluded;
                        c.assertTrue(world.getChunkManager().getWorldChunk(target.x, target.z) == null,
                                "fresh ore target is not resident: " + target);
                        absent.add(world.getChunkManager().threadedAnvilChunkStorage.getNbt(target)
                                .thenAccept(stored -> {
                                    if (stored.isPresent()) throw new IllegalStateException("Ore target is already saved: " + target);
                                }));
                    }
                }),
                until(() -> absent.stream().allMatch(CompletableFuture::isDone)),
                once(() -> {
                    absent.forEach(CompletableFuture::join);
                    var expected = oreLocations(c, first, full(c, a, admitted));
                    var relocated = oreLocations(c, second, full(c, b, translated));
                    var plan = generator.extensionPlacements().orElseThrow();
                    var other = (LogicalChunkGenerator)b.getChunkManager().getChunkGenerator();
                    c.assertTrue(plan.equals(other.extensionPlacements().orElseThrow()),
                            "independent legacy worlds selected different extension recipes");
                    var additions = plan.stream().filter(placement -> placement.key()
                            .map(id -> id.getNamespace().equals("unbound_test")).orElse(false)).toList();
                    c.assertTrue(additions.equals(List.of(new LogicalChunkGenerator.ExtensionPlacement(
                                    GenerationStep.Feature.UNDERGROUND_ORES.ordinal(), java.util.Optional.of(ASSIGNED.getValue()), true))),
                            "legacy biome union must admit only the attached ore, found " + additions);
                    c.assertTrue(expected.stream().anyMatch(p -> p.getY() == LAYER),
                            "the biome-linked datapack ore reaches the selected native Y0 projection");
                    c.assertTrue(expected.equals(relocated), "independently generated ore positions match across the horizontal frame shift");
                    dev.kyoki.unbound.worldgen.OreSnapshot.scattered(expected);
                    var control = full(c, a, excluded);
                    int hosts = 0;
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        var at = new BlockPos(excluded.getStartX() + x, LAYER, excluded.getStartZ() + z);
                        var block = control.getBlockState(at);
                        c.assertTrue(control.getBiomeForNoiseGen(at.getX() >> 2, LAYER >> 2, at.getZ() >> 2).matchesKey(BiomeKeys.DEEP_DARK)
                                        && !block.isOf(Blocks.NETHER_QUARTZ_ORE),
                                "the same native height excludes the ore from a biome without its placement");
                        if (block.isOf(Blocks.DEEPSLATE) || block.isOf(Blocks.TUFF)) hosts++;
                    }
                    c.assertTrue(hosts > 32, "the excluded biome had plenty of eligible host rock");
                    oreLocations(c, first, control);
                    System.out.println("UNBOUND_REGISTERED_EXTENSION_ORE_FULL: ore=" + expected.size()
                            + " excludedHosts=" + hosts + " target=" + admitted + " translated=" + translated + " excluded=" + excluded);
                })));
    }

    private static WorldChunk full(TestContext c, ServerWorld world, ChunkPos target) {
        var probe = NativeGenerationProbe.begin(world, target.x, target.z);
        WorldChunk chunk;
        try {
            chunk = world.getChunk(target.x, target.z);
        } finally {
            NativeGenerationProbe.end(probe);
        }
        c.assertTrue(probe.targetNoise.get() > 0 && chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                "the absent target actually executed native NOISE and reached lit FULL: " + target);
        return chunk;
    }

    private static List<BlockPos> oreLocations(TestContext c, FrameState frame, WorldChunk chunk) {
        var result = new ArrayList<BlockPos>();
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ();
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var blocks = chunk.getSection(section);
            c.assertTrue(!blocks.hasAny(state -> state.isOf(Blocks.GILDED_BLACKSTONE) || state.isOf(Blocks.NETHER_GOLD_ORE)),
                    "neither an unmatched host target nor an unattached registry entry generated");
            if (!blocks.hasAny(state -> state.isOf(Blocks.NETHER_QUARTZ_ORE))) continue;
            for (int dy = 0; dy < 16; dy++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (!blocks.getBlockState(x, dy, z).isOf(Blocks.NETHER_QUARTZ_ORE)) continue;
                int y = chunk.getBottomY() + section * 16 + dy;
                c.assertTrue(frame.originYBlocks().add(ExactInteger.of(y)).mod(ExactInteger.of(SOURCE_HEIGHT)).signum() == 0,
                        "size-one scattered ore obeys the translated single-Y placement");
                if (x > 0 && z > 0 && x < 15 && z < 15 && y > chunk.getBottomY() && y + 1 < chunk.getTopY()) {
                    BlockPos at = new BlockPos(x0 + x, y, z0 + z);
                    for (Direction side : Direction.values())
                        c.assertTrue(!chunk.getBlockState(at.offset(side)).isAir(),
                                "the registered air-exposure rule rejects exposed ore");
                }
                result.add(new BlockPos(x, y, z));
            }
        }
        return result;
    }

    /** Select terrain rich in a single biome at the tested Y without generating or loading candidates. */
    private static ChunkPos solidColumn(LogicalChunkGenerator generator, FrameState frame, boolean admitted, ChunkPos awayFrom) {
        for (int z = 21; z < 88; z++) candidate: for (int x = 21; x < 88; x++) {
            if (awayFrom != null && Math.max(Math.abs(x - awayFrom.x), Math.abs(z - awayFrom.z)) < 24) continue;
            var field = generator.verticalTerrain().map(frame.origin(), frame.verticalOrigin(), x * 16, LAYER, z * 16);
            for (int dz = 0; dz <= 16; dz += 8) for (int dx = 0; dx <= 16; dx += 8) {
                var sample = field.sample(dx, 0, dz);
                if (sample.undergroundDensity() < 0.16
                        || (admitted ? sample.material() < 0.28 : Math.abs(sample.material()) > 0.20)) continue candidate;
            }
            return new ChunkPos(x, z);
        }
        throw new IllegalStateException("No suitable " + (admitted ? "admitted" : "excluded") + " buried ore host in the fixture search window");
    }
}
