package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.structure.Structure;

/** Decoration metadata writes, merged field by field in the caller's deterministic owner order. */
public final class StructureMetadata {
    private StructureMetadata() { }

    public static final class Patch {
        private final Map<Structure, StartPatch> starts;
        private Patch(Map<Structure, StartPatch> starts) { this.starts = Map.copyOf(starts); }
        public boolean empty() { return starts.isEmpty(); }
        long retainedBytes() {
            long bytes = 64L + 96L * starts.size();
            for (var start : starts.values()) {
                bytes = retainedSum(bytes, 160L + 8L * (start.types().size() + (long) start.children().size()));
                for (String type : start.types()) bytes = retainedSum(bytes, retainedTextBytes(type));
                for (var child : start.children()) bytes = retainedSum(bytes, child.retainedBytes());
            }
            return bytes;
        }
    }

    private record StartPatch(ChunkPos pos, int references, List<String> types, List<Fields> children) { }

    public static Patch compare(Map<Structure, StructureStart> before, Map<Structure, StructureStart> after,
                                StructureContext context) {
        if (!before.keySet().equals(after.keySet())) throw new IllegalStateException("Decoration added or removed a structure start");
        Map<Structure, StartPatch> changed = new HashMap<>();
        before.forEach((structure, old) -> {
            StructureStart value = Objects.requireNonNull(after.get(structure));
            if (old.getStructure() != value.getStructure() || !old.getPos().equals(value.getPos())
                    || old.getReferences() != value.getReferences() || old.getChildren().size() != value.getChildren().size())
                throw new IllegalStateException("Decoration changed structure identity, references or piece count");
            if (old.hasChildren() && old.getStructure() != structure) throw new IllegalStateException("Structure map key disagrees with its start");
            NbtList a = pieces(old, context), b = pieces(value, context);
            List<String> types = types(a);
            if (!types.equals(types(b))) throw new IllegalStateException("Decoration changed structure piece types");
            List<Fields> fields = new ArrayList<>();
            boolean any = false;
            for (int i = 0; i < a.size(); i++) {
                if (old.getChildren().get(i).getClass() != value.getChildren().get(i).getClass())
                    throw new IllegalStateException("Decoration replaced a structure piece implementation");
                Fields update = fields(a.getCompound(i), b.getCompound(i));
                fields.add(update); any |= !update.empty();
            }
            if (any) changed.put(structure, new StartPatch(old.getPos(), old.getReferences(), types, List.copyOf(fields)));
        });
        return new Patch(changed);
    }

    /** Every replacement is validated before any start is published; input pieces and patches stay private. */
    public static void apply(Patch patch, ProtoChunk target, StructureContext context) {
        Map<Structure, StructureStart> replacements = new HashMap<>();
        patch.starts.forEach((structure, change) -> {
            StructureStart current = target.getStructureStart(structure);
            if (current == null || current.getStructure() != structure || !current.getPos().equals(change.pos()))
                throw new IllegalStateException("Structure metadata patch has another start");
            NbtList nbt = pieces(current, context);
            if (!types(nbt).equals(change.types())) throw new IllegalStateException("Structure metadata patch has another piece layout");
            for (int i = 0; i < nbt.size(); i++) change.children().get(i).apply(nbt.getCompound(i));
            StructurePiecesList decoded = GenerationStructureClone.pieces(structure, current.getPos(), nbt, context, GenerationContext.current());
            if (decoded.pieces().size() != nbt.size() || !decoded.toNbt(context).equals(nbt))
                throw new IllegalStateException("Structure metadata did not survive an exact piece serialization round trip");
            replacements.put(structure, new StructureStart(structure, current.getPos(), current.getReferences(), decoded));
        });
        replacements.forEach(target::setStructureStart);
    }

    private static NbtList pieces(StructureStart start, StructureContext context) {
        return (NbtList) new StructurePiecesList(start.getChildren()).toNbt(context);
    }

    private static List<String> types(NbtList pieces) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            NbtCompound piece = pieces.getCompound(i);
            if (!piece.contains("id", NbtElement.STRING_TYPE) || piece.getString("id").isEmpty())
                throw new IllegalStateException("Structure piece has no serialized type");
            result.add(piece.getString("id"));
        }
        return List.copyOf(result);
    }

    /** Shallow fields are whole values: nested lists/arrays are copied, never merged or shared. */
    static final class Fields {
        private final Map<String, NbtElement> changed;
        private final Set<String> deleted;
        private Fields(Map<String, NbtElement> changed, Set<String> deleted) {
            this.changed = Map.copyOf(changed); this.deleted = Set.copyOf(deleted);
        }
        boolean empty() { return changed.isEmpty() && deleted.isEmpty(); }
        long retainedBytes() {
            long bytes = 192L + 96L * (changed.size() + (long) deleted.size());
            for (var entry : changed.entrySet()) {
                bytes = retainedSum(bytes, retainedTextBytes(entry.getKey()));
                bytes = retainedSum(bytes, retainedNbtBytes(entry.getValue()));
            }
            for (String key : deleted) bytes = retainedSum(bytes, retainedTextBytes(key));
            return bytes;
        }
        void apply(NbtCompound target) {
            deleted.forEach(target::remove);
            changed.forEach((key, value) -> target.put(key, value.copy()));
        }
    }

    static Fields fields(NbtCompound before, NbtCompound after) {
        Map<String, NbtElement> changed = new HashMap<>(); Set<String> deleted = new HashSet<>();
        for (String key : before.getKeys()) if (!after.contains(key)) deleted.add(key);
        for (String key : after.getKeys()) if (!Objects.equals(before.get(key), after.get(key))) changed.put(key, after.get(key).copy());
        return new Fields(changed, deleted);
    }

    static long retainedNbtBytes(NbtElement value) {
        // Native NbtCompound.getSizeInBytes:189-198 includes compound entries, names and nested values.
        // Double its footprint estimate for conservative backing-array/object overhead. Overflow means bypass.
        int nativeBytes = value.getSizeInBytes();
        return nativeBytes < 0 ? Long.MAX_VALUE : 2L * nativeBytes;
    }
    private static long retainedTextBytes(String value) { return 48L + 2L * value.length(); }
    static long retainedSum(long first, long second) {
        return first > Long.MAX_VALUE - second ? Long.MAX_VALUE : first + second;
    }
}
