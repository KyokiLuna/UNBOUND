package dev.kyoki.unbound.worldgen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.client.world.GeneratorOptionsHolder;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryLoader;
import net.minecraft.registry.ServerDynamicRegistryType;
import net.minecraft.resource.DefaultResourcePackBuilder;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

final class PresetEditorFixture {
    private PresetEditorFixture() { }

    static GeneratorOptionsHolder load(Path custom, String name) throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.CHUNK_GENERATOR.containsId(new Identifier("unbound:logical")))
            Registry.register(Registries.CHUNK_GENERATOR, new Identifier("unbound:logical"), LogicalChunkGenerator.CODEC);
        var vanilla = new DefaultResourcePackBuilder().withNamespaces("minecraft").withDefaultPaths().build();
        var root = Path.of("build/resources/main");
        var external = custom.resolve("data/archipelago/worldgen/biome/basalt/shore.json");
        Files.createDirectories(external.getParent());
        Files.copy(root.resolve("data/unbound/worldgen/biome/preset_bootstrap.json"), external);
        var unbound = new DirectoryResourcePack("unbound", root, false);
        var extra = new DirectoryResourcePack("archipelago", custom, false);
        try (var packs = new LifecycledResourceManagerImpl(ResourceType.SERVER_DATA, List.of(vanilla, unbound, extra))) {
            var base = ServerDynamicRegistryType.createCombinedDynamicRegistries();
            var loaded = RegistryLoader.load(packs, base.getCombinedRegistryManager(), RegistryLoader.DYNAMIC_REGISTRIES);
            var combined = base.with(ServerDynamicRegistryType.WORLDGEN, loaded);
            var dimensions = RegistryLoader.load(packs, combined.getCombinedRegistryManager(),
                    RegistryLoader.DIMENSION_REGISTRIES).get(RegistryKeys.DIMENSION);
            var preset = loaded.get(RegistryKeys.WORLD_PRESET).getOrThrow(RegistryKey.of(RegistryKeys.WORLD_PRESET, new Identifier("minecraft", name)));
            return new GeneratorOptionsHolder(null, dimensions, preset.createDimensionsRegistryHolder(), combined, null, null);
        }
    }
}
