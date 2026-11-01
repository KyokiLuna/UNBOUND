package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.assertSame;

import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalMusicDimensionsTest {
    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    @Test void logicalEndAndNetherUseTheNativeMusicBranches() {
        assertSame(World.END, LogicalMusicDimensions.nativeView(key("unbound:the_end")));
        assertSame(World.NETHER, LogicalMusicDimensions.nativeView(key("unbound:the_nether")));
    }

    @Test void nativeAndForeignDimensionsKeepTheirActualIdentity() {
        for (var dimension : java.util.List.of(World.OVERWORLD, World.NETHER, World.END,
                key("unbound:overworld"), key("unbound:testflat"), key("another:the_end"),
                key("another:the_nether"), key("unbound:the_end_extra"))) {
            assertSame(dimension, LogicalMusicDimensions.nativeView(dimension));
        }
    }

    private static RegistryKey<World> key(String id) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier(id));
    }
}
