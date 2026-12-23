package dev.kyoki.unbound.client;

import dev.kyoki.unbound.frame.RebaseEngine;
import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;

/**
 * joinWorld renders this screen once, then hands off to DownloadingTerrainScreen.
 * Keep the integrated server ticking across that handoff, including the temporary
 * parking dimension. A pause here would also trigger a save of every dimension.
 */
public final class LogicalJoinScreen extends ProgressScreen {
    public LogicalJoinScreen(boolean closeAfterFinished) {
        super(closeAfterFinished);
    }

    public static boolean appliesTo(RegistryKey<World> destination) {
        return RebaseEngine.legacyDimension(destination) || RebaseEngine.LIMBO.equals(destination);
    }

    public static boolean appliesTo(RegistryKey<World> destination, net.minecraft.server.MinecraftServer server) {
        return appliesTo(destination) || server != null && RebaseEngine.isUnbound(server.getWorld(destination));
    }

    @Override public boolean shouldPause() { return false; }
}
