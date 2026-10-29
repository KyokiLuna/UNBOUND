package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.ChunkPos;

/** Canonical serialization of native position-keyed sets; simulation queues retain their execution order. */
public final class GenerationSerialization {
    private GenerationSerialization() { }

    public static void canonicalize(boolean logical, NbtCompound nbt) {
        if (!logical) return;
        // ChunkSerializer:261-267 serializes Chunk.getBlockEntityPositions(), a HashSet (Chunk:154-157).
        if (nbt.get("block_entities") instanceof NbtList list && (list.isEmpty() || list.getHeldType() == NbtElement.COMPOUND_TYPE)) {
            var entities = new ArrayList<NbtCompound>(list.size());
            for (NbtElement value : list) entities.add((NbtCompound)value);
            entities.sort(Comparator.comparingInt((NbtCompound value) -> value.getInt("x"))
                    .thenComparingInt(value -> value.getInt("z")).thenComparingInt(value -> value.getInt("y")));
            NbtList ordered = new NbtList(); ordered.addAll(entities); nbt.put("block_entities", ordered);
        }
        // ChunkSerializer:349-355 writes LongSet values; readStructureReferences:377-397 reconstructs a set.
        if (!nbt.contains("structures", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound structures = nbt.getCompound("structures");
        if (!structures.contains("References", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound references = structures.getCompound("References");
        int centerX = nbt.getInt("xPos"), centerZ = nbt.getInt("zPos");
        for (String key : references.getKeys()) {
            if (!references.contains(key, NbtElement.LONG_ARRAY_TYPE)) continue;
            long[] values = references.getLongArray(key);
            Long[] ordered = Arrays.stream(values).boxed().toArray(Long[]::new);
            Arrays.sort(ordered, Comparator.comparingLong((Long value) -> (long)ChunkPos.getPackedX(value) - centerX)
                    .thenComparingLong(value -> (long)ChunkPos.getPackedZ(value) - centerZ));
            for (int i = 0; i < values.length; i++) values[i] = ordered[i];
            references.putLongArray(key, values);
        }
    }
}
