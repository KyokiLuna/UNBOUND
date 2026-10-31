package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerFramePagesTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void pageStampedPlayerVehiclePassengersAndBrainMoveTogetherWithoutMovingForeignAnchors() {
        var huge = ExactInteger.parse("2^(10^100)");
        var old = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 3);
        var current = old.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO).movedPages(1);
        var player = player(131082.5, 336, 19.5);
        var vehicle = new NbtCompound(); vehicle.putString("id", "minecraft:boat"); vehicle.put("Pos", doubles(131082.5, 336, 19.5));
        var passenger = new NbtCompound(); passenger.putString("id", "minecraft:pig"); passenger.put("Pos", doubles(131083, 337, 20));
        var passengers = new NbtList(); passengers.add(passenger); vehicle.put("Passengers", passengers);
        var root = new NbtCompound(); root.put("Entity", vehicle); player.put("RootVehicle", root);
        var memories = new NbtCompound(); memories.put("minecraft:home", memory(SPACE.value(), new int[]{131082, 336, 19}));
        memories.put("minecraft:job_site", memory("unbound:the_nether", new int[]{1, 2, 3}));
        var brain = new NbtCompound(); brain.put("memories", memories); player.put("Brain", brain);
        PlayerFrames.stamp(player, frames(old), directory);
        assertTrue(player.getCompound(PlayerFrames.KEY).getString(SPACE.value()).contains("\"format\":3"));
        PlayerFrames.translate(player, frames(current), directory);
        assertFalse(player.contains(PlayerFrames.KEY));
        assertEquals(10.5, player.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(0));
        assertEquals(80, player.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(80, player.getCompound("RootVehicle").getCompound("Entity").getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(81, player.getCompound("RootVehicle").getCompound("Entity").getList("Passengers", NbtElement.COMPOUND_TYPE).getCompound(0).getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        var actual = player.getCompound("Brain").getCompound("memories");
        assertArrayEquals(new int[]{10, 80, 19}, actual.getCompound("minecraft:home").getCompound("value").getIntArray("pos"));
        assertArrayEquals(new int[]{1, 2, 3}, actual.getCompound("minecraft:job_site").getCompound("value").getIntArray("pos"));
        var translated = player.copy(); PlayerFrames.translate(player, frames(current), directory); assertEquals(translated, player);
    }

    @Test void historicalCommaStampStillTranslatesAndNeverPartiallyMutatesOnUnsafeProjection() {
        var player = player(131082.5, 336, 19.5);
        var stamps = new NbtCompound(); stamps.putString(SPACE.value(), "-1,0,0"); player.put(PlayerFrames.KEY, stamps);
        PlayerFrames.translate(player, frames(FrameState.zero(SPACE).movedPages(1)), directory);
        assertEquals(10.5, player.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(0));
        assertEquals(80, player.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        var unsafe = player(10.5, 80, 19.5);
        PlayerFrames.stamp(unsafe, frames(FrameState.zero(SPACE)), directory);
        var before = unsafe.copy();
        var far = new FrameState(new SimulationOrigin(SPACE, ExactInteger.parse("2^(10^100)"), ExactInteger.ZERO), ExactInteger.ZERO);
        PlayerFrames.translate(unsafe, frames(far), directory);
        assertEquals(before, unsafe, "an unprojectable compatibility load remains complete and stamped for logical preflight");
    }

    private static Function<String, Optional<FrameState>> frames(FrameState frame) {
        return dimension -> dimension.equals(SPACE.value()) ? Optional.of(frame) : Optional.empty();
    }
    private static NbtCompound player(double x, double y, double z) {
        var player = new NbtCompound(); player.putString("Dimension", SPACE.value()); player.put("Pos", doubles(x, y, z)); return player;
    }
    private static NbtCompound memory(String dimension, int[] position) {
        var value = new NbtCompound(); value.putString("dimension", dimension); value.putIntArray("pos", position);
        var memory = new NbtCompound(); memory.put("value", value); return memory;
    }
    private static NbtList doubles(double x, double y, double z) {
        var list = new NbtList(); list.add(NbtDouble.of(x)); list.add(NbtDouble.of(y)); list.add(NbtDouble.of(z)); return list;
    }
}
