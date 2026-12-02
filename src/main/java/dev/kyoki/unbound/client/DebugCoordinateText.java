package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.GridMath;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Changes only the visible coordinate rows returned by vanilla's debug overlay. */
public final class DebugCoordinateText {
    private DebugCoordinateText() { }

    public static List<String> coordinates(List<String> vanilla, GameplayPosition position, int budget, String waiting) {
        var result = new ArrayList<>(vanilla);
        if (position == null) {
            replace(result, "XYZ:", "XYZ: " + waiting);
            result.removeIf(line -> line.startsWith("Block:") || line.startsWith("Chunk:"));
            return result;
        }
        var x = position.x().absoluteBlock();
        var y = position.y().absoluteBlock();
        var z = position.z().absoluteBlock();
        var cx = GridMath.split(x, 16);
        var cy = GridMath.split(y, 16);
        var cz = GridMath.split(z, 16);
        var rx = GridMath.split(cx.index(), 32);
        var rz = GridMath.split(cz.index(), 32);
        replace(result, "XYZ:", "XYZ: " + decimal(x, position.x().fraction(), 3, budget) + " / "
                + decimal(y, position.y().fraction(), 5, budget) + " / " + decimal(z, position.z().fraction(), 3, budget));
        replace(result, "Block:", "Block: " + x.summary(budget) + " " + y.summary(budget) + " " + z.summary(budget)
                + " [" + cx.offset() + " " + cy.offset() + " " + cz.offset() + "]");
        replace(result, "Chunk:", "Chunk: " + cx.index().summary(budget) + " " + cy.index().summary(budget) + " "
                + cz.index().summary(budget) + " [" + rx.offset() + " " + rz.offset() + " in r."
                + rx.index().summary(budget) + "." + rz.index().summary(budget) + "]");
        return result;
    }

    public static void target(List<String> rows, String label, GameplayPosition position, int budget) {
        if (position == null) {
            replace(rows, label + ":", label);
            return;
        }
        replace(rows, label + ":", label + ": " + position.x().absoluteBlock().summary(budget) + ", "
                + position.y().absoluteBlock().summary(budget) + ", " + position.z().absoluteBlock().summary(budget));
    }

    private static String decimal(ExactInteger block, ExactDecimal fraction, int places, int budget) {
        return ExactDecimal.of(block).add(fraction).setScale(places, RoundingMode.HALF_EVEN).stripTrailingZeros().summary(budget);
    }

    private static void replace(List<String> rows, String prefix, String replacement) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).startsWith(prefix)) continue;
            rows.set(i, replacement);
            return;
        }
    }
}
