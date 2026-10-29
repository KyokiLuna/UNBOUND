package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.state.PositionRules;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;

/**
 * Projects newly generated, bounded canonical-band state into a physical slab. The supplied dy is a finite
 * chart offset; no unbounded coordinate is represented here. Existing saves and D19 slab policy are untouched.
 * Every API returns a deep copy so canonical regeneration caches remain immutable, including on failure.
 */
public final class GenerationNbtProjection {
    private static final PositionRules RULES = PositionRules.INSTANCE;

    private GenerationNbtProjection() { }

    public static NbtCompound entity(NbtCompound canonical, int dy) {
        NbtCompound copy = canonical.copy();
        if (dy != 0) deep(copy, dy);
        return copy;
    }

    public static NbtCompound blockEntity(NbtCompound canonical, int dy) { return entity(canonical, dy); }

    public static NbtCompound structureStart(NbtCompound canonical, int dy) {
        NbtCompound copy = canonical.copy();
        if (dy != 0) for (NbtElement child : copy.getList("Children", NbtElement.COMPOUND_TYPE)) piece((NbtCompound) child, dy);
        return copy;
    }

    public static NbtCompound structurePiece(NbtCompound canonical, int dy) {
        NbtCompound copy = canonical.copy();
        if (dy != 0) piece(copy, dy);
        return copy;
    }

    private static void deep(NbtElement element, int dy) {
        if (element instanceof NbtCompound compound) {
            keyed(compound, dy);
            for (String key : compound.getKeys().toArray(new String[0])) {
                NbtElement child = compound.get(key);
                if (child instanceof NbtCompound || child instanceof NbtList) deep(child, dy);
            }
        } else if (element instanceof NbtList list) {
            for (NbtElement child : list) if (child instanceof NbtCompound || child instanceof NbtList) deep(child, dy);
        }
    }

    private static void keyed(NbtCompound nbt, int dy) {
        for (String key : RULES.doubleListKeys) doubleY(nbt.getList(key, NbtElement.DOUBLE_TYPE), dy);
        for (var fields : RULES.intFlat) flat(nbt, fields, dy);
        for (String key : RULES.blockPosCompoundKeys) {
            NbtCompound pos = nbt.getCompound(key);
            if (numeric(pos, "X") && numeric(pos, "Y") && numeric(pos, "Z")) integerY(pos, "Y", dy);
        }
        for (String key : RULES.globalPosKeys) arrayY(nbt.getCompound(key), "pos", dy);
        brain(nbt.getCompound(RULES.brainKey), dy);
        NbtCompound listener = nbt.getCompound(RULES.listenerKey);
        doubleY(listener.getCompound("event").getList("pos", NbtElement.DOUBLE_TYPE), dy);
        doubleY(listener.getCompound("selector").getCompound("event").getList("pos", NbtElement.DOUBLE_TYPE), dy);
        for (NbtElement cursor : nbt.getList(RULES.cursorsKey, NbtElement.COMPOUND_TYPE)) arrayY((NbtCompound) cursor, RULES.cursorField, dy);
        if (nbt.contains("id", NbtElement.STRING_TYPE) && numeric(nbt, "x") && numeric(nbt, "y") && numeric(nbt, "z")) integerY(nbt, "y", dy);
    }

    private static void brain(NbtCompound brain, int dy) {
        NbtCompound memories = brain.getCompound("memories");
        for (String key : memories.getKeys()) {
            String name = key.startsWith("minecraft:") ? key.substring(10) : key;
            if (!RULES.brainGlobalPosMemories.contains(name)) continue;
            NbtElement value = memories.getCompound(key).get("value");
            if (value instanceof NbtCompound pos) arrayY(pos, "pos", dy);
            else if (value instanceof NbtList positions)
                for (NbtElement item : positions) if (item instanceof NbtCompound pos) arrayY(pos, "pos", dy);
        }
    }

    private static void piece(NbtCompound piece, int dy) {
        if (piece.contains("BB", NbtElement.INT_ARRAY_TYPE)) piece.putIntArray("BB", box(piece.getIntArray("BB"), dy));
        NbtList entrances = piece.getList("Entrances", NbtElement.INT_ARRAY_TYPE);
        for (int i = 0; i < entrances.size(); i++) entrances.set(i, new NbtIntArray(box(entrances.getIntArray(i), dy)));
        for (var fields : RULES.structureIntFlat) flat(piece, fields, dy);
        // ShiftableStructurePiece.java:21,44,48-66,71-88: negative HPos is an uninitialized sentinel.
        if (numeric(piece, "HPos") && exactInteger(piece, "HPos") >= 0) integerY(piece, "HPos", dy);
        // JigsawJunction.java:48-53: source_ground_y is absolute; delta_y/ground_level_delta remain relative.
        for (NbtElement junction : piece.getList("junctions", NbtElement.COMPOUND_TYPE)) {
            NbtCompound entry = (NbtCompound) junction;
            if (numeric(entry, "source_ground_y")) integerY(entry, "source_ground_y", dy);
        }
    }

    private static void flat(NbtCompound nbt, PositionRules.IntFlat fields, int dy) {
        if (numeric(nbt, fields.x()) && numeric(nbt, fields.y()) && numeric(nbt, fields.z())) integerY(nbt, fields.y(), dy);
    }

    private static int[] box(int[] value, int dy) {
        if (value.length != 6) return value.clone();
        return new int[]{value[0], Math.addExact(value[1], dy), value[2], value[3], Math.addExact(value[4], dy), value[5]};
    }

    private static void arrayY(NbtCompound holder, String key, int dy) {
        if (!holder.contains(key, NbtElement.INT_ARRAY_TYPE)) return;
        int[] value = holder.getIntArray(key);
        if (value.length == 3) holder.putIntArray(key, new int[]{value[0], Math.addExact(value[1], dy), value[2]});
    }

    private static void doubleY(NbtList coordinates, int dy) {
        if (coordinates.size() != 3) return;
        double value = coordinates.getDouble(1), projected = value + dy;
        if (!Double.isFinite(value) || !Double.isFinite(projected)) throw new ArithmeticException("Nonfinite generated Y position");
        coordinates.set(1, NbtDouble.of(projected));
    }

    private static boolean numeric(NbtCompound nbt, String key) { return nbt.contains(key, NbtElement.NUMBER_TYPE); }

    private static void integerY(NbtCompound nbt, String key, int dy) { nbt.putInt(key, Math.addExact(exactInteger(nbt, key), dy)); }

    private static int exactInteger(NbtCompound nbt, String key) {
        AbstractNbtNumber number = (AbstractNbtNumber) nbt.get(key);
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new ArithmeticException("Generated integer position is outside its finite chart: " + key);
        return number.intValue();
    }
}
