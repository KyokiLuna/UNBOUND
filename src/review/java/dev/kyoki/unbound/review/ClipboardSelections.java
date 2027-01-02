package dev.kyoki.unbound.review;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Replay one frozen selection per callback on the private client's keyboard. */
final class ClipboardSelections {
    private static final SpaceId NETHER = new SpaceId("unbound:the_nether");
    private static final GameplayPosition BASE =
            CoordinateText.parse(new SpaceId("fixture:other"), "-0.125", "13/3", "-11.5");
    private final String[] lines;
    private GameplayPosition original;
    private int index;

    ClipboardSelections(Path folder, String token) throws IOException, NoSuchAlgorithmException {
        byte[] bytes = Files.readAllBytes(folder.resolve("clipboard-inputs.txt"));
        require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(token),
                "Wrong clipboard archive");
        lines = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
        require(lines.length == 262 && lines[261].isEmpty() && lines[0].matches("[0-9a-f]{64}"),
                "Incomplete clipboard archive");
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    boolean step(Consumer<String> write, Supplier<String> read) {
        int route = index / 2;
        boolean scaled = index % 2 != 0;
        String prefix = route < 8 ? "Crossing" : route < 17 ? "board-" : "tagged_board-";
        int number = route < 8 ? route : route < 17 ? route - 8 : route - 17;
        String name = prefix + number + (scaled ? ".nether" : ".coordinates");
        int offset = 1 + index * 5;
        require(name.equals(lines[offset]), "Expected " + name);
        SpaceId dimension = scaled ? NETHER : new SpaceId(route < 8 ? "unbound_test:crossing"
                : route < 17 ? "unbound_test:valley/board" : "unbound_test:valley/tagged_board");
        var current = new GameplayPosition(dimension, BASE.x(), BASE.y(), BASE.z());
        var parsed = CoordinateText.parse(dimension, lines[offset + 2], lines[offset + 3], lines[offset + 4]);
        require(CoordinateText.command(parsed).equals(lines[offset + 1]), name + " inconsistent arguments");
        for (int i = 0; i < 4; i++) {
            String field = lines[offset + 1 + i];
            write.accept(field);
            String value = read.get();
            require(field.equals(value), name + " clipboard changed field " + i);
            if (i == 0) {
                require(parsed.equals(CoordinateText.paste(value, BASE, -1)), name + " incorrect command");
            } else {
                current = CoordinateText.paste(value, current, i - 1);
            }
            try {
                CoordinateText.paste(value.substring(0, value.length() - 1), BASE, i - 1);
                throw new IllegalStateException(name + " accepted clipped field " + i);
            } catch (IllegalArgumentException expected) {
                // A shortened command or quoted coordinate must never silently succeed.
            }
        }
        require(current.equals(parsed), name + " incorrect axis replacement");
        if (scaled) {
            require(PortalScaling.toNether(original, NETHER).equals(current)
                    && PortalScaling.toOverworld(current, original.space()).equals(original), name + " wrong scale");
        } else {
            original = current;
        }
        return ++index == 52;
    }
}
