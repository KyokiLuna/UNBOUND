package dev.kyoki.unbound.worldgen;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.world.chunk.ArrayPalette;
import net.minecraft.world.chunk.PalettedContainer;

/** One bit per nibble, in the same y,z,x order used by both native block and light storage. */
public final class BlockLightCandidates {
    static final long ALL = 0x1111111111111111L;
    private static final VarHandle WORD = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    private BlockLightCandidates() { }

    private static long nonzero(long word) {
        return (word | word >>> 1 | word >>> 2 | word >>> 3) & ALL;
    }

    static long positive(byte[] light, int row) {
        return nonzero((long) WORD.get(light, row * Long.BYTES));
    }

    @SuppressWarnings("unchecked")
    static boolean emitters(PalettedContainer<BlockState> blocks, long[] rows) {
        return blocks.getClass() == PalettedContainer.class
                && blocks instanceof GenerationPaletteAccess<?> access
                && ((GenerationPaletteAccess<BlockState>) access).unbound$matchingRows(s -> s.getLuminance() != 0, rows);
    }

    public static <T> boolean matchingRows(PalettedContainer.Data<T> data, Predicate<T> predicate, long[] rows) {
        if (data.palette().getClass() != ArrayPalette.class
                || (data.storage().getClass() != PackedIntegerArray.class && !(data.storage() instanceof SectionWordStorage))
                || data.storage().getSize() != 4096 || data.storage().getElementBits() != 4) return false;
        var compact = data.storage() instanceof SectionWordStorage storage ? storage : null;
        long[] words = compact == null ? data.storage().getData() : null;
        int size = data.palette().getSize();
        if (size > 16 || (words != null && words.length != 256) || rows.length != 256) return false;
        boolean first = true;
        for (int id = 0; id < size; id++) {
            if (!predicate.test(data.palette().get(id))) continue;
            long repeated = ALL * id;
            for (int row = 0; row < rows.length; row++) {
                // XOR makes exactly the matching IDs zero, without carries between nibbles.
                long word = compact == null ? words[row] : compact.row(row);
                long hits = ALL ^ nonzero(word ^ repeated);
                rows[row] = first ? hits : rows[row] | hits;
            }
            first = false;
        }
        if (first) java.util.Arrays.fill(rows, 0L);
        return true;
    }
}
