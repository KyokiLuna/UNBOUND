package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.PagerConfig;
import dev.kyoki.unbound.pager.RegionColdStore;
import dev.kyoki.unbound.pager.StoredChunk;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.class_1923; // ChunkPos, Minecraft 1.20.1 intermediary
import net.minecraft.class_2487; // NbtCompound
import net.minecraft.class_2489; // NbtDouble
import net.minecraft.class_2499; // NbtList
import net.minecraft.class_2507; // NbtIo
import net.minecraft.class_2960; // Identifier

/** Standalone storage checks. Each writer and reader runs in a separate JVM. */
public final class PackagedStorageReplay {
    private static final String[] DIMENSIONS = {"overworld", "the_nether", "the_end"};

    public static void main(String[] args) throws Exception {
        Path loaded = Path.of(UnboundStorage.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isSameFile(loaded, Path.of(args[2]))) throw new AssertionError("Wrong mod on classpath");
        System.out.println("Mod source " + loaded);
        if (args[0].equals("write-owners") || args[0].equals("verify-owners")) {
            signedOwners(Path.of(args[1]), args[0].equals("write-owners"));
            return;
        }
        boolean write = args[0].equals("write");
        if (!write && !args[0].equals("verify")) throw new IllegalArgumentException("Expected write or verify");
        Path root = Path.of(args[1]);
        var level = root.resolve("level.dat").toFile();
        if (write) {
            Files.createDirectory(root);
            Files.createFile(root.resolve("session.lock"));
            var fixture = new class_2487();
            fixture.method_10582("Fixture", "storage only");
            class_2507.method_30614(fixture, level);
        }
        if (!class_2507.method_30613(level).method_10558("Fixture").equals("storage only"))
            throw new AssertionError("Unexpected metadata");
        for (String dimension : DIMENSIONS) {
            var dir = root.resolve("dimensions/unbound").resolve(dimension);
            var space = new SpaceId("unbound:" + dimension);
            var huge = ExactInteger.parse("10^(10^100)");
            var displacement = dimension.equals("the_end") ? huge.negate() : huge;
            var expected = dimension.equals("overworld") ? FrameState.zero(space)
                    : new FrameState(new SimulationOrigin(space, displacement, displacement.negate()), displacement);
            if (write) {
                CoordinateIdentityStorage.enroll(dir, CoordinateIdentity.COMPACT_NUMERIC);
                SectionStorageFormat.enableCompactSlabs(dir, -2032, 4064);
                // Empty, offline fixture. No active stores or engine rebase.
                if (!expected.isZero()) FrameRegistry.forDimension(dir, space).commit(expected);
            } else {
                Reader.enroll(dir, space);
            }
            for (String kind : new String[]{"region", "entities", "poi"}) {
                try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                    if (!store.captureFrame().equals(expected)) throw new AssertionError("Wrong logical frame " + space);
                    for (int x : new int[]{-4096, -1, 0, 2048}) {
                        var pos = new class_1923(x, 3 - x);
                        String marker = dimension + "/" + kind + "/" + x;
                        if (write) store.write(pos, payload(kind, x, 3 - x, marker));
                        var saved = store.read(pos);
                        if (!payload(kind, x, 3 - x, marker).equals(saved))
                            throw new AssertionError("Lost or aliased payload " + marker);
                        if (!expected.isZero() && store.readCaptured(FrameState.zero(space), pos) != null)
                            throw new AssertionError("Remote payload visible at zero");
                        // Read the same stored address from both adjacent horizontal frames.
                        // A different vertical slab must never return this payload.
                        for (int sign : new int[]{-1, 1}) {
                            var delta = ExactInteger.of(sign);
                            var shifted = expected.moved(delta, delta.negate(), ExactInteger.ZERO);
                            int offset = sign * FrameConstants.SECTOR_CHUNKS;
                            int cx = x - offset, cz = 3 - x + offset;
                            var translated = store.readCaptured(shifted, new class_1923(cx, cz));
                            if (!payload(kind, cx, cz, marker).equals(translated))
                                throw new AssertionError("Incorrect translated positions " + marker + " in " + translated);
                            if (store.readCaptured(expected.moved(ExactInteger.ZERO, ExactInteger.ZERO, delta), pos) != null)
                                throw new AssertionError("Leaked payload across vertical slabs " + marker);
                        }
                        if (!saved.equals(store.read(pos))) throw new AssertionError("Changed original " + marker);
                    }
                    System.out.println(dimension + "/" + kind + " matched 4 payloads");
                }
            }
        }
    }

    // Use the public cold store shared with 5.7.8. Each region and slab index
    // crosses a signed byte boundary. Two opposite slots force the same owner.
    private static void signedOwners(Path root, boolean write) throws Exception {
        var space = new SpaceId("test:signed_owners");
        var config = new PagerConfig(0, 1, PagerConfig.Durability.BATCH, 11, CoordinateIdentity.COMPACT_NUMERIC);
        int records = 0;
        try (var store = new RegionColdStore(root, config)) {
            for (int bits : new int[]{7, 15, 23, 31}) for (int sign : new int[]{-1, 1}) {
                var edge = BigInteger.valueOf(sign).shiftLeft(bits);
                for (int delta = -1; delta <= 1; delta++) {
                    var index = edge.add(BigInteger.valueOf(delta));
                    var first = index.shiftLeft(5);
                    for (int x : new int[]{0, 31}) {
                        var column = new LogicalChunkKey(space, first.add(BigInteger.valueOf(x)),
                                first.add(BigInteger.valueOf(31 - x)));
                        var key = column.inStorageSlab(ExactInteger.of(index));
                        var marker = (index + "/" + x).getBytes(StandardCharsets.US_ASCII);
                        if (write) store.write(key, marker, 11);
                        if (!new StoredChunk(marker, 11).equals(store.read(key).orElseThrow()))
                            throw new AssertionError("Wrong signed owner or slot " + key);
                        if (store.read(column).isPresent()
                                || store.read(column.inStorageSlab(ExactInteger.of(index.add(BigInteger.ONE)))).isPresent())
                            throw new AssertionError("Payload escaped its slab " + key);
                        records++;
                    }
                }
            }
        }
        System.out.println("signed owners matched " + records + " payloads");
    }

    /** Construct expected NBT from the destination chunk, independently of storage translation. */
    private static class_2487 payload(String kind, int cx, int cz, String marker) {
        var body = new class_2487();
        body.method_10582("Fixture", marker);
        var item = new class_2487();
        var list = new class_2499();
        list.add(item);
        int x = 16 * cx + 1, z = 16 * cz + 15;
        switch (kind) {
            case "region" -> {
                body.method_10569("xPos", cx);
                body.method_10569("zPos", cz);
                item.method_10569("x", x);
                item.method_10569("y", 64);
                item.method_10569("z", z);
                item.method_10569("t", 83);
                body.method_10566("block_ticks", list);
            }
            case "entities" -> {
                body.method_10539("Position", new int[]{cx, cz});
                var position = new class_2499();
                for (double coordinate : new double[]{x + .125, 64.5, z + .875})
                    position.add(class_2489.method_23241(coordinate));
                item.method_10566("Pos", position);
                body.method_10566("Entities", list);
            }
            case "poi" -> {
                item.method_10539("pos", new int[]{x, 64, z});
                var section = new class_2487();
                section.method_10566("Records", list);
                var sections = new class_2487();
                sections.method_10566("4", section);
                body.method_10566("Sections", sections);
            }
            default -> throw new AssertionError(kind);
        }
        return body;
    }

    // Load the new API only in the candidate JVM. The 5.7.8 writer uses its original routing.
    private static class Reader {
        static void enroll(Path dir, SpaceId space) throws Exception {
            var selected = UnboundDimensions.bind(dir, new class_2960(space.value()), true, "", true, () -> {
                CoordinateIdentityStorage.enroll(dir, CoordinateIdentity.COMPACT_NUMERIC, true);
                SectionStorageFormat.enableCompactSlabs(dir, -2032, 4064);
            });
            if (selected != UnboundDimensions.Density.PACKAGED_V11) throw new AssertionError(selected);
        }
    }
}
