package dev.kyoki.unbound.worldgen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.google.common.collect.Iterables;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.chunk.PalettedContainer;

/** Two private codec results scoped to one ChunkSerializer.serialize invocation. */
public final class SectionPaletteNbt {
    private final Entry blocks = new Entry();
    private final Entry biomes = new Entry();

    private static final class Entry {
        Codec<?> codec;
        Object value;
        DataResult<NbtElement> template;
    }

    public DataResult<NbtElement> encode(Codec<?> codec, DynamicOps<NbtElement> ops, Object input,
                                         Operation<DataResult<NbtElement>> original) {
        if (ops != NbtOps.INSTANCE || !(input instanceof PalettedContainer<?> container)
                || input.getClass() != PalettedContainer.class)
            return original.call(codec, ops, input);
        var access = (GenerationPaletteAccess<?>) container;
        Object value;
        Entry slot;
        PalettedContainer<?> snapshot = null;
        container.lock();
        try {
            value = access.unbound$singularValue(PalettedContainer.PaletteProvider.BLOCK_STATE);
            if (value instanceof BlockState) slot = blocks;
            else {
                value = access.unbound$singularValue(PalettedContainer.PaletteProvider.BIOME);
                slot = value instanceof RegistryEntry.Reference<?> ? biomes : null;
            }
            // Encode an independent single-value slice on misses. A write after unlocking
            // cannot associate a new palette with the value just read under the lock.
            if (slot != null && (slot.value != value || slot.codec != codec)) snapshot = container.slice();
        } finally {
            container.unlock();
        }
        if (slot == null) return original.call(codec, ops, input);
        if (snapshot == null) return slot.template.map(SectionPaletteNbt::copy);
        var encoded = original.call(codec, ops, snapshot);
        var payload = encoded.result().orElse(null);
        if (payload instanceof NbtCompound tag && tag.getSize() == 1
                && tag.get("palette") instanceof NbtList list && list.size() == 1 && supported(list.get(0))) {
            var template = encoded.map(SectionPaletteNbt::copy);
            if (!sameOrder(payload, template.result().orElseThrow())) return encoded;
            slot.template = template;
            slot.value = value;
            slot.codec = codec;
        }
        return encoded;
    }

    private static boolean supported(NbtElement entry) {
        if (entry instanceof NbtString) return true;
        if (!(entry instanceof NbtCompound block) || !(block.get("Name") instanceof NbtString)) return false;
        if (block.getSize() == 1) return true;
        if (block.getSize() != 2 || !(block.get("Properties") instanceof NbtCompound properties)) return false;
        for (var key : properties.getKeys()) if (!(properties.get(key) instanceof NbtString)) return false;
        return true;
    }

    // NbtCompound.copy sizes its map differently from the codec's builder, which can
    // reorder Name and Properties on disk. Rebuild using the same empty maps as NbtOps.
    private static NbtElement copy(NbtElement tag) {
        if (tag instanceof NbtString) return tag;
        if (tag instanceof NbtList palette) {
            var result = new NbtList();
            result.add(copy(palette.get(0)));
            return result;
        }
        var source = (NbtCompound)tag;
        var result = new NbtCompound();
        for (var key : source.getKeys()) result.put(key, copy(source.get(key)));
        return result;
    }

    private static boolean sameOrder(NbtElement source, NbtElement copy) {
        if (source instanceof NbtString) return source == copy;
        if (source instanceof NbtList list) return sameOrder(list.get(0), ((NbtList)copy).get(0));
        var a = (NbtCompound)source;
        var b = (NbtCompound)copy;
        if (!Iterables.elementsEqual(a.getKeys(), b.getKeys())) return false;
        for (var key : a.getKeys()) if (!sameOrder(a.get(key), b.get(key))) return false;
        return true;
    }
}
