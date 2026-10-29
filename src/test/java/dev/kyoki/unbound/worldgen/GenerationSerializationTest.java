package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.state.PositionShifter;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class GenerationSerializationTest {
    @Test void unorderedSetSerializationIsStableAcrossInsertionOrdersAndFrames() throws IOException {
        NbtCompound a = sample(), b = sample();
        PositionShifter.shiftChunk(b, -131072, 131072);
        shuffle(a, 8); shuffle(b, 91);
        GenerationSerialization.canonicalize(true, a);
        GenerationSerialization.canonicalize(true, b);
        PositionShifter.shiftChunk(b, 131072, -131072);
        assertEquals(a, b);
        assertArrayEquals(bytes(a), bytes(b), "canonical native NBT byte payload is translation independent");
        NbtList entities = a.getList("block_entities", NbtElement.COMPOUND_TYPE);
        assertEquals(List.of("chest-low", "chest-high", "furnace"), entities.stream().map(n -> ((NbtCompound)n).getString("id")).toList());
        assertEquals(4, a.getCompound("structures").getCompound("References").getLongArray("minecraft:village_plains").length,
                "canonicalization preserves every reference value, including duplicates");
    }

    @Test void nativeGameplayQueuesAndOtherSemanticListsKeepTheirOrder() {
        NbtCompound nbt = sample();
        for (String key : List.of("block_ticks", "fluid_ticks", "PostProcessing", "entities")) {
            NbtList list = new NbtList(); list.add(NbtString.of("second")); list.add(NbtString.of("first")); nbt.put(key, list);
        }
        NbtCompound expected = nbt.copy();
        GenerationSerialization.canonicalize(true, nbt);
        for (String key : List.of("block_ticks", "fluid_ticks", "PostProcessing", "entities")) assertEquals(expected.get(key), nbt.get(key), key);
        assertEquals(expected.getCompound("structures").getCompound("starts"), nbt.getCompound("structures").getCompound("starts"));
    }

    @Test void ordinaryVanillaSerializationIsUntouched() {
        NbtCompound nbt = sample(); shuffle(nbt, 2);
        NbtCompound before = nbt.copy();
        GenerationSerialization.canonicalize(false, nbt);
        assertEquals(before, nbt);
    }

    private static NbtCompound sample() {
        NbtCompound nbt = new NbtCompound(); nbt.putInt("xPos", 13); nbt.putInt("zPos", 17);
        NbtList blockEntities = new NbtList();
        blockEntities.add(be("furnace", 210, 70, 272));
        blockEntities.add(be("chest-high", 208, 90, 275));
        blockEntities.add(be("chest-low", 208, 50, 275));
        nbt.put("block_entities", blockEntities);
        NbtCompound structures = new NbtCompound(), refs = new NbtCompound(), starts = new NbtCompound();
        refs.putLongArray("minecraft:village_plains", new long[]{ChunkPos.toLong(14, 16), ChunkPos.toLong(12, 18), ChunkPos.toLong(12, 16), ChunkPos.toLong(12, 16)});
        NbtCompound start = new NbtCompound(); NbtList children = new NbtList(); children.add(NbtString.of("b")); children.add(NbtString.of("a")); start.put("Children", children);
        starts.put("minecraft:village_plains", start); structures.put("starts", starts); structures.put("References", refs); nbt.put("structures", structures);
        return nbt;
    }

    private static NbtCompound be(String id, int x, int y, int z) {
        NbtCompound nbt = new NbtCompound(); nbt.putString("id", id); nbt.putInt("x", x); nbt.putInt("y", y); nbt.putInt("z", z); return nbt;
    }

    private static void shuffle(NbtCompound nbt, int seed) {
        var random = new Random(seed);
        List<NbtElement> entities = new ArrayList<>(nbt.getList("block_entities", NbtElement.COMPOUND_TYPE));
        Collections.shuffle(entities, random); var shuffled = new NbtList(); shuffled.addAll(entities); nbt.put("block_entities", shuffled);
        var refs = nbt.getCompound("structures").getCompound("References");
        long[] array = refs.getLongArray("minecraft:village_plains").clone();
        for (int i = array.length - 1; i > 0; i--) { int j = random.nextInt(i + 1); long value = array[i]; array[i] = array[j]; array[j] = value; }
        refs.putLongArray("minecraft:village_plains", array);
    }

    private static byte[] bytes(NbtCompound nbt) throws IOException {
        var output = new ByteArrayOutputStream(); NbtIo.write(nbt, new DataOutputStream(output)); return output.toByteArray();
    }
}
