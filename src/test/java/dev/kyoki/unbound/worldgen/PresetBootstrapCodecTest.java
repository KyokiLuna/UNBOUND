package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.registry.RegistryOps;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class PresetBootstrapCodecTest {
    @Test void shippedLobbySettingsAndMarkerBiomeDecodeThroughTheActualNativeCodecs() throws Exception {
        var ops=RegistryOps.of(JsonOps.INSTANCE,WorldgenSampling.registries());
        try(var input=getClass().getResourceAsStream("/data/unbound/worldgen/noise_settings/preset_bootstrap.json")) {
            assertNotNull(input);
            var json=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8));
            var settings=ChunkGeneratorSettings.CODEC.parse(ops,json).getOrThrow(false,message->{throw new AssertionError(message);});
            assertEquals(16,settings.generationShapeConfig().height());
            assertTrue(settings.mobGenerationDisabled());
            assertFalse(settings.hasAquifers());
            assertFalse(settings.oreVeins());
            assertEquals(1.0,settings.noiseRouter().finalDensity().sample(new DensityFunction.UnblendedNoisePos(0,-56,0)));
        }
        try(var input=getClass().getResourceAsStream("/data/unbound/worldgen/biome/preset_bootstrap.json")) {
            assertNotNull(input);
            var biome=Biome.CODEC.parse(ops,JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)))
                    .getOrThrow(false,message->{throw new AssertionError(message);});
            assertNotNull(biome);
        }
    }
}
