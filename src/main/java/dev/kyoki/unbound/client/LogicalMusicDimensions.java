package dev.kyoki.unbound.client;

import dev.kyoki.unbound.gameplay.LogicalDimensionPredicates;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;

/** The native music selector needs End/Nether semantics without changing the world's identity. */
public final class LogicalMusicDimensions {
    private LogicalMusicDimensions() { }

    public static RegistryKey<World> nativeView(RegistryKey<World> actual) {
        return LogicalDimensionPredicates.nativeView(World.NETHER,
                LogicalDimensionPredicates.nativeView(World.END, actual));
    }
}
