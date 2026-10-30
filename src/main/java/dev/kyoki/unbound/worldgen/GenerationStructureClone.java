package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.state.PositionShifter;
import dev.kyoki.unbound.worldgen.mixin.MonumentChildrenAccessor;
import dev.kyoki.unbound.worldgen.mixin.GenerationPieceBoundsAccessor;
import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.structure.OceanMonumentGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.BlockBox;
import net.minecraft.world.gen.structure.OceanMonumentStructure;
import net.minecraft.world.gen.structure.Structure;

/** Native structure decoding, including the room graph deliberately omitted from monument NBT. */
public final class GenerationStructureClone {
    private GenerationStructureClone() { }

    public static StructurePiecesList pieces(Structure structure, ChunkPos start, NbtList serialized,
            StructureContext registries, GenerationContext captured) {
        StructurePiecesList decoded = StructurePiecesList.fromNbt(serialized.copy(), registries);
        if (decoded.pieces().size() != serialized.size()) throw new IllegalStateException("Structure clone lost configured pieces");
        restoreBounds(serialized, decoded);
        if (structure instanceof OceanMonumentStructure && !decoded.isEmpty()) {
            GenerationContext context = captured == null ? GenerationContext.current() : captured;
            if (context == null) throw new IllegalStateException("Monument reconstruction requires a captured logical generation context");
            StructurePiecesList input = decoded;
            // StructureStart.fromNbt:78-79 performs this exact native repair. Its setCarverSeed call must
            // see the captured logical column, not the live frame or the current physical chunk number.
            decoded = context.call(() -> OceanMonumentStructure.modifyPiecesOnRead(start, context.worldSeed(), input));
            alignMonumentY(serialized, decoded);
        }
        NbtList written = (NbtList)decoded.toNbt(registries);
        if (!written.equals(serialized)) throw new IllegalStateException(mismatch(structure, start, serialized, written));
        return decoded;
    }

    private static String mismatch(Structure structure, ChunkPos start, NbtList expected, NbtList actual) {
        for (int i = 0; i < Math.min(expected.size(), actual.size()); i++) {
            NbtCompound before = expected.getCompound(i), after = actual.getCompound(i);
            if (before.equals(after)) continue;
            var keys = new java.util.TreeSet<>(before.getKeys()); keys.addAll(after.getKeys());
            var changed = new java.util.ArrayList<String>();
            for (String key : keys) if (!java.util.Objects.equals(before.get(key), after.get(key)))
                changed.add(key + "=" + before.get(key) + " -> " + after.get(key));
            return "Structure clone changed serialized piece state: structure=" + structure.getClass().getSimpleName()
                    + " start=" + start + " piece=" + i + "/" + before.getString("id") + " fields=" + changed;
        }
        return "Structure clone changed serialized piece state: start=" + start + " count=" + expected.size() + " -> " + actual.size();
    }

    public static StructureStart copy(StructureStart start, StructureContext registries,
            GenerationContext captured, int dx, int dy, int dz) {
        if (!start.hasChildren()) return StructureStart.DEFAULT;
        if ((dx & 15) != 0 || (dz & 15) != 0) throw new IllegalArgumentException("Structure frame shifts must be chunk aligned");
        NbtList serialized = (NbtList) new StructurePiecesList(start.getChildren()).toNbt(registries);
        StructurePiecesList copied = pieces(start.getStructure(), start.getPos(), serialized, registries, captured);
        ChunkPos shiftedStart = new ChunkPos(Math.addExact(start.getPos().x, dx / 16), Math.addExact(start.getPos().z, dz / 16));
        if (dx != 0 || dy != 0 || dz != 0) {
            if (start.getStructure() instanceof OceanMonumentStructure) {
                for (StructurePiece piece : copied.pieces()) translateMonument(piece, dx, dy, dz);
            } else {
                NbtCompound nbt = new NbtCompound();
                nbt.putInt("ChunkX", start.getPos().x); nbt.putInt("ChunkZ", start.getPos().z);
                nbt.put("Children", serialized.copy());
                NbtCompound starts = new NbtCompound(); starts.put("copy", nbt);
                NbtCompound structures = new NbtCompound(); structures.put("starts", starts);
                NbtCompound chunk = new NbtCompound(); chunk.put("structures", structures);
                PositionShifter.shiftChunk(chunk, dx, dz);
                NbtCompound projected = GenerationNbtProjection.structureStart(nbt, dy);
                copied = pieces(start.getStructure(), shiftedStart, projected.getList("Children", net.minecraft.nbt.NbtElement.COMPOUND_TYPE), registries, captured);
            }
        }
        return new StructureStart(start.getStructure(), shiftedStart, start.getReferences(), copied);
    }

    /** Used only by the captured logical ChunkSerializer hook; ordinary saved worlds keep vanilla decoding. */
    public static StructureStart read(StructureContext registries, NbtCompound nbt, long seed) {
        StructureStart result = StructureStart.fromNbt(registries, nbt, seed);
        if (GenerationContext.current() != null && result != null && result.hasChildren()) {
            NbtList serialized = nbt.getList("Children", net.minecraft.nbt.NbtElement.COMPOUND_TYPE);
            StructurePiecesList pieces = new StructurePiecesList(result.getChildren());
            if (result.getStructure() instanceof OceanMonumentStructure) alignMonumentY(serialized, pieces);
            restoreBounds(serialized, pieces);
        }
        return result;
    }

    private static void restoreBounds(NbtList serialized, StructurePiecesList decoded) {
        if (serialized.size() != decoded.pieces().size()) throw new IllegalStateException("Structure clone lost configured pieces");
        for (int i = 0; i < serialized.size(); i++) {
            // StructurePoolBasedGenerator:249-257 expands a template's reservation box before storing
            // the piece. PoolStructurePiece:60 and SimpleStructurePiece:61 instead recompute template
            // bounds while reading. Preserve the complete saved box, alongside all decoded fields.
            BlockBox saved = BlockBox.CODEC.parse(NbtOps.INSTANCE, serialized.getCompound(i).get("BB"))
                    .result().orElseThrow(() -> new IllegalStateException("Structure piece has no complete serialized bounds"));
            StructurePiece piece = decoded.pieces().get(i);
            if (!saved.equals(piece.getBoundingBox())) ((GenerationPieceBoundsAccessor) piece).unbound$setBoundingBox(saved);
        }
    }

    private static void alignMonumentY(NbtList serialized, StructurePiecesList rebuilt) {
        if (serialized.size() != 1 || rebuilt.pieces().size() != 1
                || !(rebuilt.pieces().get(0) instanceof OceanMonumentGenerator.Base))
            throw new IllegalStateException("Unknown native monument piece layout");
        int[] bounds = serialized.getCompound(0).getIntArray("BB");
        if (bounds.length != 6) throw new IllegalStateException("Monument has no complete serialized bounds");
        StructurePiece base = rebuilt.pieces().get(0);
        int dy = Math.subtractExact(bounds[1], base.getBoundingBox().getMinY());
        if (dy != 0) translateMonument(base, 0, dy, 0);
    }

    private static void translateMonument(StructurePiece piece, int dx, int dy, int dz) {
        piece.translate(dx, dy, dz);
        if (piece instanceof OceanMonumentGenerator.Base base) {
            List<StructurePiece> children = ((MonumentChildrenAccessor) base).unbound$children();
            if (children.isEmpty()) throw new IllegalStateException("Native monument reconstruction lost its room graph");
            for (StructurePiece child : children) child.translate(dx, dy, dz);
        }
    }
}
