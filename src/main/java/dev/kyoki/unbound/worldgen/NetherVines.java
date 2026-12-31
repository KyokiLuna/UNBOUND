package dev.kyoki.unbound.worldgen;

import java.util.BitSet;
import java.util.function.IntPredicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;

/** Publish complete upward and downward strands. Every part has the same horizontal recipient.
 * A preceding owner's proposal reserves the cell even when the earlier strand itself
 * loses a conflict. This keeps arbitration local, independent of the visible Y slice. */
final class NetherVines {
    static final int LENGTH = 17;
    static final int RISING = ExtensionOreGeneration.SECTION_HALO;
    static final int BELOW = 6 + LENGTH - 1;
    private final int bottom, top;
    private final BitSet claimed;
    interface Sink { void set(int x, int y, int z, BlockState state); }
    private final IntPredicate terrain;
    private final OreContribution.Host target;
    private final Sink sink;

    NetherVines(int bottom, int top, IntPredicate terrain, OreContribution.Host target, Sink sink) {
        this.bottom = bottom;
        this.top = top;
        this.terrain = terrain;
        this.target = target;
        this.sink = sink;
        claimed = new BitSet((top - bottom + 2 * LENGTH - 1) * 256);
    }

    private int key(int x, int y, int z) {
        return ((y - bottom + LENGTH - 1) << 8) | (z << 4) | x;
    }

    /** Retain the longest unseen tail or the unseen support of a visible tip. */
    void reserve(OreContribution writes, int column, int band) {
        for (int i = writes.start(column); i < writes.end(column); i++) {
            int y = band + writes.y(i);
            if (y >= bottom - LENGTH + 1 && y < top + LENGTH)
                claimed.set(key(writes.x(i), y, writes.z(i)));
        }
    }

    /** No visible segment changes until the whole strand passes. Return the next unconsumed index. */
    int publish(OreContribution writes, int column, int band, int start) {
        int x = writes.x(start), z = writes.z(start), first = band + writes.y(start);
        var root = writes.state(start);
        boolean up = root.isOf(Blocks.TWISTING_VINES_PLANT) || root.isOf(Blocks.TWISTING_VINES);
        var body = up ? Blocks.TWISTING_VINES_PLANT : Blocks.WEEPING_VINES_PLANT;
        var tip = up ? Blocks.TWISTING_VINES : Blocks.WEEPING_VINES;
        int step = up ? 1 : -1;
        int end = start;
        while (true) {
            if (end == writes.end(column) || end - start == (up ? RISING : LENGTH) || !writes.vine(end)
                    || writes.x(end) != x || writes.z(end) != z || band + writes.y(end) != first + step * (end - start))
                throw new IllegalStateException("Discontinuous native vine");
            var state = writes.state(end++);
            if (state.isOf(tip)) break;
            if (!state.isOf(body)) throw new IllegalStateException("Unknown vine segment");
        }
        int last = first + step * (end - start - 1), supportY = first - step;
        if (Math.max(first, last) < bottom || Math.min(first, last) >= top) return end;
        // A source face may use a solid sentinel. It cannot certify live support inside the native band.
        if (claimed.get(key(x, supportY, z)) || !terrain.test(supportY) || !terrain.test(last)) return end;
        if (supportY >= bottom && supportY < top) {
            var support = target.at(x, supportY, z);
            if (!support.isOf(Blocks.NETHERRACK) && !(up
                    ? support.isOf(Blocks.WARPED_NYLIUM) || support.isOf(Blocks.WARPED_WART_BLOCK)
                    : support.isOf(Blocks.NETHER_WART_BLOCK))) return end;
        }
        for (int i = start, y = first; i < end; i++, y += step) {
            if (claimed.get(key(x, y, z))) return end;
            if (y >= bottom && y < top && target.at(x, y, z) != writes.host(i)) return end;
        }
        for (int i = start, y = first; i < end; i++, y += step)
            if (y >= bottom && y < top) sink.set(x, y, z, writes.state(i));
        return end;
    }
}
