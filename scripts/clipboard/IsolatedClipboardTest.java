package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.network.HudPageReceiverWorker;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.RegionColdStore;
import dev.kyoki.unbound.pager.StoredChunk;
import dev.kyoki.unbound.spatial.CheckerboardGrid;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.GenerationStructureCell;
import dev.kyoki.unbound.spatial.GridMath;
import dev.kyoki.unbound.spatial.LogicalAnvilAddress;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.LogicalVerticalAxis;
import dev.kyoki.unbound.spatial.PhysicalBlockPosition;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalOrigin;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.util.Clipboard;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

class IsolatedClipboardTest {
    @Test void exactSelectionSurvivesNativeClipboardAndIndependentReader(
            @org.junit.jupiter.api.io.TempDir Path pages) throws Exception {
        String display = System.getenv("DISPLAY");
        assertTrue(display != null && display.matches(":[0-9]+"));
        long server = Long.parseLong(System.getenv("UNBOUND_XVFB_PID"));
        assertEquals(System.getenv("UNBOUND_XVFB_DISPLAY"), display);
        assertTrue(ProcessHandle.of(server).orElseThrow().info().command().orElseThrow().endsWith("/Xvfb"));
        assertNull(System.getenv("WAYLAND_DISPLAY"));
        assertTrue(glfwInit());
        try {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);
            long window = glfwCreateWindow(32, 32, "UNBOUND private clipboard", 0, 0);
            assertNotEquals(0L, window);
            var clipboard = new Clipboard();
            var space = new SpaceId("test:x11");
            var base = CoordinateText.parse(space, "1", "2", "3");
            var shortPoint = CoordinateText.parse(space, "-0.125", "81.5", "13/3");
            // Simulate a writer losing the fractional suffix before the native clipboard takes ownership.
            assertThrows(CompletionException.class, () -> CoordinateClipboard.SHARED.copy(shortPoint, 1,
                    Runnable::run, Runnable::run, () -> true,
                    text -> clipboard.setClipboard(window, text.substring(0, text.indexOf('.'))),
                    () -> clipboard.getClipboard(window, null)).join());
            String clipped = readSelection();
            assertEquals("\"81", clipped);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(clipped, base, 1));
            var huge = CoordinateText.parse(space, "TREE(3)-1", "-10^(10^100)+1", "4." + "12".repeat(2200));
            assertTrue(CoordinateText.command(huge).length() > 65536);
            var sparse = CoordinateText.parse(space, "-1e-1000000", "2^(2147483648)+37", "-13/3");
            assertTrue(CoordinateText.command(sparse).length() < 2048);
            for (var point : new GameplayPosition[]{shortPoint, huge, sparse}) {
                var axes = new String[3];
                for (int axis = -1; axis <= 2; axis++) {
                    String expected = axis == -1 ? CoordinateText.command(point) : CoordinateText.quotedAxis(point, axis);
                    int length = CoordinateClipboard.SHARED.copy(point, axis, Runnable::run, Runnable::run,
                            () -> true, text -> clipboard.setClipboard(window, text),
                            () -> clipboard.getClipboard(window, null)).join();
                    assertEquals(expected.length(), length);
                    String actual = readSelection();
                    assertEquals(expected, actual);
                    var parsed = CoordinateText.paste(actual, base, axis);
                    var destination = axis == -1 ? point : new GameplayPosition(space,
                            axis == 0 ? point.x() : base.x(), axis == 1 ? point.y() : base.y(),
                            axis == 2 ? point.z() : base.z());
                    assertEquals(destination, parsed);
                    if (axis == -1) {
                        assertEquals(point, commandPoint(space, arguments(space, actual)));
                    } else {
                        axes[axis] = actual;
                        for (int cut : new int[]{1, actual.length() - 1, 255, 256, 65535, 65536, 65537}) {
                            if (cut >= actual.length()) continue;
                            int selected = axis;
                            String partial = actual.substring(0, cut);
                            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(partial, base, selected));
                            assertThrows(CommandSyntaxException.class,
                                    () -> StringArgumentType.string().parse(new StringReader(partial)));
                        }
                    }
                    System.out.println("Independent X11 clipboard axis " + axis + " characters " + length);
                }
                assertEquals(point, commandPoint(space, String.join(" ", axes)));
            }
            changedHighBytes(window, clipboard, base);
            productSelections(window, clipboard, pages.resolve("product-owners"));
            signedCrossings(window, clipboard);
            scaledChartSelections(window, clipboard);
            signedOwnerEdges(window, clipboard, pages.resolve("signed-owners"));
            endBoardEdges(window, clipboard);
            endCenterEdges(window, clipboard);
            reopenedBoard(window, clipboard, "board", "UNBOUND_BOARD_RECEIPTS");
            reopenedBoard(window, clipboard, "tagged_board", "UNBOUND_TAGGED_BOARD_RECEIPTS");
            pageEdges(window, clipboard, base);
            exportBoundary(window, clipboard, base);
            largeSelections(window, clipboard, base);
            placementDuringCopy(window, clipboard, pages, shortPoint, huge);
            inspectFilteredData(window, clipboard, base, shortPoint, huge);
            String run = System.getenv("UNBOUND_CLIPBOARD_RUN");
            if (run != null) System.out.println("Independent X11 run " + run);
        } finally {
            glfwTerminate();
        }
    }

    // A character with the right low byte would survive a lossy conversion and even the CRC.
    private static void changedHighBytes(long window, Clipboard clipboard, GameplayPosition base) throws Exception {
        var space = base.space();
        var point = CoordinateText.parse(space, "-13/3", "1e-200", "2^65538-1");
        int rejected = 0;
        for (int axis = 0; axis < 3; axis++) {
            String target = CoordinateText.quotedAxis(point, axis);
            assertTrue(target.startsWith("\"ub1_"));
            for (int selected : new int[]{axis, CoordinateClipboard.XYZ}) {
                String expected = selected == axis ? target : CoordinateText.command(point);
                int index = expected.indexOf(target) + target.length() - 2;
                String changed = expected.substring(0, index) + (char)(expected.charAt(index) + 256)
                        + expected.substring(index + 1);
                assertThrows(CompletionException.class, () -> CoordinateClipboard.SHARED.copy(point, selected,
                        Runnable::run, Runnable::run, () -> true, text -> {
                            assertEquals(expected, text);
                            clipboard.setClipboard(window, changed);
                        }, () -> clipboard.getClipboard(window, null)).join());
                String retained = readSelection();
                assertEquals(changed, retained);
                assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(retained, base, selected));
                String args = selected == axis ? arguments(space, CoordinateText.command(point)).replace(target, retained)
                        : arguments(space, retained);
                assertThrows(IllegalArgumentException.class, () -> commandPoint(space, args));
                rejected++;
            }
        }
        assertEquals(6, rejected);
        System.out.println("Independent X11 non-ASCII mutations rejected " + rejected);
    }

    // D2. The oracle uses expanded decimal digits. The writer uses only the
    // coordinate parser and its X11 round trips to select each saved record.
    private static void productSelections(long window, Clipboard clipboard, Path root) throws Exception {
        var space = new SpaceId("fixture:home");
        var config = new PagerConfig(0, 1, PagerConfig.Durability.SYNC, 11, CoordinateIdentity.COMPACT_NUMERIC);
        var magnitude = new BigInteger("1" + "0".repeat(4120));
        var keys = new java.util.ArrayList<LogicalChunkKey>();
        var forms = new String[]{"10^4120", "100^2060", "2^4120*5^4120"};
        int poses = 0;
        for (int pass = 0; pass < forms.length; pass++) {
            try (var store = new RegionColdStore(root, config)) {
                int index = 0;
                for (int sign : new int[]{-1, 1}) for (int delta : new int[]{-1, 1}) {
                    var v = magnitude.multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf(delta));
                    var expected = new GameplayPosition(space,
                            LogicalAxis.ofBlock(v.shiftLeft(9).add(BigInteger.valueOf(496)), ExactDecimal.parse("0.875")),
                            LogicalVerticalAxis.ofBlock(v.shiftLeft(11), ExactDecimal.parse("0.5")),
                            LogicalAxis.ofBlock(v.negate().shiftLeft(9), ExactDecimal.parse("0.25")));
                    String expr = "(" + sign + "*(" + forms[pass] + ")" + (delta > 0 ? "+1" : "-1") + ")";
                    var source = CoordinateText.parse(space, expr + "*512+496", expr + "*2048", expr + "*(-512)")
                            .offset(new PhysicalPosition(.875, .5, .25));
                    var selection = readSource(window, clipboard, expected, source, null);
                    var command = commandPoint(space, arguments(space, selection.command()));
                    var axes = selection.axes();
                    var read = LogicalSectionKey.containing(command).column().inStorageSlab(command.y().sector());
                    var write = LogicalSectionKey.containing(axes).column().inStorageSlab(axes.y().sector());
                    var key = new LogicalChunkKey(space, v.shiftLeft(5).add(BigInteger.valueOf(31)),
                            v.negate().shiftLeft(5)).inStorageSlab(ExactInteger.of(v));
                    assertEquals(key, read);
                    assertEquals(key, write);
                    if (pass == 0) {
                        keys.add(key);
                        assertTrue(store.read(read).isEmpty());
                    } else {
                        assertEquals(new StoredChunk(new byte[]{(byte) index, (byte) pass}, 11),
                                store.read(read).orElseThrow());
                    }
                    store.write(write, new byte[]{(byte) index, (byte) (pass + 1)}, 11);
                    index++;
                    poses++;
                }
            }
        }
        assertEquals(12, poses);
        assertEquals(4, keys.size());
        try (var store = new RegionColdStore(root, config)) {
            for (int i = 0; i < keys.size(); i++)
                assertEquals(new StoredChunk(new byte[]{(byte) i, 3}, 11), store.read(keys.get(i)).orElseThrow());
        }
        for (var suffix : new String[]{".owner", ".ubr"}) {
            try (var files = Files.walk(root)) {
                assertEquals(4L, files.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(suffix)).count());
            }
        }
        System.out.println("Independent X11 product positions " + poses + ", readbacks " + poses * 4 + ", owners 4");
    }

    // Same owners and opposite slots as PackagedStorageReplay. Sparse residuals
    // force binary clipboard encoding even for small floors.
    private static void signedOwnerEdges(long window, Clipboard clipboard, Path root) throws Exception {
        var space = new SpaceId("test:signed_owners");
        var config = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        record Sample(GameplayPosition point, LogicalChunkKey raw, StoredChunk marker, int slot) {}
        var samples = new java.util.ArrayList<Sample>();
        for (int bits : new int[]{7, 15, 23, 31}) for (int sign : new int[]{-1, 1}) {
            var edge = BigInteger.valueOf(sign).shiftLeft(bits);
            for (int delta = -1; delta <= 1; delta++) {
                var index = edge.add(BigInteger.valueOf(delta));
                var first = index.shiftLeft(9);
                var residual = ExactDecimal.parse("1e-" + index.abs());
                assertEquals(ExactInteger.of(index.abs()), residual.scaleExact());
                var owner = ExactInteger.of(index);
                for (int x : new int[]{0, 31}) {
                    var point = new GameplayPosition(space,
                            LogicalAxis.ofBlock(first.add(BigInteger.valueOf(16 * x)), residual),
                            LogicalVerticalAxis.ofBlock(index.shiftLeft(11), residual),
                            LogicalAxis.ofBlock(first.add(BigInteger.valueOf(16 * (31 - x))), residual));
                    // Construct the initial and final lookup without the clipboard or coordinate splitter.
                    var base = index.shiftLeft(5);
                    var raw = new LogicalChunkKey(space, base.add(BigInteger.valueOf(x)),
                            base.add(BigInteger.valueOf(31 - x))).inStorageSlab(owner);
                    var marker = new StoredChunk((index + "/" + x).getBytes(StandardCharsets.US_ASCII), 11);
                    samples.add(new Sample(point, raw, marker, x));
                }
            }
        }
        assertEquals(48, samples.size());
        try (var writer = new RegionColdStore(root, config)) {
            for (var sample : samples) writer.write(sample.raw(), sample.marker().payload(), 11);
        }
        var zero = CoordinateText.parse(space, "0", "0", "0");
        try (var editor = new RegionColdStore(root, config)) {
            for (var sample : samples) {
                var selection = readSource(window, clipboard, sample.point(), sample.point(), null);
                var whole = commandPoint(space, arguments(space, selection.command()));
                var fromCommand = LogicalSectionKey.containing(whole).column().inStorageSlab(whole.y().sector());
                var axes = selection.axes();
                var fromAxes = LogicalSectionKey.containing(axes).column().inStorageSlab(axes.y().sector());
                assertEquals(sample.raw(), fromCommand);
                assertEquals(sample.raw(), fromAxes);
                var owner = sample.raw().storageSlab();
                var address = fromAxes.regionAddress();
                assertEquals(new LogicalRegionKey(space, owner, owner, owner), address.region());
                assertEquals(sample.slot(), address.localX());
                assertEquals(31 - sample.slot(), address.localZ());
                assertEquals(sample.marker(), editor.read(fromCommand).orElseThrow());
                editor.write(fromAxes, selection.command().getBytes(StandardCharsets.UTF_8), 11);
            }
        }
        try (var reader = new RegionColdStore(root, config)) {
            for (var sample : samples) {
                var key = sample.raw();
                var saved = reader.read(key).orElseThrow();
                assertEquals(11, saved.worldgenVersion());
                var command = new String(saved.payload(), StandardCharsets.UTF_8);
                assertEquals(CoordinateText.command(sample.point()), command);
                assertEquals(sample.point(), CoordinateText.paste(command, zero, -1));
                assertEquals(sample.point(), commandPoint(space, arguments(space, command)));
                var column = new LogicalChunkKey(space, key.x(), key.z());
                assertTrue(reader.read(column).isEmpty());
                for (int sign : new int[]{-1, 1})
                    assertTrue(reader.read(column.inStorageSlab(key.storageSlab().add(ExactInteger.of(sign)))).isEmpty());
            }
        }
        for (var suffix : new String[]{".owner", ".ubr"}) {
            try (var paths = Files.walk(root)) {
                assertEquals(24L, paths.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(suffix)).count());
            }
        }
        System.out.println("Independent X11 signed owner positions " + samples.size());
        System.out.println("Reopened X11 edits " + samples.size() + " across 24 signed owners");
    }

    // Read the native selection into two parsers, then resolve it in both overlapping pages.
    private static void pageEdges(long window, Clipboard clipboard, GameplayPosition base) throws Exception {
        var space = base.space();
        int copies = 0;
        for (String name : new String[]{"1", "2^63", "10^4120", "10^(10^100)", "TREE(3)"}) {
            var magnitude = ExactInteger.parse(name);
            for (var sector : new ExactInteger[]{magnitude, magnitude.negate()}) {
                var horizontal = new SimulationOrigin(space, sector, sector.negate());
                var lower = new VerticalOrigin(sector, -1);
                var upper = lower.shiftedPages(1);
                for (int side : new int[]{-1, 1}) {
                    var point = GameplayPosition.capture(space, sector, lower, sector.negate(),
                            16 + side * .125, 256 + side * .25, -16 - side * .375);
                    var restored = base;
                    var axes = new String[3];
                    for (int axis = -1; axis <= 2; axis++) {
                        int length = CoordinateClipboard.SHARED.copy(point, axis, Runnable::run, Runnable::run,
                                () -> true, text -> clipboard.setClipboard(window, text),
                                () -> clipboard.getClipboard(window, null)).join();
                        String selection = readSelection();
                        assertEquals(length, selection.length());
                        if (axis < 0) {
                            assertEquals(point, commandPoint(space, arguments(space, selection)));
                            assertEquals(point, CoordinateText.paste(selection, base, axis));
                        } else {
                            axes[axis] = selection;
                            restored = CoordinateText.paste(selection, restored, axis);
                        }
                        copies++;
                    }
                    assertEquals(point, commandPoint(space, String.join(" ", axes)));
                    assertEquals(point, restored);
                    int x = side < 0 ? 15 : 16, z = side < 0 ? -16 : -17;
                    assertEquals(new PhysicalBlockPosition(x, side < 0 ? 255 : 256, z),
                            restored.projectBlock(horizontal, lower));
                    assertEquals(new PhysicalBlockPosition(x, side < 0 ? -1 : 0, z),
                            restored.projectBlock(horizontal, upper));
                }
            }
        }
        assertEquals(80, copies);
        System.out.println("Independent X11 chunk and page edge selections " + copies);
    }

    // Recreate the login poses independently from the compact side. When provided,
    // also verify the actual materialized writer's saved selections from P5.1.
    private static void signedCrossings(long window, Clipboard clipboard) throws Exception {
        var space = new SpaceId("unbound_test:crossing");
        var nether = new SpaceId("unbound:the_nether");
        String directory = System.getenv("UNBOUND_SIGNED_RECEIPTS");
        int route = 0;
        for (String edge : new String[]{"2^63", "2^4096", "10^4120", "2^65538"}) {
            for (int sign : new int[]{1, -1}) {
                int start = edge.equals("2^65538") ? -1 - sign : -1;
                var edgeBlock = ExactInteger.parse((sign < 0 ? "-" : "") + edge);
                var block = edgeBlock.add(ExactInteger.of(start));
                var point = GameplayPosition.blocks(space, block, block, block).offset(new PhysicalPosition(.25, 0, 0));
                String name = "Crossing" + route++;
                var local = checkSelection(window, clipboard, point, directory, name + ".coordinates");
                // All four edge magnitudes divide evenly. Scale the small binary
                // offsets separately, independently of the server's sector split.
                var eighth = edgeBlock.divide(ExactInteger.of(8));
                var scaled = GameplayPosition.blocks(nether, eighth, block, eighth)
                        .offset(new PhysicalPosition((start + .25) / 8, 0, start / 8.0));
                var down = checkSelection(window, clipboard, scaled, directory, name + ".nether");
                var magnitude = switch (edge) {
                    case "2^63" -> BigInteger.ONE.shiftLeft(63);
                    case "2^4096" -> BigInteger.ONE.shiftLeft(4096);
                    case "10^4120" -> BigInteger.TEN.pow(4120);
                    case "2^65538" -> BigInteger.ONE.shiftLeft(65536).multiply(BigInteger.valueOf(4)).subtract(BigInteger.ONE);
                    default -> throw new AssertionError(edge);
                };
                var boundary = sign < 0 ? magnitude.negate() : magnitude;
                signedOwner(local, boundary, -3, -4, -4, false);
                signedOwner(down, boundary, -3, -4, -4, true);
                assertEquals(local, PortalScaling.toOverworld(down, space));
                diagonalPaste(window, clipboard, local.offset(new PhysicalPosition(-.25, 0, 2)), boundary, nether);
            }
        }
        assertEquals(8, route);
        System.out.println("Independent X11 signed diagonal traces 8, positions 272, readbacks 1088");
    }

    // Synthetic local traversal on a named chart. No absolute owner is inferred.
    private static void scaledChartSelections(long window, Clipboard clipboard) throws Exception {
        var world = new SpaceId("unbound:overworld");
        var nether = new SpaceId("unbound:the_nether");
        var tree = ExactInteger.parse("TREE(3)");
        int poses = 0;
        for (int sign : new int[]{1, -1}) {
            var anchor = sign > 0 ? tree : tree.negate();
            var start = GameplayPosition.blocks(world, anchor, anchor, anchor.negate());
            var source = start;
            var scaled = PortalScaling.toNether(start, nether);
            var prev = new PhysicalPosition(0, 0, 0);
            var prevScaled = prev;
            for (int q : new int[]{-1, -2, -3, -4, -3, -2, -1, 0, 1, 2, 3, 4, 3, 2, 1, 0}) {
                var next = new PhysicalPosition(q / 4.0, q / 4.0, -q / 4.0);
                var nextScaled = new PhysicalPosition(q / 32.0, q / 4.0, -q / 32.0);
                source = checkSource(window, clipboard, start.offset(next),
                        source.movedByNativeDisplacement(prev, next), null);
                scaled = checkSource(window, clipboard, PortalScaling.toNether(source, nether),
                        scaled.movedByNativeDisplacement(prevScaled, nextScaled), null);
                assertEquals(source, PortalScaling.toOverworld(scaled, world));
                // Signed anchor is -sign modulo 128. Work in 1/32 block units.
                int units = Math.floorMod(q - 4 * sign, 16 * 32);
                var phase = GridMath.numericalPhase(scaled.x().absoluteBlock(), scaled.x().fraction(), 16);
                assertEquals(units / 32, phase.block());
                assertEquals(ExactDecimal.of(units % 32), phase.fraction().multiplySmall(32));
                prev = next;
                prevScaled = nextScaled;
                poses += 2;
            }
            assertEquals(start, source);
        }
        assertEquals(64, poses);
        System.out.println("Independent X11 scaled chart positions " + poses + ", readbacks " + poses * 4);
    }

    // Independent finite oracle. Arithmetic shifts implement floor even on the
    // negative side. X/Z are measured in quarters, or thirty-seconds in the Nether.
    private static void signedOwner(GameplayPosition point, BigInteger edge, int dx, int dy, int dz, boolean scaled) {
        var base = edge.shiftLeft(2);
        int bits = scaled ? 5 : 2;
        var x = base.add(BigInteger.valueOf(dx));
        var y = base.add(BigInteger.valueOf(dy));
        var z = base.add(BigInteger.valueOf(dz));
        var bx = x.shiftRight(bits);
        var by = y.shiftRight(2);
        var bz = z.shiftRight(bits);
        assertEquals(ExactInteger.of(bx), point.x().absoluteBlock());
        assertEquals(ExactInteger.of(by), point.y().absoluteBlock());
        assertEquals(ExactInteger.of(bz), point.z().absoluteBlock());
        assertEquals(ExactDecimal.of(x.mod(BigInteger.ONE.shiftLeft(bits))), point.x().fraction().multiplySmall(1 << bits));
        assertEquals(ExactDecimal.of(y.mod(BigInteger.valueOf(4))), point.y().fraction().multiplySmall(4));
        assertEquals(ExactDecimal.of(z.mod(BigInteger.ONE.shiftLeft(bits))), point.z().fraction().multiplySmall(1 << bits));
        assertEquals(ExactInteger.of(bx.shiftRight(17)), point.x().sector());
        assertEquals(ExactInteger.of(bz.shiftRight(17)), point.z().sector());
        // A placement query starts from the pasted sectors and local chunk.
        // The signed oracle starts from the original block, before sector splitting.
        int cx = point.x().block() / 16, cz = point.z().block() / 16;
        var origin = new SimulationOrigin(point.space(), point.x().sector(), point.z().sector());
        var grid = new GenerationStructureCell.Grid(origin);
        for (int spacing : new int[]{17, 27, 34, 4096}) {
            var cell = grid.containing(cx, cz, spacing);
            var size = BigInteger.valueOf(spacing);
            assertEquals(16 * (cx - bx.shiftRight(4).mod(size).intValueExact()), cell.physicalBlockX());
            assertEquals(16 * (cz - bz.shiftRight(4).mod(size).intValueExact()), cell.physicalBlockZ());
        }
        var slab = ExactInteger.of(by.shiftRight(11));
        assertEquals(slab, point.y().sector());
        var section = LogicalSectionKey.containing(point);
        assertEquals(new LogicalSectionKey(point.space(), bx.shiftRight(4), by.shiftRight(4), bz.shiftRight(4)), section);
        var address = section.column().inStorageSlab(point.y().sector()).regionAddress();
        var region = new LogicalRegionKey(point.space(), ExactInteger.of(bx.shiftRight(9)), ExactInteger.of(bz.shiftRight(9)), slab);
        assertEquals(region, address.region());
        assertEquals(bx.shiftRight(4).mod(BigInteger.valueOf(32)), BigInteger.valueOf(address.localX()));
        assertEquals(bz.shiftRight(4).mod(BigInteger.valueOf(32)), BigInteger.valueOf(address.localZ()));
        assertEquals(LogicalAnvilAddress.regionDigest(region, CoordinateIdentity.COMPACT_NUMERIC),
                LogicalAnvilAddress.regionDigest(address.region(), CoordinateIdentity.COMPACT_NUMERIC));
    }

    // Synthetic displacement trace. Each next step continues from the actual pasted
    // axes. The real signed GameTest supplies separate, stationary login receipts.
    private static void diagonalPaste(long window, Clipboard clipboard, GameplayPosition start, BigInteger edge,
                                      SpaceId nether) throws Exception {
        var point = start;
        var previous = new PhysicalPosition(-1, -1, 1);
        for (int i = 0; i <= 16; i++) {
            int q = 4 - Math.abs(8 - i);
            var next = new PhysicalPosition(q * .25, q * .25, -q * .25);
            point = point.movedByNativeDisplacement(previous, next);
            previous = next;
            point = checkSource(window, clipboard, point, point, null);
            signedOwner(point, edge, q, q, -q, false);
            var down = PortalScaling.toNether(point, nether);
            down = checkSource(window, clipboard, down, down, null);
            signedOwner(down, edge, q, q, -q, true);
            assertEquals(point, PortalScaling.toOverworld(down, start.space()));
        }
        assertEquals(start, point);
    }


    // Chunk -64 starts at -1024. Chunk +64 ends just before +1040.
    // Every distant control has the same low sector word as the real center.
    private static void endCenterEdges(long window, Clipboard clipboard) throws Exception {
        var space = new SpaceId("unbound:the_end");
        int poses = 0;
        for (String name : new String[]{"0", "2^32", "2^4096", "10^(10^100)"}) {
            var magnitude = ExactInteger.parse(name);
            for (int sign : new int[]{-1, 1}) for (boolean alongX : new boolean[]{false, true}) {
                var sector = sign > 0 ? magnitude : magnitude.negate();
                var sx = alongX ? sector : ExactInteger.ZERO;
                var sz = alongX ? ExactInteger.ZERO : sector;
                int edge = sign < 0 ? -1024 : 1040;
                var previous = new PhysicalPosition(alongX ? edge : .5, 64.125, alongX ? .5 : edge);
                var start = GameplayPosition.capture(space, sx, ExactInteger.ZERO, sz, previous.x(), previous.y(), previous.z());
                var point = start;
                for (int q : new int[]{-1, 0, 1, 0, -1, 0}) {
                    double v = edge + q * .25;
                    var next = new PhysicalPosition(alongX ? v : .5, 64.125, alongX ? .5 : v);
                    point = point.movedByNativeDisplacement(previous, next);
                    previous = next;
                    point = checkSource(window, clipboard, point, point, null);
                    boolean center = name.equals("0") && (sign < 0 ? q >= 0 : q < 0);
                    for (int shift = -1; shift <= 1; shift++) {
                        var frame = new SimulationOrigin(space, sx.add(ExactInteger.of(shift)), sz.subtract(ExactInteger.of(shift)));
                        var page = new VerticalOrigin(ExactInteger.ZERO, shift);
                        var block = point.projectBlock(frame, page);
                        assertEquals(new PhysicalPosition(next.x() - shift * 131072, next.y() - shift * 256,
                                next.z() + shift * 131072), point.project(frame.sectorX(), page, frame.sectorZ()));
                        var projection = new EndGenerationAddress.Projection(frame);
                        assertEquals(center, projection.centralBiome(Math.floorDiv(block.x(), 4), Math.floorDiv(block.z(), 4)));
                        assertEquals(name.equals("0"), projection.nativeIsland(block.x(), block.z()).isPresent());
                    }
                    poses++;
                }
                assertEquals(start, point);
            }
        }
        assertEquals(96, poses);
        System.out.println("Independent X11 End center positions " + poses + ", readbacks " + poses * 4);
    }

    // Each step continues from pasted axes. P is a power of ten, so P mod 3 = 1
    // independently of the grid implementation, even for the compact exponent.
    private static void endBoardEdges(long window, Clipboard clipboard) throws Exception {
        var space = new SpaceId("foreign:moon");
        int poses = 0;
        for (var name : new String[]{"10^2", "10^4120", "10^(10^100)"}) {
            for (int sign : new int[]{-1, 1}) {
                var sector = ExactInteger.parse(name).multiply(ExactInteger.of(sign));
                var chunks = ExactInteger.parse("8192*" + name).multiply(ExactInteger.of(sign));
                var regions = ExactInteger.parse("256*" + name).multiply(ExactInteger.of(sign));
                for (int edge : new int[]{0, 256}) {
                    var previous = new PhysicalPosition(-.25, edge - .25, -.25);
                    var start = GameplayPosition.capture(space, sector, ExactInteger.ZERO, sector.add(ExactInteger.ONE),
                            previous.x(), previous.y(), previous.z());
                    var point = start;
                    for (int q : new int[]{-1, 0, 1, 0, -1}) {
                        var next = new PhysicalPosition(q * .25, edge + q * .25, q * .25);
                        point = point.movedByNativeDisplacement(previous, next);
                        previous = next;
                        point = checkSource(window, clipboard, point, point, null);
                        int borrow = q < 0 ? -1 : 0;
                        var expected = new LogicalSectionKey(space, chunks.add(ExactInteger.of(borrow)),
                                ExactInteger.of(edge / 16 + borrow), chunks.add(ExactInteger.of(8192 + borrow)));
                        var section = LogicalSectionKey.containing(point);
                        assertEquals(expected, section);
                        var address = section.column().inStorageSlab(point.y().sector()).regionAddress();
                        var slab = ExactInteger.of(borrow < 0 && edge == 0 ? -1 : 0);
                        assertEquals(new LogicalRegionKey(space, regions.add(ExactInteger.of(borrow)),
                                regions.add(ExactInteger.of(256 + borrow)), slab), address.region());
                        assertEquals(borrow < 0 ? 31 : 0, address.localX());
                        assertEquals(borrow < 0 ? 31 : 0, address.localZ());
                        int cell = Math.floorMod((2 * sign + 1) * 8192 + 2 * borrow, 3);
                        for (int shift = -1; shift <= 1; shift++) {
                            var frame = new SimulationOrigin(space, sector.add(ExactInteger.of(shift)),
                                    sector.add(ExactInteger.of(1 - shift)));
                            var page = new VerticalOrigin(ExactInteger.ZERO, shift);
                            assertEquals(new PhysicalPosition(next.x() - shift * 131072, next.y() - shift * 256,
                                    next.z() + shift * 131072), point.project(frame.sectorX(), page, frame.sectorZ()));
                            var block = point.projectBlock(frame, page);
                            assertEquals(cell, new CheckerboardGrid(frame, 0, 3).index(
                                    Math.floorDiv(block.x(), 4), Math.floorDiv(block.z(), 4)));
                        }
                        poses++;
                    }
                    assertEquals(start, point);
                }
            }
        }
        assertEquals(60, poses);
        System.out.println("Independent X11 End board positions " + poses + ", readbacks " + poses * 4);
    }

    // Reconstruct the writer and eight reader poses from the authored route, including
    // the Z sector displacement. Scale the quarter steps separately from P/8.
    private static void reopenedBoard(long window, Clipboard clipboard, String path, String variable) throws Exception {
        var space = new SpaceId("unbound_test:valley/" + path);
        var nether = new SpaceId("unbound:the_nether");
        String directory = System.getenv(variable);
        var p = ExactInteger.parse("10^(10^100)");
        var eighth = ExactInteger.parse("125*10^(10^100-3)");
        var y = p.add(ExactInteger.of(80));
        var start = GameplayPosition.blocks(space, p, y, p.negate().add(ExactInteger.of(131080)));
        var scaled = GameplayPosition.blocks(nether, eighth, y, eighth.negate().add(ExactInteger.of(16385)));
        for (int step = 0; step <= 8; step++) {
            double dx = -Math.min(step, 8 - step) * .25;
            String name = path + "-" + step;
            var local = checkSelection(window, clipboard, start.offset(new PhysicalPosition(dx, 0, 0)), directory, name + ".coordinates");
            var down = checkSelection(window, clipboard, scaled.offset(new PhysicalPosition(dx / 8, 0, 0)), directory, name + ".nether");
            assertEquals(local, PortalScaling.toOverworld(down, space));
            int west = Math.min(step, 8 - step);
            boardOwner(local, west, false);
            boardOwner(down, west, true);
        }
    }

    // For P = 10^e, construct P/2^k as 5^k * 10^(e-k) without the grid splitter.
    private static ExactInteger dividedMagnitude(int k) {
        return ExactInteger.parse(java.math.BigInteger.valueOf(5).pow(k) + "*10^(10^100-" + k + ")");
    }

    private static void boardOwner(GameplayPosition point, int west, boolean scaled) {
        int shift = scaled ? 3 : 0;
        int denominator = 4 << shift;
        var borrow = west == 0 ? ExactInteger.ZERO : ExactInteger.ONE;
        assertEquals(ExactDecimal.of(Math.floorMod(-west, denominator)), point.x().fraction().multiplySmall(denominator));
        var chunks = dividedMagnitude(4 + shift);
        var expected = new LogicalSectionKey(point.space(), chunks.subtract(borrow),
                dividedMagnitude(4).add(ExactInteger.of(5)), chunks.negate().add(ExactInteger.of(8192 >> shift)));
        var actual = LogicalSectionKey.containing(point);
        assertEquals(expected, actual);
        var slab = dividedMagnitude(11);
        assertEquals(slab, point.y().sector());
        var address = actual.column().inStorageSlab(point.y().sector()).regionAddress();
        var regions = dividedMagnitude(9 + shift);
        var region = new LogicalRegionKey(point.space(), regions.subtract(borrow),
                regions.negate().add(ExactInteger.of(256 >> shift)), slab);
        assertEquals(region, address.region());
        assertEquals(west == 0 ? 0 : 31, address.localX());
        assertEquals(0, address.localZ());
        assertEquals(LogicalAnvilAddress.regionDigest(region, CoordinateIdentity.COMPACT_NUMERIC),
                LogicalAnvilAddress.regionDigest(address.region(), CoordinateIdentity.COMPACT_NUMERIC));
    }

    private static GameplayPosition checkSelection(long window, Clipboard clipboard, GameplayPosition point,
                                                   String directory, String name) throws Exception {
        var saved = directory == null ? null : Files.readAllLines(Path.of(directory, name));
        if (saved != null) assertEquals(4, saved.size());
        var restored = checkSource(window, clipboard, point, point, saved);
        if (saved != null) {
            var zero = CoordinateText.parse(point.space(), "0", "0", "0");
            restored = checkSource(window, clipboard, point, CoordinateText.paste(saved.get(0), zero, -1), saved);
        }
        System.out.println("Independent X11 " + name + " XYZ and axes, server receipts " + (saved != null));
        return restored;
    }

    private static GameplayPosition checkSource(long window, Clipboard clipboard, GameplayPosition point,
                                                GameplayPosition source, java.util.List<String> saved) throws Exception {
        return readSource(window, clipboard, point, source, saved).axes();
    }

    private record Readback(String command, GameplayPosition axes) {}

    private static Readback readSource(long window, Clipboard clipboard, GameplayPosition point,
                                       GameplayPosition source, java.util.List<String> saved) throws Exception {
        assertEquals(point, source);
        var space = point.space();
        var zero = CoordinateText.parse(space, "0", "0", "0");
        var axes = new String[3];
        String command = null;
        var restored = zero;
        var writer = zero;
        for (int axis = -1; axis < 3; axis++) {
            int length = CoordinateClipboard.SHARED.copy(source, axis, Runnable::run, Runnable::run,
                    () -> true, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null)).join();
            String actual = readSelection();
            assertEquals(length, actual.length());
            assertEquals(axis < 0 ? CoordinateText.command(source) : CoordinateText.quotedAxis(source, axis), actual);
            if (axis < 0) {
                command = actual;
                assertEquals(point, CoordinateText.paste(actual, zero, axis));
                assertEquals(point, commandPoint(space, arguments(space, actual)));
                if (saved != null) assertEquals(point, commandPoint(space, arguments(space, saved.get(0))));
            } else {
                axes[axis] = actual;
                restored = CoordinateText.paste(actual, restored, axis);
                if (saved != null) {
                    writer = CoordinateText.paste(saved.get(axis + 1), writer, axis);
                    assertEquals(writer, restored);
                }
            }
            int selected = axis;
            var clipped = actual.substring(0, length - 1);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(clipped, zero, selected));
            assertThrows(CommandSyntaxException.class, () -> {
                if (selected < 0) commandPoint(space, arguments(space, clipped));
                else StringArgumentType.string().parse(new StringReader(clipped));
            });
        }
        assertEquals(point, restored);
        assertEquals(point, commandPoint(space, String.join(" ", axes)));
        return new Readback(command, restored);
    }

    private static void exportBoundary(long window, Clipboard clipboard, GameplayPosition base) throws Exception {
        // Vary only the dimension suffix to set the complete command length to the exact byte.
        var point = CoordinateText.parse(base.space(), "-13/3", "-10^(10^100)+1", "4." + "12".repeat(2040));
        int fixed = CoordinateText.command(point).length();
        assertTrue(fixed < 65535 && fixed > 64000, "Keep the coordinate itself near the export boundary");
        for (int length : new int[]{65535, 65536, 65537}) {
            var space = new SpaceId(base.space().value() + "x".repeat(length - fixed));
            var expected = new GameplayPosition(space, point.x(), point.y(), point.z());
            int written = CoordinateClipboard.SHARED.copy(expected, CoordinateClipboard.XYZ,
                    Runnable::run, Runnable::run, () -> true, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null)).join();
            assertEquals(length, written);
            String actual = readSelection();
            assertEquals(CoordinateText.command(expected), actual);
            assertEquals(length, actual.getBytes(StandardCharsets.UTF_8).length);
            assertEquals(expected, CoordinateText.paste(actual, base, 0));
            String arguments = arguments(space, actual);
            assertEquals(expected, commandPoint(space, arguments));
            String clipped = actual.substring(0, length - 1);
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(clipped, base, 0));
            assertThrows(CommandSyntaxException.class, () -> commandPoint(space, arguments(space, clipped)));
            System.out.println("Independent X11 command and parser round trip at " + length + " bytes");
        }
    }

    private static String arguments(SpaceId space, String command) {
        String prefix = "/execute in " + space.value() + " run unbound tp ";
        assertTrue(command.startsWith(prefix));
        return command.substring(prefix.length());
    }

    // Exercise large real selections with coordinate data, independently of the writer's own GLFW readback.
    private static void largeSelections(long window, Clipboard clipboard, GameplayPosition base) throws Exception {
        var space = base.space();
        String prefix = CoordinateText.quotedAxis(base, 0) + " " + CoordinateText.quotedAxis(base, 1) + " ";
        for (int threshold : new int[]{256 * 1024, 1024 * 1024}) {
            var expected = CoordinateText.parse(space, "-TREE(3)/8-1", "-13/3", "4." + "12".repeat(threshold / 30));
            for (int axis : new int[]{2, CoordinateClipboard.XYZ}) {
                int written = CoordinateClipboard.SHARED.copy(expected, axis, Runnable::run, Runnable::run,
                        () -> true, text -> clipboard.setClipboard(window, text),
                        () -> clipboard.getClipboard(window, null)).join();
                assertTrue(written > threshold, "Increase the alternating decimal fixture");
                String actual = readSelection();
                assertEquals(written, actual.length());
                boolean single = axis == 2;
                assertEquals(single ? CoordinateText.quotedAxis(expected, 2) : CoordinateText.command(expected), actual);
                var destination = single ? new GameplayPosition(space, base.x(), base.y(), expected.z()) : expected;
                assertEquals(destination, CoordinateText.paste(actual, base, axis));
                String args = single ? prefix + actual : arguments(space, actual);
                assertEquals(destination, commandPoint(space, args));
                String partial = actual.substring(0, threshold);
                assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(partial, base, axis));
                assertThrows(CommandSyntaxException.class, () -> commandPoint(space,
                        single ? prefix + partial : arguments(space, partial)));
                System.out.println("Independent X11 large selection axis " + axis + " characters " + written);
            }
        }
    }

    private static GameplayPosition commandPoint(SpaceId space, String arguments) throws CommandSyntaxException {
        var reader = new StringReader(arguments);
        var argument = StringArgumentType.string();
        String x = argument.parse(reader);
        reader.expect(' ');
        String y = argument.parse(reader);
        reader.expect(' ');
        String z = argument.parse(reader);
        assertFalse(reader.canRead());
        return CoordinateText.parse(space, x, y, z);
    }

    private static void placementDuringCopy(long window, Clipboard clipboard, Path pages,
            GameplayPosition previous, GameplayPosition arrived) throws Exception {
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(pages));
        var hud = new ClientHud<Object>(new HudPageReceiverWorker(receiver, Runnable::run), Runnable::run);
        var handler = new Object();
        var queued = new ArrayDeque<Runnable>();
        try (var first = new HudPageTransport.Sender(new LogicalHudPacket(previous));
             var second = new HudPageTransport.Sender(new LogicalHudPacket(arrived))) {
            hud.local(handler, new HudPageTransport.Local(first.id(), 0, 0, 0));
            while (hud.position() == null) hud.page(handler, first.next(), () -> handler, () -> {});
            var origin = hud.origin(handler, previous.space().value());
            var pending = CoordinateClipboard.SHARED.copy(hud.position().position(), CoordinateClipboard.XYZ,
                    Runnable::run, queued::add, () -> hud.origin(handler, previous.space().value()) == origin,
                    text -> clipboard.setClipboard(window, text), () -> clipboard.getClipboard(window, null));
            assertTrue(hud.invalidate(handler, new HudPageTransport.Placement(first.id(), null)));
            clipboard.setClipboard(window, "intervening text");
            hud.local(handler, new HudPageTransport.Local(second.id(), 0, 0, 0));
            while (hud.position() == null) hud.page(handler, second.next(), () -> handler, () -> {});
            var corrected = hud.origin(handler, arrived.space().value());
            var retry = CoordinateClipboard.SHARED.copy(hud.position().position(), CoordinateClipboard.XYZ,
                    Runnable::run, queued::add, () -> hud.origin(handler, arrived.space().value()) == corrected,
                    text -> clipboard.setClipboard(window, text), () -> clipboard.getClipboard(window, null));
            assertFalse(retry.isDone());
            queued.remove().run();
            assertTrue(pending.isCompletedExceptionally());
            assertEquals("intervening text", readSelection());
            queued.remove().run();
            assertEquals(CoordinateText.command(arrived).length(), retry.join());
            var actual = readSelection();
            assertEquals(CoordinateText.command(arrived), actual);
            assertEquals(arrived, CoordinateText.paste(actual, previous, 0));
            System.out.println("Independent X11 corrected view copied without waiting for stale write " + actual.length());
            clipboard.setClipboard(window, "intervening text");
            assertFalse(hud.invalidate(handler, new HudPageTransport.Placement(first.id(), null)));
            var target = hud.position().position();
            assertEquals(arrived, target);
            var nbt = new NbtCompound();
            nbt.putString("Label", "round-trip");
            nbt.putString("Pos", "discard");
            String action = InspectionClipboard.entityAction("minecraft:armor_stand", nbt);
            String inspected = CoordinateText.inspect(target, action);
            // The first NBT reply finished formatting. Hold its native write until after a new selection.
            var writer = CoordinateClipboard.SHARED;
            var hit = new BlockHitResult(Vec3d.ZERO, Direction.UP, BlockPos.ORIGIN, false);
            var attempt = writer.publish(InspectionClipboard.begin(writer, hit).orElseThrow(), () -> inspected,
                    Runnable::run, queued::add, () -> true, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null));
            var miss = BlockHitResult.createMissed(Vec3d.ZERO, Direction.UP, BlockPos.ORIGIN);
            assertTrue(InspectionClipboard.begin(writer, miss).isEmpty());
            queued.remove().run();
            assertTrue(attempt.isCompletedExceptionally());
            assertEquals("intervening text", readSelection());
            System.out.println("Independent X11 clipboard unchanged after a missed inspection");
            var workers = new ArrayDeque<Runnable>();
            var formatted = new java.util.concurrent.atomic.AtomicBoolean();
            var retired = writer.publish(writer.query(), () -> {
                formatted.set(true);
                return CoordinateText.inspect(target, "setblock ~ ~ ~ minecraft:stone");
            }, workers::add, queued::add, () -> true, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null));
            var manual = writer.copy(target, CoordinateClipboard.XYZ, workers::add, queued::add,
                    () -> hud.position() != null, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null));
            workers.remove().run();
            queued.remove().run();
            assertFalse(formatted.get());
            assertTrue(retired.isCompletedExceptionally());
            assertEquals("intervening text", readSelection());
            workers.remove().run();
            queued.remove().run();
            assertTrue(manual.join() > 65536);
            String replacement = readSelection();
            assertEquals(CoordinateText.command(target), replacement);
            assertEquals(target, CoordinateText.paste(replacement, previous, 0));
            assertTrue(workers.isEmpty() && queued.isEmpty());
            System.out.println("Independent X11 skipped retired formatter and verified exact replacement");
            clipboard.setClipboard(window, "intervening text");
            var block = writer.publish(writer.query(),
                    () -> CoordinateText.inspect(previous, "setblock ~ ~ ~ minecraft:stone"),
                    Runnable::run, queued::add, () -> true, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null));
            var entity = writer.publish(writer.query(), () -> inspected, Runnable::run, queued::add,
                    () -> hud.position() != null, text -> clipboard.setClipboard(window, text),
                    () -> clipboard.getClipboard(window, null));
            queued.remove().run();
            assertTrue(block.isCompletedExceptionally());
            assertEquals("intervening text", readSelection());
            queued.remove().run();
            assertEquals(inspected.length(), entity.join());
            assertTrue(queued.isEmpty());
            var read = readSelection();
            assertEquals(inspected, read);
            assertFalse(read.contains("discard"));
            assertEquals(target, CoordinateText.paste(read, previous, 2));
            System.out.println("Independent X11 stale placement and superseded block rejected, entity inspection characters " + read.length());
        }
    }

    private static void inspectFilteredData(long window, Clipboard clipboard, GameplayPosition base,
            GameplayPosition shortPoint, GameplayPosition huge) throws Exception {
        var nbt = new NbtCompound();
        nbt.putString("Label", "A\0B\n  \u00a7a\t\\u0000\ud83e\udd8a");
        for (var point : new GameplayPosition[]{shortPoint, huge}) {
            String action = InspectionClipboard.entityAction("minecraft:armor_stand", nbt);
            var writer = CoordinateClipboard.SHARED;
            int length = writer.publish(writer.query(), () -> CoordinateText.inspect(point, action),
                    Runnable::run, Runnable::run, () -> true, value -> clipboard.setClipboard(window, value),
                    () -> clipboard.getClipboard(window, null)).join();
            String actual = readSelection();
            assertEquals(length, actual.length());
            assertEquals(CoordinateText.inspect(point, action), actual);
            assertEquals(point, CoordinateText.paste(actual, base, 2));
            var reader = new StringReader(actual.substring(actual.indexOf("\"summon ")));
            String restored = CoordinateText.parseInspectionAction(reader.readQuotedString());
            assertFalse(reader.canRead());
            assertEquals(action, restored);
            assertEquals(nbt, StringNbtReader.parse(restored.substring(restored.indexOf('{'))));
            System.out.println("Independent X11 inspection with control characters and literal escapes " + length);
        }
    }

    private static String readSelection() throws Exception {
        var file = Files.createTempFile("unbound-xclip-", ".txt");
        try {
            var reader = new ProcessBuilder("xclip", "-selection", "clipboard", "-out")
                    .redirectOutput(file.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try {
                long start = System.nanoTime();
                while (!reader.waitFor(5, TimeUnit.MILLISECONDS)) {
                    glfwPollEvents();
                    if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(10)) fail("Clipboard timed out");
                }
                assertEquals(0, reader.exitValue());
                return Files.readString(file, StandardCharsets.UTF_8);
            } finally {
                if (reader.isAlive()) reader.destroyForcibly();
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
