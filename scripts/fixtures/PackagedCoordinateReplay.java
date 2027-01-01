import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Read server selections with only the supplied mod JAR on the application classpath. */
public final class PackagedCoordinateReplay {
    private static final SpaceId NETHER = new SpaceId("unbound:the_nether");

    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    private static GameplayPosition selection(Path file, SpaceId dimension) throws Exception {
        String[] text = Files.readString(file).split("\n", -1);
        require(text.length == 4, file + " incomplete selection");
        var initial = CoordinateText.parse(new SpaceId("fixture:other"), "-0.125", "13/3", "-11.5");
        var command = CoordinateText.paste(text[0], initial, -1);
        var parsed = CoordinateText.parse(dimension, text[1], text[2], text[3]);
        require(parsed.equals(command), file + " arguments disagree with command");
        require(text[0].equals(CoordinateText.command(parsed)), file + " noncanonical command");
        var current = new GameplayPosition(dimension, initial.x(), initial.y(), initial.z());
        for (int i = 0; i < text.length; i++) {
            if (i != 0) current = CoordinateText.paste(text[i], current, i - 1);
            String clipped = text[i].substring(0, text[i].length() - 1);
            try {
                CoordinateText.paste(clipped, initial, i - 1);
                throw new AssertionError(file + " accepted clipped field " + i);
            } catch (IllegalArgumentException expected) {
                // A truncated command or quoted axis must fail at the input boundary.
            }
            if (i == 0) continue;
            String[] arguments = text.clone();
            arguments[i] = clipped;
            try {
                CoordinateText.parse(dimension, arguments[1], arguments[2], arguments[3]);
                throw new AssertionError(file + " accepted clipped argument " + i);
            } catch (IllegalArgumentException expected) {
                // Check the separate three-argument entry point as well.
            }
        }
        require(current.equals(command), file + " pasted axes changed position");
        return current;
    }

    private static int group(Path reports, String prefix, String space, int count) throws Exception {
        var source = new SpaceId(space);
        for (int i = 0; i < count; i++) {
            String route = prefix + i;
            var original = selection(reports.resolve(route + ".coordinates"), source);
            var scaled = selection(reports.resolve(route + ".nether"), NETHER);
            require(PortalScaling.toNether(original, NETHER).equals(scaled), route + " wrong scaled destination");
            require(PortalScaling.toOverworld(scaled, source).equals(original), route + " wrong inverse");
        }
        return 2 * count;
    }

    public static void main(String[] args) throws Exception {
        var reports = Path.of(args[0]);
        var jar = Path.of(args[1]);
        for (var type : List.of(CoordinateText.class, GameplayPosition.class, SpaceId.class,
                ExactInteger.class, ExactDecimal.class, PortalScaling.class)) {
            var loaded = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
            require(Files.isSameFile(loaded, jar), "Unexpected code source " + loaded);
        }
        int count = group(reports, "Crossing", "unbound_test:crossing", 8)
                + group(reports, "board-", "unbound_test:valley/board", 9)
                + group(reports, "tagged_board-", "unbound_test:valley/tagged_board", 9);
        System.out.println("Matched " + count + " selections and rejected " + (4 * count)
                + " clipped fields and " + (3 * count) + " clipped arguments");
    }
}
