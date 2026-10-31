package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import java.io.IOException;
import java.util.TreeSet;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.ChunkPos;

/** Structure starts have one column catalog entry, never one mutable copy for each overlapping page. */
final class SectionStructureCatalog {
    private final PagedValueStore coordinates;
    SectionStructureCatalog(PagedValueStore coordinates) { this.coordinates = coordinates; }

    /** Pure catalog update so a canonical column root can publish it with its matching section bodies. */
    NbtCompound merge(FrameState frame, ChunkPos pos, NbtCompound structures, NbtCompound previous) throws IOException {
        NbtCompound catalog = previous.copy();
        NbtCompound starts = catalog.getCompound("starts");
        NbtCompound incoming = structures.getCompound("starts");
        int dx = Math.negateExact(pos.getStartX()), dz = Math.negateExact(pos.getStartZ());
        for (String id : incoming.getKeys()) {
            NbtCompound nativeStart = incoming.getCompound(id);
            NbtList pieces = nativeStart.getList("Children", NbtElement.COMPOUND_TYPE);
            if (pieces.isEmpty()) {
                if (!starts.contains(id)) { var empty = new NbtCompound(); empty.put("start", nativeStart.copy()); starts.put(id, empty); }
                continue;
            }
            int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
            for (NbtElement value : pieces) {
                int[] box = ((NbtCompound)value).getIntArray("BB");
                if (box.length != 6) throw new IOException("Structure piece has no complete native bounds");
                min = Math.min(min, box[1]); max = Math.max(max, box[4]);
            }
            int section = Math.floorDiv(min, 16), y = Math.multiplyExact(section, 16);
            var owner = LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, section, pos.z);
            var entry = new NbtCompound();
            entry.putByteArray("owner", GameplayAddressPersistence.encode(coordinates, GameplayPosition.blocks(owner.space(), owner.x(), owner.y(), owner.z())));
            entry.putInt("minY", Math.subtractExact(min, y)); entry.putInt("maxY", Math.subtractExact(max, y));
            entry.put("start", SectionNbtCoordinates.start(nativeStart, dx, Math.negateExact(y), dz));
            starts.put(id, entry);
        }
        catalog.put("starts", starts);
        NbtCompound refs = catalog.getCompound("references");
        NbtCompound incomingRefs = structures.getCompound("References");
        for (String id : incomingRefs.getKeys()) {
            var offsets = new TreeSet<Long>();
            for (long value : refs.getLongArray(id)) offsets.add(value);
            for (long value : incomingRefs.getLongArray(id)) offsets.add(ChunkPos.toLong(
                    Math.subtractExact(ChunkPos.getPackedX(value), pos.x), Math.subtractExact(ChunkPos.getPackedZ(value), pos.z)));
            refs.putLongArray(id, offsets.stream().mapToLong(Long::longValue).toArray());
        }
        catalog.put("references", refs);
        return catalog;
    }

    NbtCompound read(FrameState frame, ChunkPos pos, int bottomY, int topY, NbtCompound fresh, NbtCompound stored) throws IOException {
        NbtCompound result = fresh == null ? new NbtCompound() : fresh.copy();
        NbtCompound starts = result.getCompound("starts"), references = result.getCompound("References");
        if (!stored.isEmpty()) {
            NbtCompound allStarts = stored.getCompound("starts");
            for (String id : allStarts.getKeys()) {
                NbtCompound entry = allStarts.getCompound(id);
                if (!entry.contains("owner", NbtElement.BYTE_ARRAY_TYPE)) {
                    // An old empty chart cannot erase an actual freshly generated start.
                    if (!starts.contains(id)) starts.put(id, entry.getCompound("start").copy());
                    continue;
                }
                GameplayPosition owner = GameplayAddressPersistence.decode(coordinates, entry.getByteArray("owner"));
                if (!owner.space().equals(frame.space()) || owner.x().fraction().signum() != 0 || owner.y().fraction().signum() != 0 || owner.z().fraction().signum() != 0)
                    throw new IOException("Invalid exact structure owner");
                var column = frame.origin().chunkKey(new dev.kyoki.unbound.spatial.PhysicalChunkPosition(pos.x, pos.z));
                if (!owner.x().absoluteBlock().equals(column.x()) || !owner.z().absoluteBlock().equals(column.z())) throw new IOException("Structure owner belongs to another column");
                ExactInteger local = owner.y().absoluteBlock().multiply(ExactInteger.of(16)).subtract(frame.originYBlocks());
                if (local.add(ExactInteger.of(entry.getInt("maxY"))).compareTo(ExactInteger.of(bottomY)) < 0
                        || local.add(ExactInteger.of(entry.getInt("minY"))).compareTo(ExactInteger.of(topY)) >= 0) continue;
                int dy = local.intValueExact(); // Exact intersection with a bounded native piece/window precedes conversion.
                starts.put(id, SectionNbtCoordinates.start(entry.getCompound("start"), pos.getStartX(), dy, pos.getStartZ()));
            }
            NbtCompound refs = stored.getCompound("references");
            for (String id : refs.getKeys()) {
                long[] values = refs.getLongArray(id).clone();
                for (int i = 0; i < values.length; i++) values[i] = ChunkPos.toLong(Math.addExact(pos.x, ChunkPos.getPackedX(values[i])), Math.addExact(pos.z, ChunkPos.getPackedZ(values[i])));
                var merged = new TreeSet<Long>();
                for (long value : references.getLongArray(id)) merged.add(value);
                for (long value : values) merged.add(value);
                references.putLongArray(id, merged.stream().mapToLong(Long::longValue).toArray());
            }
        }
        result.put("starts", starts); result.put("References", references);
        return result;
    }

}
