package dev.kyoki.unbound.gameplay;

import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** Vanilla dimension predicates recognize the three logical counterparts; custom keys stay exact. */
public final class LogicalDimensionPredicates {
    private static final RegistryKey<World> OVERWORLD = logical("overworld"), NETHER = logical("the_nether"), END = logical("the_end");
    private LogicalDimensionPredicates() { }
    public static boolean matches(RegistryKey<World> expected, RegistryKey<World> actual) {
        if (expected == null || expected == actual) return true;
        return expected == World.OVERWORLD && actual == OVERWORLD
                || expected == World.NETHER && actual == NETHER || expected == World.END && actual == END;
    }
    public static RegistryKey<World> nativeView(RegistryKey<World> expected, RegistryKey<World> actual) {
        return expected != null && matches(expected, actual) ? expected : actual;
    }
    private static RegistryKey<World> logical(String path) {
        return RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", path));
    }
}
