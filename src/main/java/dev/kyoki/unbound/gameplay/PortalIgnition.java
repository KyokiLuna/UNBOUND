package dev.kyoki.unbound.gameplay;

import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;

/** Extends native Nether-portal ignition eligibility to the two logical counterpart worlds. */
public final class PortalIgnition {
    private PortalIgnition() { }

    public static boolean isLogicalPortalDimension(RegistryKey<World> dimension) {
        return PortalTravel.OVERWORLD.equals(dimension) || PortalTravel.NETHER.equals(dimension);
    }
}
