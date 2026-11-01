package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.item.map.MapIcon;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalMapRotationTest {
    @BeforeAll static void bootstrap() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }

    @Test void actualNativeAddIconUsesTheSameTimeDrivenRotationForBothNetherKeys() throws Exception {
        var vanilla = map(World.NETHER); var logical = map(PortalTravel.NETHER);
        var observed = new HashSet<Byte>();
        for (long time : new long[]{0, 10, 100, 6000, 18000, 24000}) {
            var world = time(time);
            for (var type : List.of(MapIcon.Type.PLAYER, MapIcon.Type.FRAME, MapIcon.Type.BANNER_RED))
                for (double yaw : new double[]{-91, 0, 83, 271}) {
                    var expected = icon(vanilla, world, type, yaw);
                    var actual = icon(logical, world, type, yaw);
                    assertEquals(expected, actual, "logical Nether must preserve native icon geometry and time-driven spin");
                    observed.add(actual.getRotation());
                }
        }
        assertTrue(observed.size() > 1, "the real native branch must vary with time");
        assertSame(PortalTravel.NETHER, logical.dimension);
        assertEquals(PortalTravel.NETHER.getValue().toString(), logical.writeNbt(new NbtCompound()).getString("dimension"));
        assertSame(PortalTravel.NETHER, MapState.fromNbt(logical.writeNbt(new NbtCompound())).dimension);
    }

    @Test void ordinaryCustomAndWorldlessIconsKeepTheirNativeYawAndExactStoredDimension() throws Exception {
        var vanilla = map(World.OVERWORLD);
        var dimensions = List.of(World.OVERWORLD, World.END, PortalTravel.OVERWORLD, PortalTravel.END,
                key("another:the_nether"), key("unbound:testnether"));
        for (var dimension : dimensions) {
            var actual = map(dimension);
            for (long time : new long[]{10, 18000}) for (double yaw : new double[]{-180, -45, 0, 45, 180, 271})
                assertEquals(icon(vanilla, time(time), MapIcon.Type.PLAYER, yaw), icon(actual, time(time), MapIcon.Type.PLAYER, yaw));
            assertSame(dimension, actual.dimension);
            assertEquals(dimension.getValue().toString(), actual.writeNbt(new NbtCompound()).getString("dimension"));
            assertSame(dimension, MapState.fromNbt(actual.writeNbt(new NbtCompound())).dimension);
        }
        for (double yaw : new double[]{-45, 0, 83, 271}) {
            var expected = icon(vanilla, null, MapIcon.Type.FRAME, yaw);
            assertEquals(expected, icon(map(World.NETHER), null, MapIcon.Type.FRAME, yaw));
            assertEquals(expected, icon(map(PortalTravel.NETHER), null, MapIcon.Type.FRAME, yaw), "native worldless loading keeps authored rotations");
        }
    }

    private static MapState map(RegistryKey<World> dimension) { return MapState.of(0, 0, (byte)0, true, false, dimension); }

    private static MapIcon icon(MapState map, WorldAccess world, MapIcon.Type type, double yaw) throws Exception {
        var add = MapState.class.getDeclaredMethod("addIcon", MapIcon.Type.class, WorldAccess.class, String.class,
                double.class, double.class, double.class, Text.class);
        add.setAccessible(true);
        add.invoke(map, type, world, "marker", (double)map.centerX, (double)map.centerZ, yaw, null);
        return map.getIcons().iterator().next();
    }

    private static WorldAccess time(long time) {
        var properties = (WorldProperties)Proxy.newProxyInstance(WorldProperties.class.getClassLoader(), new Class<?>[]{WorldProperties.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getTimeOfDay")) return time;
                    throw new AssertionError("native map spin read unrelated properties: " + method.getName());
                });
        return (WorldAccess)Proxy.newProxyInstance(WorldAccess.class.getClassLoader(), new Class<?>[]{WorldAccess.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getLevelProperties")) return properties;
                    throw new AssertionError("native map spin accessed unrelated world state: " + method.getName());
                });
    }

    private static RegistryKey<World> key(String id) { return RegistryKey.of(RegistryKeys.WORLD, new Identifier(id)); }
}
