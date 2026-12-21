package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalJoinScreenTest {
    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    @Test void bothTravelLegsKeepTicking() {
        assertTrue(LogicalJoinScreen.appliesTo(key("unbound:overworld")));
        assertTrue(LogicalJoinScreen.appliesTo(key("unbound_limbo:limbo")));
        assertFalse(new LogicalJoinScreen(true).shouldPause());
    }

    @Test void otherWorldsAndManualPauseRetainVanillaBehavior() {
        assertFalse(LogicalJoinScreen.appliesTo(World.OVERWORLD));
        assertFalse(LogicalJoinScreen.appliesTo(World.END));
        assertFalse(LogicalJoinScreen.appliesTo(key("another:limbo")));
        assertFalse(LogicalJoinScreen.appliesTo(key("unbound_limbo:other")));
        assertTrue(new ProgressScreen(true).shouldPause());
        assertTrue(new GameMenuScreen(true).shouldPause());
    }

    private static RegistryKey<World> key(String id) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier(id));
    }
}
