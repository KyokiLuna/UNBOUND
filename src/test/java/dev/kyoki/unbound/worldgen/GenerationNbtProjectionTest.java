package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.state.PositionRules;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;
import org.junit.jupiter.api.Test;

class GenerationNbtProjectionTest {
    private static final int DY = -2048;
    private static final PositionRules RULES = PositionRules.INSTANCE;

    @Test void everyRegisteredEntityPositionShapeProjectsExactlyOnceThroughNestedContainers() {
        var entity = new NbtCompound(); entity.putString("id", "minecraft:villager"); entity.put("Pos", doubles(7.25, 80.5, -9.75));
        for (var group : RULES.intFlat) { entity.putInt(group.x(), 11); entity.putInt(group.y(), 73); entity.putInt(group.z(), 13); }
        for (String key : RULES.blockPosCompoundKeys) entity.put(key, xyz(21, 74, 23));
        for (String key : RULES.globalPosKeys) entity.put(key, global(31, 75, 33));
        var memories = new NbtCompound();
        for (String id : RULES.brainGlobalPosMemories) {
            var memory = new NbtCompound();
            if (id.equals("sniffer_explored_positions")) { var places = new NbtList(); places.add(global(41, 76, 43)); memory.put("value", places); }
            else memory.put("value", global(41, 76, 43));
            memories.put("minecraft:" + id, memory);
        }
        var brain = new NbtCompound(); brain.put("memories", memories); entity.put(RULES.brainKey, brain);
        var event = new NbtCompound(); event.put("pos", doubles(51, 77.5, 53));
        var selector = new NbtCompound(); selector.put("event", event.copy());
        var listener = new NbtCompound(); listener.put("event", event); listener.put("selector", selector); entity.put(RULES.listenerKey, listener);
        var cursor = new NbtCompound(); cursor.putIntArray(RULES.cursorField, new int[]{61, 78, 63}); cursor.putInt("charge", 17);
        var cursors = new NbtList(); cursors.add(cursor); entity.put(RULES.cursorsKey, cursors);
        var passenger = new NbtCompound(); passenger.putString("id", "minecraft:chicken"); passenger.put("Pos", doubles(1, 79.25, 3));
        var passengers = new NbtList(); passengers.add(passenger); entity.put("Passengers", passengers);
        var original = entity.copy(); var projected = GenerationNbtProjection.entity(entity, DY);
        assertEquals(original, entity, "cached canonical input remains unchanged");
        assertEquals(80.5 + DY, projected.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(7.25, projected.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(0));
        for (var group : RULES.intFlat) { assertEquals(73 + DY, projected.getInt(group.y()), group.y()); assertEquals(11, projected.getInt(group.x())); assertEquals(13, projected.getInt(group.z())); }
        for (String key : RULES.blockPosCompoundKeys) assertEquals(74 + DY, projected.getCompound(key).getInt("Y"), key);
        for (String key : RULES.globalPosKeys) assertArrayEquals(new int[]{31, 75 + DY, 33}, projected.getCompound(key).getIntArray("pos"), key);
        for (String id : RULES.brainGlobalPosMemories) {
            var value = projected.getCompound(RULES.brainKey).getCompound("memories").getCompound("minecraft:" + id).get("value");
            var place = value instanceof NbtList list ? list.getCompound(0) : (NbtCompound) value;
            assertArrayEquals(new int[]{41, 76 + DY, 43}, place.getIntArray("pos"), id);
        }
        var outputListener = projected.getCompound(RULES.listenerKey);
        assertEquals(77.5 + DY, outputListener.getCompound("event").getList("pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(77.5 + DY, outputListener.getCompound("selector").getCompound("event").getList("pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertArrayEquals(new int[]{61, 78 + DY, 63}, projected.getList(RULES.cursorsKey, NbtElement.COMPOUND_TYPE).getCompound(0).getIntArray(RULES.cursorField));
        assertEquals(79.25 + DY, projected.getList("Passengers", NbtElement.COMPOUND_TYPE).getCompound(0).getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(original, GenerationNbtProjection.entity(projected, -DY));
    }

    @Test void blockEntityRootsAndContainedEntitiesMoveWhileVelocitiesAndTemplateOffsetsStayFixed() {
        var be = new NbtCompound(); be.putString("id", "minecraft:beehive"); be.putInt("x", 2); be.putInt("y", 81); be.putInt("z", 4);
        be.put("FlowerPos", xyz(5, 82, 7));
        var nested = new NbtCompound(); nested.putString("id", "minecraft:bee"); nested.put("Pos", doubles(2.5, 83.75, 4.5)); nested.put("Motion", doubles(.1, .2, .3)); nested.putDouble("TYD", .4);
        var inhabitant = new NbtCompound(); inhabitant.put("EntityData", nested); var bees = new NbtList(); bees.add(inhabitant); be.put("Bees", bees);
        be.putInt("posY", 9); be.putInt("sizeY", 10); var transform = new NbtCompound(); transform.put("translation", doubles(1, 2, 3)); be.put("transformation", transform);
        var original = be.copy(); var result = GenerationNbtProjection.blockEntity(be, DY);
        assertEquals(81 + DY, result.getInt("y")); assertEquals(2, result.getInt("x")); assertEquals(4, result.getInt("z"));
        assertEquals(82 + DY, result.getCompound("FlowerPos").getInt("Y"));
        var bee = result.getList("Bees", NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("EntityData");
        assertEquals(83.75 + DY, bee.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1));
        assertEquals(nested.get("Motion"), bee.get("Motion")); assertEquals(.4, bee.getDouble("TYD"));
        assertEquals(9, result.getInt("posY")); assertEquals(10, result.getInt("sizeY")); assertEquals(transform, result.getCompound("transformation")); assertEquals(original, be);
    }

    @Test void structureBoxesAnchorsGroundHeightsAndJunctionsMoveButRelativeDeltasDoNot() {
        var start = new NbtCompound(); start.putString("id", "minecraft:village_plains"); start.putInt("ChunkX", 8); start.putInt("ChunkZ", 9); start.putInt("references", 2);
        var piece = new NbtCompound(); piece.putIntArray("BB", new int[]{1, -30, 3, 4, 90, 6});
        for (var group : RULES.structureIntFlat) { piece.putInt(group.x(), 11); piece.putInt(group.y(), 84); piece.putInt(group.z(), 13); }
        piece.putInt("HPos", 85); piece.putInt("ground_level_delta", 5); piece.putInt("Height", 7);
        var entrances = new NbtList(); entrances.add(new NbtIntArray(new int[]{21, 86, 23, 24, 87, 26})); piece.put("Entrances", entrances);
        var junction = new NbtCompound(); junction.putInt("source_x", 31); junction.putInt("source_ground_y", 88); junction.putInt("source_z", 33); junction.putInt("delta_y", -4);
        var junctions = new NbtList(); junctions.add(junction); piece.put("junctions", junctions);
        var templateRelative = new NbtCompound(); templateRelative.put("Pos", doubles(1, 2, 3)); piece.put("pool_element", templateRelative);
        var uninitialized = new NbtCompound(); uninitialized.putInt("HPos", -1);
        var children = new NbtList(); children.add(piece); children.add(uninitialized); start.put("Children", children);
        var original = start.copy(); var result = GenerationNbtProjection.structureStart(start, DY); var out = result.getList("Children", NbtElement.COMPOUND_TYPE).getCompound(0);
        assertArrayEquals(new int[]{1, -30 + DY, 3, 4, 90 + DY, 6}, out.getIntArray("BB"));
        assertArrayEquals(new int[]{21, 86 + DY, 23, 24, 87 + DY, 26}, out.getList("Entrances", NbtElement.INT_ARRAY_TYPE).getIntArray(0));
        for (var group : RULES.structureIntFlat) assertEquals(84 + DY, out.getInt(group.y()));
        assertEquals(85 + DY, out.getInt("HPos")); assertEquals(-1, result.getList("Children", NbtElement.COMPOUND_TYPE).getCompound(1).getInt("HPos"));
        assertEquals(88 + DY, out.getList("junctions", NbtElement.COMPOUND_TYPE).getCompound(0).getInt("source_ground_y"));
        assertEquals(-4, out.getList("junctions", NbtElement.COMPOUND_TYPE).getCompound(0).getInt("delta_y"));
        assertEquals(5, out.getInt("ground_level_delta")); assertEquals(7, out.getInt("Height")); assertEquals(templateRelative, out.getCompound("pool_element"));
        assertEquals(8, result.getInt("ChunkX")); assertEquals(9, result.getInt("ChunkZ")); assertEquals(2, result.getInt("references")); assertEquals(original, start);
    }

    @Test void malformedLookalikesAreNotReinterpretedAndZeroShiftReturnsAnIndependentCopy() {
        var nbt = new NbtCompound(); nbt.put("Motion", doubles(1, 2, 3)); nbt.putInt("TileY", 4); nbt.putIntArray("Target", new int[]{5, 6, 7, 8});
        var leash = new NbtCompound(); leash.putIntArray("UUID", new int[]{1, 2, 3, 4}); nbt.put("Leash", leash);
        assertEquals(nbt, GenerationNbtProjection.entity(nbt, DY));
        var copy = GenerationNbtProjection.entity(nbt, 0); assertEquals(nbt, copy); assertNotSame(nbt, copy);
    }

    @Test void overflowAndNonfinitePositionsFailWithoutMutatingTheCanonicalInput() {
        var be = new NbtCompound(); be.putString("id", "minecraft:chest"); be.putInt("x", 1); be.putInt("y", Integer.MIN_VALUE); be.putInt("z", 3);
        var original = be.copy(); assertThrows(ArithmeticException.class, () -> GenerationNbtProjection.blockEntity(be, -1)); assertEquals(original, be);
        var entity = new NbtCompound(); entity.put("Pos", doubles(1, Double.NaN, 3)); assertThrows(ArithmeticException.class, () -> GenerationNbtProjection.entity(entity, DY));
        var piece = new NbtCompound(); piece.putIntArray("BB", new int[]{1, 2, 3, 4, Integer.MAX_VALUE, 6}); var children = new NbtList(); children.add(piece); var start = new NbtCompound(); start.put("Children", children);
        assertThrows(ArithmeticException.class, () -> GenerationNbtProjection.structureStart(start, 1)); assertEquals(Integer.MAX_VALUE, piece.getIntArray("BB")[4]);
    }

    private static NbtList doubles(double x, double y, double z) { var list = new NbtList(); list.add(NbtDouble.of(x)); list.add(NbtDouble.of(y)); list.add(NbtDouble.of(z)); return list; }
    private static NbtCompound xyz(int x, int y, int z) { var out = new NbtCompound(); out.putInt("X", x); out.putInt("Y", y); out.putInt("Z", z); return out; }
    private static NbtCompound global(int x, int y, int z) { var out = new NbtCompound(); out.putString("dimension", "unbound:overworld"); out.putIntArray("pos", new int[]{x, y, z}); return out; }
}
