package dev.kyoki.unbound.state;

import java.util.Random;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PositionShifterTest {
    private static final int DX = 131_072, DZ = -262_144;

    private static NbtList doubles(double x, double y, double z) {
        var l = new NbtList(); l.add(NbtDouble.of(x)); l.add(NbtDouble.of(y)); l.add(NbtDouble.of(z)); return l;
    }
    private static NbtCompound xyz(int x, int y, int z) {
        var c = new NbtCompound(); c.putInt("X", x); c.putInt("Y", y); c.putInt("Z", z); return c;
    }
    private static NbtCompound globalPos(int x, int y, int z) {
        var c = new NbtCompound(); c.putString("dimension", "unbound:overworld"); c.putIntArray("pos", new int[]{x, y, z}); return c;
    }

    /** An entity that exercises every deep rule, with distinct sentinel values. */
    private static NbtCompound everythingEntity() {
        var e = new NbtCompound();
        e.putString("id", "minecraft:villager");
        e.put("Pos", doubles(100.5, 64, -200.25));
        e.putInt("SleepingX", 10); e.putInt("SleepingY", 11); e.putInt("SleepingZ", 12);
        e.putInt("TileX", 20); e.putInt("TileY", 21); e.putInt("TileZ", 22);
        e.putInt("BoundX", 30); e.putInt("BoundY", 31); e.putInt("BoundZ", 32);
        e.putInt("HomePosX", 40); e.putInt("HomePosY", 41); e.putInt("HomePosZ", 42);
        e.putInt("TravelPosX", 50); e.putInt("TravelPosY", 51); e.putInt("TravelPosZ", 52);
        e.putInt("TreasurePosX", 60); e.putInt("TreasurePosY", 61); e.putInt("TreasurePosZ", 62);
        e.putInt("AX", 70); e.putInt("AY", 71); e.putInt("AZ", 72);
        for (String k : new String[]{"Leash", "BeamTarget", "HivePos", "FlowerPos", "PatrolTarget", "WanderTarget", "ExitPortal"}) e.put(k, xyz(80, 81, 82));
        e.put("LastDeathLocation", globalPos(90, 91, 92));
        var memories = new NbtCompound();
        for (String m : new String[]{"minecraft:home", "minecraft:job_site", "minecraft:potential_job_site", "minecraft:meeting_point", "minecraft:liked_noteblock"}) {
            var mem = new NbtCompound(); mem.put("value", globalPos(100, 101, 102)); memories.put(m, mem);
        }
        var explored = new NbtCompound(); var list = new NbtList(); list.add(globalPos(110, 111, 112)); list.add(globalPos(113, 114, 115)); explored.put("value", list);
        memories.put("minecraft:sniffer_explored_positions", explored);
        var other = new NbtCompound(); other.putBoolean("value", true); memories.put("minecraft:is_panicking", other);
        var brain = new NbtCompound(); brain.put("memories", memories); e.put("Brain", brain);
        var ev = new NbtCompound(); ev.putString("game_event", "minecraft:step"); ev.put("pos", doubles(120.5, 121, 122.5));
        var sel = new NbtCompound(); sel.put("event", ev.copy()); sel.putLong("tick", 5);
        var listener = new NbtCompound(); listener.put("event", ev); listener.put("selector", sel); listener.putInt("event_delay", 3); e.put("listener", listener);
        // nested containers: passengers, an item with a lodestone compass, a shoulder parrot
        var passenger = new NbtCompound(); passenger.putString("id", "minecraft:chicken"); passenger.put("Pos", doubles(1, 2, 3));
        var passengers = new NbtList(); passengers.add(passenger); e.put("Passengers", passengers);
        var tag = new NbtCompound(); tag.put("LodestonePos", xyz(130, 131, 132)); tag.putString("LodestoneDimension", "unbound:overworld");
        var stack = new NbtCompound(); stack.putString("id", "minecraft:compass"); stack.putByte("Count", (byte) 1); stack.put("tag", tag);
        var inv = new NbtList(); inv.add(stack); e.put("Inventory", inv);
        var shoulder = new NbtCompound(); shoulder.putString("id", "minecraft:parrot"); shoulder.put("Pos", doubles(4, 5, 6)); e.put("ShoulderEntityLeft", shoulder);
        return e;
    }

    @Test void everyDeepRuleShiftsXAndZButNeverY() {
        var e = everythingEntity();
        var original = e.copy();
        PositionShifter.shiftDeep(e, DX, DZ);
        assertEquals(100.5 + DX, e.getList("Pos", 6).getDouble(0)); assertEquals(64, e.getList("Pos", 6).getDouble(1)); assertEquals(-200.25 + DZ, e.getList("Pos", 6).getDouble(2));
        for (String[] g : new String[][]{{"SleepingX", "SleepingY", "SleepingZ"}, {"TileX", "TileY", "TileZ"}, {"BoundX", "BoundY", "BoundZ"}, {"HomePosX", "HomePosY", "HomePosZ"},
                {"TravelPosX", "TravelPosY", "TravelPosZ"}, {"TreasurePosX", "TreasurePosY", "TreasurePosZ"}, {"AX", "AY", "AZ"}}) {
            assertEquals(original.getInt(g[0]) + DX, e.getInt(g[0]), g[0]);
            assertEquals(original.getInt(g[1]), e.getInt(g[1]), g[1]);
            assertEquals(original.getInt(g[2]) + DZ, e.getInt(g[2]), g[2]);
        }
        for (String k : new String[]{"Leash", "BeamTarget", "HivePos", "FlowerPos", "PatrolTarget", "WanderTarget", "ExitPortal"}) {
            assertEquals(80 + DX, e.getCompound(k).getInt("X"), k); assertEquals(81, e.getCompound(k).getInt("Y"), k); assertEquals(82 + DZ, e.getCompound(k).getInt("Z"), k);
        }
        var death = e.getCompound("LastDeathLocation").getIntArray("pos");
        assertArrayEquals(new int[]{90 + DX, 91, 92 + DZ}, death);
        var mem = e.getCompound("Brain").getCompound("memories");
        for (String m : new String[]{"home", "job_site", "potential_job_site", "meeting_point", "liked_noteblock"})
            assertArrayEquals(new int[]{100 + DX, 101, 102 + DZ}, mem.getCompound("minecraft:" + m).getCompound("value").getIntArray("pos"), m);
        var ex = mem.getCompound("minecraft:sniffer_explored_positions").getList("value", 10);
        assertArrayEquals(new int[]{110 + DX, 111, 112 + DZ}, ex.getCompound(0).getIntArray("pos"));
        assertArrayEquals(new int[]{113 + DX, 114, 115 + DZ}, ex.getCompound(1).getIntArray("pos"));
        assertTrue(mem.getCompound("minecraft:is_panicking").getBoolean("value"));
        var l = e.getCompound("listener");
        assertEquals(120.5 + DX, l.getCompound("event").getList("pos", 6).getDouble(0)); assertEquals(122.5 + DZ, l.getCompound("event").getList("pos", 6).getDouble(2));
        assertEquals(120.5 + DX, l.getCompound("selector").getCompound("event").getList("pos", 6).getDouble(0));
        assertEquals(3, l.getInt("event_delay"));
        assertEquals(1 + DX, e.getList("Passengers", 10).getCompound(0).getList("Pos", 6).getDouble(0));
        var lode = e.getList("Inventory", 10).getCompound(0).getCompound("tag").getCompound("LodestonePos");
        assertEquals(130 + DX, lode.getInt("X")); assertEquals(131, lode.getInt("Y")); assertEquals(132 + DZ, lode.getInt("Z"));
        assertEquals(4 + DX, e.getCompound("ShoulderEntityLeft").getList("Pos", 6).getDouble(0));
        assertEquals("minecraft:villager", e.getString("id"));
    }

    @Test void shiftThenInverseIsTheIdentityForRepresentableValues() {
        var e = everythingEntity();
        var original = e.copy();
        PositionShifter.shiftDeep(e, DX, DZ);
        assertNotEquals(original, e);
        PositionShifter.shiftDeep(e, -DX, -DZ);
        assertEquals(original, e);
    }

    @Test void blockEntitiesShiftTheirRootXz() {
        var be = new NbtCompound(); be.putString("id", "minecraft:chest"); be.putInt("x", 5); be.putInt("y", 70); be.putInt("z", -7);
        var items = new NbtList(); var item = new NbtCompound(); item.putString("id", "minecraft:stone"); item.putByte("Slot", (byte) 0); items.add(item); be.put("Items", items);
        PositionShifter.shiftDeep(be, DX, DZ);
        assertEquals(5 + DX, be.getInt("x")); assertEquals(70, be.getInt("y")); assertEquals(-7 + DZ, be.getInt("z"));
        assertEquals(0, be.getList("Items", 10).getCompound(0).getByte("Slot"));
    }

    @Test void sculkCursorsAndBeehiveAndGateway() {
        var catalyst = new NbtCompound(); catalyst.putString("id", "minecraft:sculk_catalyst"); catalyst.putInt("x", 1); catalyst.putInt("y", 2); catalyst.putInt("z", 3);
        var cursors = new NbtList(); var c = new NbtCompound(); c.putIntArray("pos", new int[]{7, 8, 9}); c.putInt("charge", 5); cursors.add(c); catalyst.put("cursors", cursors);
        PositionShifter.shiftDeep(catalyst, DX, DZ);
        assertArrayEquals(new int[]{7 + DX, 8, 9 + DZ}, catalyst.getList("cursors", 10).getCompound(0).getIntArray("pos"));
        assertEquals(5, catalyst.getList("cursors", 10).getCompound(0).getInt("charge"));
        var hive = new NbtCompound(); hive.putString("id", "minecraft:beehive"); hive.putInt("x", 1); hive.putInt("y", 2); hive.putInt("z", 3); hive.put("FlowerPos", xyz(9, 8, 7));
        PositionShifter.shiftDeep(hive, DX, DZ);
        assertEquals(9 + DX, hive.getCompound("FlowerPos").getInt("X")); assertEquals(7 + DZ, hive.getCompound("FlowerPos").getInt("Z"));
    }

    private static NbtCompound chunk() {
        var c = new NbtCompound(); c.putInt("xPos", 3); c.putInt("zPos", -5); c.putInt("yPos", -4);
        var bes = new NbtList(); var be = new NbtCompound(); be.putString("id", "minecraft:chest"); be.putInt("x", 56); be.putInt("y", 70); be.putInt("z", -75); bes.add(be); c.put("block_entities", bes);
        var ticks = new NbtList(); var t = new NbtCompound(); t.putString("i", "minecraft:water"); t.putInt("p", 0); t.putInt("t", 4); t.putInt("x", 50); t.putInt("y", 63); t.putInt("z", -70); ticks.add(t);
        c.put("fluid_ticks", ticks); c.put("block_ticks", new NbtList());
        var structures = new NbtCompound(); var starts = new NbtCompound(); var start = new NbtCompound();
        start.putString("id", "minecraft:village_plains"); start.putInt("ChunkX", 3); start.putInt("ChunkZ", -5);
        var children = new NbtList(); var piece = new NbtCompound(); piece.putIntArray("BB", new int[]{48, 60, -80, 63, 75, -65});
        piece.putInt("PosX", 50); piece.putInt("PosY", 64); piece.putInt("PosZ", -70); piece.putInt("TPX", 51); piece.putInt("TPY", 64); piece.putInt("TPZ", -71);
        var entrances = new NbtList(); entrances.add(new NbtIntArray(new int[]{48, 1, -80, 49, 2, -79})); piece.put("Entrances", entrances);
        var junctions = new NbtList(); var j = new NbtCompound(); j.putInt("source_x", 52); j.putInt("source_ground_y", 64); j.putInt("source_z", -72); j.putInt("delta_y", 1); junctions.add(j); piece.put("junctions", junctions);
        children.add(piece); start.put("Children", children); starts.put("minecraft:village_plains", start);
        var invalid = new NbtCompound(); invalid.putString("id", "INVALID"); starts.put("minecraft:mineshaft", invalid);
        structures.put("starts", starts);
        var refs = new NbtCompound(); refs.put("minecraft:village_plains", new NbtLongArray(new long[]{(3L & 0xFFFFFFFFL) | ((-5L & 0xFFFFFFFFL) << 32), (-2L & 0xFFFFFFFFL) | ((9L & 0xFFFFFFFFL) << 32)}));
        structures.put("References", refs); c.put("structures", structures);
        return c;
    }

    @Test void chunkEntitiesListIsShiftedToo() {
        var c = new NbtCompound(); c.putInt("xPos", 3); c.putInt("zPos", -5);
        var list = new NbtList(); var e = new NbtCompound(); e.putString("id", "minecraft:bee");
        var pos = new net.minecraft.nbt.NbtList(); pos.add(net.minecraft.nbt.NbtDouble.of(50.5)); pos.add(net.minecraft.nbt.NbtDouble.of(64.0)); pos.add(net.minecraft.nbt.NbtDouble.of(-70.25));
        e.put("Pos", pos); e.put("HivePos", xyz(1, 2, 3)); list.add(e); c.put("entities", list);
        PositionShifter.shiftChunk(c, DX, DZ);
        var out = c.getList("entities", 10).getCompound(0);
        assertEquals(50.5 + DX, out.getList("Pos", 6).getDouble(0)); assertEquals(64.0, out.getList("Pos", 6).getDouble(1)); assertEquals(-70.25 + DZ, out.getList("Pos", 6).getDouble(2));
        assertEquals(1 + DX, out.getCompound("HivePos").getInt("X")); assertEquals(3 + DZ, out.getCompound("HivePos").getInt("Z"));
    }

    @Test void chunkShiftMovesEverythingThatHoldsAPosition() {
        var c = chunk();
        PositionShifter.shiftChunk(c, DX, DZ);
        int cdx = DX / 16, cdz = DZ / 16;
        assertEquals(3 + cdx, c.getInt("xPos")); assertEquals(-5 + cdz, c.getInt("zPos")); assertEquals(-4, c.getInt("yPos"));
        var be = c.getList("block_entities", 10).getCompound(0);
        assertEquals(56 + DX, be.getInt("x")); assertEquals(70, be.getInt("y")); assertEquals(-75 + DZ, be.getInt("z"));
        var t = c.getList("fluid_ticks", 10).getCompound(0);
        assertEquals(50 + DX, t.getInt("x")); assertEquals(63, t.getInt("y")); assertEquals(-70 + DZ, t.getInt("z")); assertEquals(4, t.getInt("t"));
        var start = c.getCompound("structures").getCompound("starts").getCompound("minecraft:village_plains");
        assertEquals(3 + cdx, start.getInt("ChunkX")); assertEquals(-5 + cdz, start.getInt("ChunkZ"));
        var p = start.getList("Children", 10).getCompound(0);
        assertArrayEquals(new int[]{48 + DX, 60, -80 + DZ, 63 + DX, 75, -65 + DZ}, p.getIntArray("BB"));
        assertEquals(50 + DX, p.getInt("PosX")); assertEquals(64, p.getInt("PosY")); assertEquals(-70 + DZ, p.getInt("PosZ"));
        assertEquals(51 + DX, p.getInt("TPX")); assertEquals(-71 + DZ, p.getInt("TPZ"));
        assertArrayEquals(new int[]{48 + DX, 1, -80 + DZ, 49 + DX, 2, -79 + DZ}, p.getList("Entrances", 11).getIntArray(0));
        assertEquals(52 + DX, p.getList("junctions", 10).getCompound(0).getInt("source_x")); assertEquals(64, p.getList("junctions", 10).getCompound(0).getInt("source_ground_y"));
        assertEquals("INVALID", c.getCompound("structures").getCompound("starts").getCompound("minecraft:mineshaft").getString("id"));
        long[] refs = c.getCompound("structures").getCompound("References").getLongArray("minecraft:village_plains");
        assertEquals(3 + cdx, (int) refs[0]); assertEquals(-5 + cdz, (int) (refs[0] >> 32));
        assertEquals(-2 + cdx, (int) refs[1]); assertEquals(9 + cdz, (int) (refs[1] >> 32));
    }

    @Test void chunkShiftInverseIsIdentity() {
        var c = chunk(); var original = c.copy();
        PositionShifter.shiftChunk(c, DX, DZ);
        PositionShifter.shiftChunk(c, -DX, -DZ);
        assertEquals(original, c);
    }

    @Test void entityStorageAndPoi() {
        var s = new NbtCompound(); s.putIntArray("Position", new int[]{3, -5});
        var list = new NbtList(); var e = new NbtCompound(); e.putString("id", "minecraft:pig"); e.put("Pos", doubles(50.5, 70, -70.5)); list.add(e); s.put("Entities", list);
        PositionShifter.shiftEntityStorage(s, DX, DZ);
        assertArrayEquals(new int[]{3 + DX / 16, -5 + DZ / 16}, s.getIntArray("Position"));
        assertEquals(50.5 + DX, s.getList("Entities", 10).getCompound(0).getList("Pos", 6).getDouble(0));

        var poi = new NbtCompound(); var sections = new NbtCompound(); var sec = new NbtCompound(); var recs = new NbtList();
        var r = new NbtCompound(); r.putString("type", "minecraft:home"); r.putInt("free_tickets", 1); r.putIntArray("pos", new int[]{48, 70, -75}); recs.add(r);
        sec.put("Records", recs); sections.put("4", sec); poi.put("Sections", sections); poi.putInt("DataVersion", 3465);
        PositionShifter.shiftPoi(poi, DX, DZ);
        assertArrayEquals(new int[]{48 + DX, 70, -75 + DZ}, poi.getCompound("Sections").getCompound("4").getList("Records", 10).getCompound(0).getIntArray("pos"));
        assertEquals(3465, poi.getInt("DataVersion"));
    }

    @Test void playerSpawnOnlyMovesInTheRebasedDimension() {
        var p = new NbtCompound(); p.put("Pos", doubles(1, 2, 3)); p.putInt("SpawnX", 10); p.putInt("SpawnY", 64); p.putInt("SpawnZ", 20); p.putString("SpawnDimension", "unbound:overworld");
        var q = p.copy();
        PositionShifter.shiftPlayer(p, DX, DZ, "unbound:overworld");
        assertEquals(10 + DX, p.getInt("SpawnX")); assertEquals(20 + DZ, p.getInt("SpawnZ")); assertEquals(1 + DX, p.getList("Pos", 6).getDouble(0));
        PositionShifter.shiftPlayer(q, DX, DZ, "minecraft:the_nether");
        assertEquals(10, q.getInt("SpawnX")); assertEquals(20, q.getInt("SpawnZ")); assertEquals(1 + DX, q.getList("Pos", 6).getDouble(0));
    }

    @Test void misalignedChunkShiftsAndIntOverflowAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> PositionShifter.shiftChunk(chunk(), 8, 0));
        assertThrows(IllegalArgumentException.class, () -> PositionShifter.shiftEntityStorage(new NbtCompound(), 0, 3));
        var e = new NbtCompound(); e.putInt("TileX", Integer.MAX_VALUE); e.putInt("TileY", 0); e.putInt("TileZ", 0);
        assertThrows(ArithmeticException.class, () -> PositionShifter.shiftDeep(e, 1, 0));
    }

    @Test void zeroShiftIsANoOp() {
        var e = everythingEntity(); var o = e.copy();
        PositionShifter.shiftDeep(e, 0, 0);
        assertEquals(o, e);
        var c = chunk(); var oc = c.copy(); PositionShifter.shiftChunk(c, 0, 0); assertEquals(oc, c);
    }

    @Test void lookalikeKeysAndShapesAreLeftAlone() {
        var e = new NbtCompound();
        e.put("Pos", doubles(1, 2, 3)); // universal
        var uuidTarget = new NbtCompound(); uuidTarget.putIntArray("UUID", new int[]{1, 2, 3, 4}); e.put("Leash", uuidTarget);  // leashed to an entity, not a fence
        e.putIntArray("Target", new int[]{5, 6, 7, 8});
        e.put("Motion", doubles(0.5, 0.1, 0.5));
        e.putDouble("PushX", 3); e.putDouble("TXD", 4);
        var odd = new NbtList(); odd.add(NbtDouble.of(1)); odd.add(NbtDouble.of(2)); e.put("Rotation", odd);
        var copy = e.copy();
        PositionShifter.shiftDeep(e, DX, DZ);
        assertEquals(copy.getCompound("Leash"), e.getCompound("Leash"));
        assertArrayEquals(copy.getIntArray("Target"), e.getIntArray("Target"));
        assertEquals(copy.get("Motion"), e.get("Motion"));
        assertEquals(copy.get("Rotation"), e.get("Rotation"));
        assertEquals(copy.getDouble("PushX"), e.getDouble("PushX"));
        assertEquals(1 + DX, e.getList("Pos", 6).getDouble(0));
    }

    /** Independent oracle: build random trees from the rule vocabulary, hand-count the leaves that must change, compare with a before/after leaf diff. */
    @Test void randomTreesChangeExactlyTheExpectedLeaves() {
        var rnd = new Random(0x504F53L);
        for (int trial = 0; trial < 300; trial++) {
            var root = new NbtCompound(); int expectedChanges = 0;
            int n = 1 + rnd.nextInt(6);
            for (int i = 0; i < n; i++) {
                var entity = new NbtCompound(); entity.putString("id", "minecraft:zombie");
                entity.put("Pos", doubles(rnd.nextInt(2000) / 4.0, rnd.nextInt(300), rnd.nextInt(2000) / 4.0)); expectedChanges += 2;
                if (rnd.nextBoolean()) { entity.putInt("SleepingX", rnd.nextInt(1000)); entity.putInt("SleepingY", rnd.nextInt(300)); entity.putInt("SleepingZ", rnd.nextInt(1000)); expectedChanges += 2; }
                if (rnd.nextBoolean()) { entity.put("HivePos", xyz(rnd.nextInt(1000), rnd.nextInt(300), rnd.nextInt(1000))); expectedChanges += 2; }
                if (rnd.nextBoolean()) { entity.put("LastDeathLocation", globalPos(rnd.nextInt(1000), rnd.nextInt(300), rnd.nextInt(1000))); expectedChanges += 2; }
                entity.putInt("Health", rnd.nextInt(20)); entity.putInt("Y", rnd.nextInt(300)); // a lone Y/Health must never move
                var wrapper = new NbtCompound(); wrapper.put("Entity", entity);
                root.put("e" + i, wrapper);
            }
            var before = leaves(root);
            PositionShifter.shiftDeep(root, DX, DZ);
            var after = leaves(root);
            assertEquals(before.size(), after.size());
            int changed = 0;
            for (int i = 0; i < before.size(); i++) if (!before.get(i).equals(after.get(i))) changed++;
            assertEquals(expectedChanges, changed, "trial " + trial);
        }
    }

    private static java.util.List<String> leaves(NbtElement e) {
        var out = new java.util.ArrayList<String>();
        collect("", e, out);
        return out;
    }
    private static void collect(String path, NbtElement e, java.util.List<String> out) {
        if (e instanceof NbtCompound c) { for (String k : new java.util.TreeSet<>(c.getKeys())) collect(path + "/" + k, c.get(k), out); }
        else if (e instanceof NbtList l) { for (int i = 0; i < l.size(); i++) collect(path + "[" + i + "]", l.get(i), out); }
        else if (e instanceof NbtIntArray a) { for (int i = 0; i < a.size(); i++) out.add(path + "#" + i + "=" + a.get(i).intValue()); }
        else if (e instanceof NbtLongArray a) { for (int i = 0; i < a.size(); i++) out.add(path + "#" + i + "=" + a.get(i).longValue()); }
        else out.add(path + "=" + e.asString());
    }
}
