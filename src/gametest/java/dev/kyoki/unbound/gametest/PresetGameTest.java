package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;
import dev.kyoki.unbound.gameplay.UnboundPresets;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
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
                if(dimension.equals("overworld")) {
                    c.assertTrue(generator.preset().equals(name),name+" persists its actual entry/profile identity");
                    if(name.equals("amplified"))c.assertTrue(generator.settings().matchesKey(ChunkGeneratorSettings.AMPLIFIED),"Amplified selects the native Amplified router");
                    if(name.equals("large_biomes"))c.assertTrue(generator.settings().matchesKey(ChunkGeneratorSettings.LARGE_BIOMES),"LargeBiomes selects its native router");
                }
            }
            // Native collision code obtains these worlds before the logical route hook runs.
            c.assertTrue(holder.getOrEmpty(DimensionOptions.NETHER).isPresent()&&holder.getOrEmpty(DimensionOptions.END).isPresent(),name+" retains native portal destination stems");
        }
        c.complete();
    }
}
