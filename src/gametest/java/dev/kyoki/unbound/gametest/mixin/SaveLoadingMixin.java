package dev.kyoki.unbound.gametest.mixin;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.gametest.CompactCoordinateGameTest;
import dev.kyoki.unbound.gametest.GameplayPortalGameTest;
import java.util.List;
import java.util.Arrays;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.server.SaveLoading;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * TEST ONLY. Vanilla's GameTest server builds its world from a fixed flat preset with an empty "existing dimensions"
 * registry, so datapack dimensions never load there (a real server merges them: DimensionOptionsRegistryHolder.toConfig).
 * This adds every datapack-defined {@code unbound:*} / {@code unbound_limbo:*} dimension (overworld, the limbo, the flat test dimension) to the test server's dimension registry so the real
 * dimension JSON, the real chunk generator and the real storage path are what the tests exercise.
 */
@Mixin(SaveLoading.class)
public abstract class SaveLoadingMixin {
    private static final RegistryKey<DimensionOptions> UNBOUND = RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound", "overworld"));
    private static final String COMPACT_PORTAL_FIXTURES = "unbound_compact_portal";

    private static boolean ours(Identifier id) { return id.getNamespace().equals("unbound") || id.getNamespace().equals("unbound_limbo")
            || id.getNamespace().equals("unbound_vanilla_perf"); }

    @ModifyVariable(method = "load", at = @At("HEAD"), argsOnly = true)
    private static <D> SaveLoading.LoadContextSupplier<D> unbound$addDatapackDimension(SaveLoading.LoadContextSupplier<D> original) {
        return context -> {
            SaveLoading.LoadContext<D> loaded = original.get(context);
            Registry<DimensionOptions> datapack = context.dimensionsRegistryManager().get(RegistryKeys.DIMENSION);
            var ours = datapack.getOrEmpty(UNBOUND);
            if (ours.isEmpty()) throw new IllegalStateException("data/unbound/dimension/overworld.json was not loaded by the datapack");
            Registry<DimensionOptions> base = loaded.dimensionsRegistryManager().get(RegistryKeys.DIMENSION);
            SimpleRegistry<DimensionOptions> merged = new SimpleRegistry<>(RegistryKeys.DIMENSION, Lifecycle.experimental());
            for (var key : base.getKeys()) {
                if (key.getValue().getNamespace().equals(COMPACT_PORTAL_FIXTURES)
                        || ours(key.getValue()) && datapack.contains(key)) continue;
                DimensionOptions value = base.get(key);
                if (key.equals(DimensionOptions.OVERWORLD)) {
                    // Production replaces the selectable Flat preset. The accepted GameTest primary
                    // remains vanilla's fixed native flat generator; individual test worlds stay datapack-defined.
                    var registries = context.worldGenRegistryManager();
                    var flat = net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig.getDefaultConfig(
                            registries.getWrapperOrThrow(RegistryKeys.BIOME), registries.getWrapperOrThrow(RegistryKeys.STRUCTURE_SET),
                            registries.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE));
                    value = new DimensionOptions(value.dimensionTypeEntry(), new net.minecraft.world.gen.chunk.FlatChunkGenerator(flat));
                }
                merged.add(key, value, base.getEntryLifecycle(base.get(key)));
            }
            boolean compactPortals = GameplayPortalGameTest.useCompactPortalWorlds();
            for (var key : datapack.getKeys()) {
                var id = key.getValue();
                if (!ours(id) || merged.contains(key)) continue;
                var value = datapack.get(key);
                if (compactPortals && id.getNamespace().equals("unbound")
                        && (id.getPath().equals("overworld") || id.getPath().equals("the_nether"))) {
                    var fixtureId = new Identifier(COMPACT_PORTAL_FIXTURES, id.getPath());
                    var fixture = RegistryKey.of(RegistryKeys.DIMENSION, fixtureId);
                    value = datapack.getOrEmpty(fixture).orElseThrow(() ->
                            new IllegalStateException("Missing compact portal test dimension " + fixtureId));
                }
                merged.add(key, value, Lifecycle.stable());
            }
            String only = System.getProperty("unbound.test.only", "");
            if (only.isBlank() || Arrays.asList(only.split(",")).contains(CompactCoordinateGameTest.FRESH_PRESET_TEST)) {
                var normal = context.worldGenRegistryManager().get(RegistryKeys.WORLD_PRESET).get(new Identifier("minecraft", "normal"));
                var tall = normal.createDimensionsRegistryHolder().getOrEmpty(UNBOUND).orElseThrow();
                var fixture = RegistryKey.of(RegistryKeys.DIMENSION, new Identifier("unbound", "d35_compact_tall"));
                merged.add(fixture, tall, Lifecycle.stable());
            }
            return new SaveLoading.LoadContext<>(loaded.extraData(), new DynamicRegistryManager.ImmutableImpl(List.of(merged.freeze())).toImmutable());
        };
    }
}
