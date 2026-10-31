package dev.kyoki.unbound.state;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtLongArray;

/**
 * Rewrites every absolute horizontal position inside saved NBT by (dx, dz) blocks, following {@link PositionRules}.
 * Integer coordinates use checked arithmetic (overflow throws). Doubles are added exactly as IEEE sums, so a shift and its
 * inverse can differ by one ulp at the larger magnitude (see D20: entity coordinates are quantized by rebases).
 * Vertical coordinates are never touched: vertical slabs are stored separately (D19).
 */
public final class PositionShifter {
    private static final PositionRules R = PositionRules.INSTANCE;

    private PositionShifter() {}

    /** Three-axis native projection using the same registered fields, preserving anchors in other dimensions. */
    public static NbtCompound projectDeep(NbtCompound source, int dx, int dy, int dz, String dimension) {
        NbtCompound projected = dev.kyoki.unbound.worldgen.GenerationNbtProjection.entity(source, dy);
        shiftDeep(projected, dx, dz, dimension);
        restoreForeign(source, projected, dimension);
        return projected;
    }

    private static void restoreForeign(NbtElement source, NbtElement projected, String dimension) {
        if (source instanceof NbtCompound before && projected instanceof NbtCompound after) {
            if (before.contains("dimension", NbtElement.STRING_TYPE) && !dimension.equals(before.getString("dimension"))
                    && before.contains("pos", NbtElement.INT_ARRAY_TYPE)) after.put("pos", before.get("pos").copy());
            if (before.contains("LodestoneDimension", NbtElement.STRING_TYPE) && !dimension.equals(before.getString("LodestoneDimension"))
                    && before.contains("LodestonePos", NbtElement.COMPOUND_TYPE)) after.put("LodestonePos", before.get("LodestonePos").copy());
            for (String key : before.getKeys()) if (after.contains(key)) restoreForeign(before.get(key), after.get(key), dimension);
        } else if (source instanceof NbtList before && projected instanceof NbtList after) {
            for (int i = 0; i < Math.min(before.size(), after.size()); i++) restoreForeign(before.get(i), after.get(i), dimension);
        }
    }

    // ---------------------------------------------------------------- generic entity-like deep walk

    /** Entities, block entities, item stacks, player data: anything nested. Visits every compound and list. */
    public static void shiftDeep(NbtElement element, int dx, int dz) {
        shiftDeep(element, dx, dz, null);
    }

    /** A dimension owns only its own GlobalPos and lodestone anchors. */
    public static void shiftDeep(NbtElement element, int dx, int dz, String dimension) {
        if (dx == 0 && dz == 0) return;
        if (element instanceof NbtCompound c) {
            applyKeyedRules(c, dx, dz, dimension);
            for (String key : c.getKeys().toArray(new String[0])) walkChild(c.get(key), dx, dz, dimension);
        } else if (element instanceof NbtList l) {
            for (int i = 0; i < l.size(); i++) walkChild(l.get(i), dx, dz, dimension);
        }
    }

    private static void walkChild(NbtElement child, int dx, int dz, String dimension) {
        if (child instanceof NbtCompound || child instanceof NbtList) shiftDeep(child, dx, dz, dimension);
    }

    private static void applyKeyedRules(NbtCompound c, int dx, int dz, String dimension) {
        for (String key : R.doubleListKeys) {
            if (c.contains(key, NbtElement.LIST_TYPE)) {
                NbtList l = c.getList(key, NbtElement.DOUBLE_TYPE);
                if (l.size() == 3) shiftDoubleList3(l, dx, dz);
            }
        }
        for (PositionRules.IntFlat g : R.intFlat) {
            if (hasInt(c, g.x()) && hasInt(c, g.z())) {
                c.putInt(g.x(), add(c.getInt(g.x()), dx));
                c.putInt(g.z(), add(c.getInt(g.z()), dz));
            }
        }
        for (String key : R.blockPosCompoundKeys) {
            if (key.equals("LodestonePos") && !sameDimension(c, "LodestoneDimension", dimension)) continue;
            if (c.contains(key, NbtElement.COMPOUND_TYPE)) shiftXyzCompound(c.getCompound(key), dx, dz);
        }
        for (String key : R.globalPosKeys) {
            if (c.contains(key, NbtElement.COMPOUND_TYPE)) shiftGlobalPos(c.getCompound(key), dx, dz, dimension);
        }
        if (c.contains(R.brainKey, NbtElement.COMPOUND_TYPE)) shiftBrain(c.getCompound(R.brainKey), dx, dz, dimension);
        if (c.contains(R.listenerKey, NbtElement.COMPOUND_TYPE)) shiftListener(c.getCompound(R.listenerKey), dx, dz);
        if (c.contains(R.cursorsKey, NbtElement.LIST_TYPE)) {
            NbtList cursors = c.getList(R.cursorsKey, NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < cursors.size(); i++) shiftIntArray3(cursors.getCompound(i), R.cursorField, dx, dz);
        }
        // block entity root: id + x,y,z
        if (c.contains("id", NbtElement.STRING_TYPE) && hasInt(c, "x") && hasInt(c, "y") && hasInt(c, "z")) {
            c.putInt("x", add(c.getInt("x"), dx));
            c.putInt("z", add(c.getInt("z"), dz));
        }
    }

    // ---------------------------------------------------------------- shapes

    static void shiftDoubleList3(NbtList l, int dx, int dz) {
        l.set(0, NbtDouble.of(l.getDouble(0) + dx));
        l.set(2, NbtDouble.of(l.getDouble(2) + dz));
    }

    static void shiftXyzCompound(NbtCompound c, int dx, int dz) {
        if (hasInt(c, "X") && hasInt(c, "Z")) {
            c.putInt("X", add(c.getInt("X"), dx));
            c.putInt("Z", add(c.getInt("Z"), dz));
        }
    }

    static void shiftIntArray3(NbtCompound holder, String key, int dx, int dz) {
        if (holder.contains(key, NbtElement.INT_ARRAY_TYPE)) {
            int[] a = holder.getIntArray(key);
            if (a.length == 3) holder.putIntArray(key, new int[]{add(a[0], dx), a[1], add(a[2], dz)});
        }
    }

    static void shiftGlobalPos(NbtCompound c, int dx, int dz) {
        shiftIntArray3(c, "pos", dx, dz);
    }

    private static void shiftGlobalPos(NbtCompound c, int dx, int dz, String dimension) {
        if (sameDimension(c, "dimension", dimension)) shiftIntArray3(c, "pos", dx, dz);
    }

    private static boolean sameDimension(NbtCompound holder, String key, String dimension) {
        return dimension == null || !holder.contains(key, NbtElement.STRING_TYPE) || dimension.equals(holder.getString(key));
    }

    private static void shiftBrain(NbtCompound brain, int dx, int dz, String dimension) {
        if (!brain.contains("memories", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound memories = brain.getCompound("memories");
        for (String id : memories.getKeys().toArray(new String[0])) {
            String bare = id.startsWith("minecraft:") ? id.substring(10) : id;
            if (!R.brainGlobalPosMemories.contains(bare) || !memories.contains(id, NbtElement.COMPOUND_TYPE)) continue;
            NbtCompound mem = memories.getCompound(id);
            NbtElement value = mem.get("value");
            if (value instanceof NbtCompound vc) shiftGlobalPos(vc, dx, dz, dimension);
            else if (value instanceof NbtList vl) for (int i = 0; i < vl.size(); i++) if (vl.get(i) instanceof NbtCompound e) shiftGlobalPos(e, dx, dz, dimension);
        }
    }

    private static void shiftListener(NbtCompound listener, int dx, int dz) {
        shiftEventPos(listener.getCompound("event"), dx, dz);
        NbtCompound selector = listener.getCompound("selector");
        shiftEventPos(selector.getCompound("event"), dx, dz);
    }

    private static void shiftEventPos(NbtCompound event, int dx, int dz) {
        if (event.contains("pos", NbtElement.LIST_TYPE)) {
            NbtList l = event.getList("pos", NbtElement.DOUBLE_TYPE);
            if (l.size() == 3) shiftDoubleList3(l, dx, dz);
        }
    }

    // ---------------------------------------------------------------- chunk containers

    private static void requireChunkAligned(int dx, int dz) {
        if (Math.floorMod(dx, 16) != 0 || Math.floorMod(dz, 16) != 0) throw new IllegalArgumentException("chunk shifts must be whole chunks: " + dx + "," + dz);
    }

    /** The chunk ("region") storage compound: xPos/zPos, block entities, tick lists, structures. */
    public static void shiftChunk(NbtCompound chunk, int dx, int dz) { shiftChunk(chunk, dx, dz, null); }

    public static void shiftChunk(NbtCompound chunk, int dx, int dz, String dimension) {
        if (dx == 0 && dz == 0) return;
        requireChunkAligned(dx, dz);
        int cdx = dx / 16, cdz = dz / 16;
        if (hasInt(chunk, "xPos")) chunk.putInt("xPos", add(chunk.getInt("xPos"), cdx));
        if (hasInt(chunk, "zPos")) chunk.putInt("zPos", add(chunk.getInt("zPos"), cdz));
        if (chunk.contains("block_entities", NbtElement.LIST_TYPE)) shiftDeep(chunk.getList("block_entities", NbtElement.COMPOUND_TYPE), dx, dz, dimension);
        // Proto-chunks carry their not-yet-spawned entities inside the chunk compound.
        if (chunk.contains("entities", NbtElement.LIST_TYPE)) shiftDeep(chunk.getList("entities", NbtElement.COMPOUND_TYPE), dx, dz, dimension);
        for (String key : R.tickKeys) {
            if (!chunk.contains(key, NbtElement.LIST_TYPE)) continue;
            NbtList l = chunk.getList(key, NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < l.size(); i++) {
                NbtCompound t = l.getCompound(i);
                if (hasInt(t, "x") && hasInt(t, "z")) { t.putInt("x", add(t.getInt("x"), dx)); t.putInt("z", add(t.getInt("z"), dz)); }
            }
        }
        if (chunk.contains("structures", NbtElement.COMPOUND_TYPE)) shiftStructures(chunk.getCompound("structures"), dx, dz, cdx, cdz);
    }

    private static void shiftStructures(NbtCompound structures, int dx, int dz, int cdx, int cdz) {
        if (structures.contains("starts", NbtElement.COMPOUND_TYPE)) {
            NbtCompound starts = structures.getCompound("starts");
            for (String id : starts.getKeys().toArray(new String[0])) {
                NbtCompound start = starts.getCompound(id);
                if (hasInt(start, "ChunkX")) start.putInt("ChunkX", add(start.getInt("ChunkX"), cdx));
                if (hasInt(start, "ChunkZ")) start.putInt("ChunkZ", add(start.getInt("ChunkZ"), cdz));
                if (start.contains("Children", NbtElement.LIST_TYPE)) {
                    NbtList children = start.getList("Children", NbtElement.COMPOUND_TYPE);
                    for (int i = 0; i < children.size(); i++) shiftPiece(children.getCompound(i), dx, dz);
                }
            }
        }
        if (structures.contains("References", NbtElement.COMPOUND_TYPE)) shiftReferences(structures.getCompound("References"), cdx, cdz);
        if (structures.contains("references", NbtElement.COMPOUND_TYPE)) shiftReferences(structures.getCompound("references"), cdx, cdz);
    }

    private static void shiftReferences(NbtCompound refs, int cdx, int cdz) {
        for (String id : refs.getKeys().toArray(new String[0])) {
            if (!refs.contains(id, NbtElement.LONG_ARRAY_TYPE)) continue;
            long[] a = refs.getLongArray(id).clone();
            for (int i = 0; i < a.length; i++) {
                int x = (int) a[i], z = (int) (a[i] >> 32);
                a[i] = ((long) add(x, cdx) & 0xFFFFFFFFL) | (((long) add(z, cdz) & 0xFFFFFFFFL) << 32);
            }
            refs.put(id, new NbtLongArray(a));
        }
    }

    private static void shiftPiece(NbtCompound piece, int dx, int dz) {
        shiftBox(piece, "BB", dx, dz);
        if (piece.contains("Entrances", NbtElement.LIST_TYPE)) {
            NbtList l = piece.getList("Entrances", NbtElement.INT_ARRAY_TYPE);
            for (int i = 0; i < l.size(); i++) {
                int[] a = l.getIntArray(i);
                if (a.length == 6) l.set(i, new NbtIntArray(new int[]{add(a[0], dx), a[1], add(a[2], dz), add(a[3], dx), a[4], add(a[5], dz)}));
            }
        }
        for (PositionRules.IntFlat g : R.structureIntFlat) {
            if (hasInt(piece, g.x()) && hasInt(piece, g.z())) {
                piece.putInt(g.x(), add(piece.getInt(g.x()), dx));
                piece.putInt(g.z(), add(piece.getInt(g.z()), dz));
            }
        }
        if (piece.contains("junctions", NbtElement.LIST_TYPE)) {
            NbtList j = piece.getList("junctions", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < j.size(); i++) {
                NbtCompound e = j.getCompound(i);
                if (hasInt(e, "source_x") && hasInt(e, "source_z")) {
                    e.putInt("source_x", add(e.getInt("source_x"), dx));
                    e.putInt("source_z", add(e.getInt("source_z"), dz));
                }
            }
        }
    }

    private static void shiftBox(NbtCompound holder, String key, int dx, int dz) {
        if (!holder.contains(key, NbtElement.INT_ARRAY_TYPE)) return;
        int[] a = holder.getIntArray(key);
        if (a.length == 6) holder.putIntArray(key, new int[]{add(a[0], dx), a[1], add(a[2], dz), add(a[3], dx), a[4], add(a[5], dz)});
    }

    /** Entity-storage compound: {@code Position:[I;chunkX,chunkZ]} plus the entity list. */
    public static void shiftEntityStorage(NbtCompound storage, int dx, int dz) { shiftEntityStorage(storage, dx, dz, null); }

    public static void shiftEntityStorage(NbtCompound storage, int dx, int dz, String dimension) {
        if (dx == 0 && dz == 0) return;
        requireChunkAligned(dx, dz);
        if (storage.contains("Position", NbtElement.INT_ARRAY_TYPE)) {
            int[] p = storage.getIntArray("Position");
            if (p.length == 2) storage.putIntArray("Position", new int[]{add(p[0], dx / 16), add(p[1], dz / 16)});
        }
        if (storage.contains("Entities", NbtElement.LIST_TYPE)) shiftDeep(storage.getList("Entities", NbtElement.COMPOUND_TYPE), dx, dz, dimension);
    }

    /** Point-of-interest storage: {@code Sections.<y>.Records[].pos}. */
    public static void shiftPoi(NbtCompound poi, int dx, int dz) {
        if (dx == 0 && dz == 0) return;
        if (!poi.contains("Sections", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound sections = poi.getCompound("Sections");
        for (String y : sections.getKeys().toArray(new String[0])) {
            NbtCompound section = sections.getCompound(y);
            if (!section.contains("Records", NbtElement.LIST_TYPE)) continue;
            NbtList records = section.getList("Records", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < records.size(); i++) shiftIntArray3(records.getCompound(i), "pos", dx, dz);
        }
    }

    /** Player data. Pos and every deep rule move; the spawn point only moves when it is in the rebased dimension. */
    public static void shiftPlayer(NbtCompound player, int dx, int dz, String rebasedDimension) {
        shiftDeep(player, dx, dz, rebasedDimension);
        if (hasInt(player, "SpawnX") && hasInt(player, "SpawnZ") && rebasedDimension.equals(player.getString("SpawnDimension"))) {
            player.putInt("SpawnX", add(player.getInt("SpawnX"), dx));
            player.putInt("SpawnZ", add(player.getInt("SpawnZ"), dz));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static boolean hasInt(NbtCompound c, String key) { return c.contains(key, NbtElement.NUMBER_TYPE); }

    static int add(int a, int b) { return Math.addExact(a, b); }
}
