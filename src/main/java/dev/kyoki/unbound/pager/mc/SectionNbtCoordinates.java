package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.state.PositionShifter;
import dev.kyoki.unbound.worldgen.GenerationNbtProjection;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

/** Bounded native-to-section charts reuse the position registry; logical axes never enter native NBT. */
final class SectionNbtCoordinates {
    private SectionNbtCoordinates() { }

    static NbtCompound deep(NbtCompound source, SpaceId dimension, int dx, int dy, int dz) {
        NbtCompound shifted = source.copy();
        PositionShifter.shiftDeep(shifted, dx, dz);
        shifted = GenerationNbtProjection.entity(shifted, dy);
        restoreForeign(source, shifted, dimension.value());
        return shifted;
    }

    static NbtCompound tick(NbtCompound source, int dx, int dy, int dz) {
        NbtCompound shifted = source.copy();
        shifted.putInt("x", Math.addExact(source.getInt("x"), dx));
        shifted.putInt("y", Math.addExact(source.getInt("y"), dy));
        shifted.putInt("z", Math.addExact(source.getInt("z"), dz));
        return shifted;
    }

    static NbtCompound poi(NbtCompound source, int dx, int dy, int dz) {
        NbtCompound shifted = source.copy();
        for (NbtElement value : shifted.getList("Records", NbtElement.COMPOUND_TYPE)) {
            NbtCompound record = (NbtCompound)value;
            int[] at = record.getIntArray("pos");
            if (at.length != 3) throw new IllegalArgumentException("Invalid native POI position");
            record.putIntArray("pos", new int[]{Math.addExact(at[0], dx), Math.addExact(at[1], dy), Math.addExact(at[2], dz)});
        }
        return shifted;
    }

    static NbtCompound start(NbtCompound source, int dx, int dy, int dz) {
        var starts = new NbtCompound(); starts.put("start", source.copy());
        var structures = new NbtCompound(); structures.put("starts", starts);
        var chunk = new NbtCompound(); chunk.put("structures", structures);
        PositionShifter.shiftChunk(chunk, dx, dz);
        return GenerationNbtProjection.structureStart(starts.getCompound("start"), dy);
    }

    private static void restoreForeign(NbtElement source, NbtElement shifted, String dimension) {
        if (source instanceof NbtCompound before && shifted instanceof NbtCompound after) {
            if (before.contains("dimension", NbtElement.STRING_TYPE) && !dimension.equals(before.getString("dimension"))
                    && before.contains("pos", NbtElement.INT_ARRAY_TYPE)) after.put("pos", before.get("pos").copy());
            if (before.contains("LodestoneDimension", NbtElement.STRING_TYPE) && !dimension.equals(before.getString("LodestoneDimension"))
                    && before.contains("LodestonePos", NbtElement.COMPOUND_TYPE)) after.put("LodestonePos", before.get("LodestonePos").copy());
            for (String key : before.getKeys()) if (after.contains(key)) restoreForeign(before.get(key), after.get(key), dimension);
        } else if (source instanceof NbtList before && shifted instanceof NbtList after) {
            for (int i = 0; i < Math.min(before.size(), after.size()); i++) restoreForeign(before.get(i), after.get(i), dimension);
        }
    }
}
