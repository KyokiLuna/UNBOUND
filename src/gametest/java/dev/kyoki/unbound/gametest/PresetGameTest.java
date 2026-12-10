package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.gameplay.TravelChunkRequests;
import dev.kyoki.unbound.gameplay.UnboundPresets;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;

/** Exercise the actual datapack-decoded selectable presets, rather than a duplicate JSON model. */
public class PresetGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void presetDefaultsDecode(TestContext c) {
        if(skip(c,"presetDefaultsDecode","single","verify"))return;
        var presets=c.getWorld().getServer().getRegistryManager().get(RegistryKeys.WORLD_PRESET);
        for(String name:List.of("normal","amplified","large_biomes","single_biome_surface","flat","debug_all_block_states")) {
            var preset=presets.get(new Identifier("minecraft",name));
            c.assertTrue(preset!=null,"native preset registry contains "+name);
            var holder=preset.createDimensionsRegistryHolder();
            c.assertTrue(UnboundPresets.isBootstrap(holder.getChunkGenerator()),name+" has a recognized safe primary bootstrap");
            for(String dimension:List.of("overworld","the_nether","the_end")) {
                var key=RegistryKey.of(RegistryKeys.DIMENSION,new Identifier("unbound",dimension));
                var options=holder.getOrEmpty(key).orElseThrow();
                c.assertTrue(options.chunkGenerator() instanceof LogicalChunkGenerator,name+" has a real logical "+dimension);
                var generator=(LogicalChunkGenerator)options.chunkGenerator();
                c.assertTrue(generator.coordinateIdentity() == dev.kyoki.unbound.spatial.CoordinateIdentity.COMPACT_NUMERIC
                        && !generator.pagedSections() && options.dimensionTypeEntry().value().height() == 4064,
                        name+" enrolls fresh compact storage with the tall native window for "+dimension);
                if(dimension.equals("overworld")) {
                    c.assertTrue(generator.preset().equals(name),name+" persists its actual entry/profile identity");
                    c.assertTrue(generator.verticalProfile().extendsAt(java.math.BigInteger.valueOf(2048))
                            == (name.equals("normal") || name.equals("amplified")),name+" uses the specified upper-terrain policy");
                    if(name.equals("normal"))c.assertTrue(generator.settings().matchesKey(ChunkGeneratorSettings.OVERWORLD),"Default retains its native Normal router");
                    if(name.equals("amplified"))c.assertTrue(generator.settings().matchesKey(ChunkGeneratorSettings.AMPLIFIED),"Amplified selects the native Amplified router");
                    if(name.equals("large_biomes"))c.assertTrue(generator.settings().matchesKey(ChunkGeneratorSettings.LARGE_BIOMES),"LargeBiomes selects its native router");
                }
            }
            // Native collision code obtains these worlds before the logical route hook runs.
            c.assertTrue(holder.getOrEmpty(DimensionOptions.NETHER).isPresent()&&holder.getOrEmpty(DimensionOptions.END).isPresent(),name+" retains native portal destination stems");
        }
        c.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void logicalInitialSpawnPrefersOpenSurface(TestContext c) {
        if (skip(c, "logicalInitialSpawnPrefersOpenSurface", "single", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("testgenstartszero"));
        var pos = new ChunkPos(19, -17);
        var roofed = pos.getBlockPos(2, 59, 2);
        var flooded = pos.getBlockPos(6, 59, 2);
        var magma = pos.getBlockPos(10, 59, 2);
        var open = pos.getBlockPos(14, 63, 2);
        var loading = new AtomicReference<CompletableFuture<Chunk>>();
        var selecting = new AtomicReference<CompletableFuture<BlockPos>>();
        var ticket = net.minecraft.server.world.ChunkTicketType.<ChunkPos>create("unbound_test_spawn_safety",
                java.util.Comparator.comparingLong(ChunkPos::toLong));
        run(c, List.of(
                once(() -> {
                    world.getChunkManager().addTicket(ticket, pos, 0, pos);
                    loading.set(TravelChunkRequests.full(world, pos));
                }),
                until(() -> loading.get().isDone()),
                once(() -> {
                    var chunk = loading.get().join();
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        int y = Math.max(100, chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z) + 1);
                        chunk.setBlockState(pos.getBlockPos(x, y, z), Blocks.STONE.getDefaultState(), false);
                    }
                    for (var ground : List.of(roofed, flooded, magma, open)) {
                        int high = chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, ground.getX(), ground.getZ());
                        for (int y = high; y > ground.getY(); y--)
                            chunk.setBlockState(new BlockPos(ground.getX(), y, ground.getZ()), Blocks.AIR.getDefaultState(), false);
                        chunk.setBlockState(ground, Blocks.STONE.getDefaultState(), false);
                    }
                    chunk.setBlockState(roofed.up(11), Blocks.GLASS.getDefaultState(), false);
                    chunk.setBlockState(flooded.up(), Blocks.WATER.getDefaultState(), false);
                    chunk.setBlockState(magma, Blocks.MAGMA_BLOCK.getDefaultState(), false);
                    var preferred = state(world).capture(roofed.getX(), 60, roofed.getZ());
                    selecting.set(UnboundPresets.findSafeSpawn(world, preferred));
                }),
                until(() -> selecting.get().isDone()),
                once(() -> {
                    world.getChunkManager().removeTicket(ticket, pos, 0, pos);
                    var chosen = selecting.get().join();
                    c.assertTrue(chosen.equals(open.up()), "prefer exposed dry Y64 over covered, flooded and hazardous Y60 or higher open ground: " + chosen);
                    var chunk = loading.get().join();
                    c.assertTrue(chunk.getBlockState(roofed.up(11)).isOf(Blocks.GLASS)
                            && chunk.getBlockState(flooded.up()).isOf(Blocks.WATER), "natural spawn search does not clear roofs or fluids");
                })));
    }
}
