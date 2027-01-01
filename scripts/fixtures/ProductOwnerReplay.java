package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

/** D2. Run each stage in a fresh JVM against a production JAR and disposable stores. */
public final class ProductOwnerReplay {
    private static final SpaceId HOME = new SpaceId("fixture:home");
    private static final SpaceId OTHER = new SpaceId("fixture:other");
    private static final BigInteger ORACLE = new BigInteger("1" + "0".repeat(4120));
    private static final int VERSION = 11;

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void expect(RegionColdStore store, LogicalChunkKey key, int marker) throws IOException {
        var row = store.read(key).orElseThrow(() -> new AssertionError("Missing record " + marker));
        require(row.equals(new StoredChunk(new byte[]{(byte) marker}, VERSION)), "Unexpected payload " + marker);
        require(store.openRegionCount() == 1, "More than one log resident");
    }

    private static LogicalChunkKey key(ExactInteger base, int sign, int offset) {
        var v = (sign < 0 ? base.negate() : base).add(ExactInteger.of(offset));
        return new LogicalRegionKey(HOME, v, v.negate(), v).chunk(31, 0);
    }

    private static void compact(Path root, boolean collide, String action, List<ExactInteger> forms)
            throws IOException {
        var config = new PagerConfig(0, 1, PagerConfig.Durability.SYNC, VERSION, CoordinateIdentity.COMPACT_NUMERIC);
        var paths = new HashSet<Path>();
        var flipped = ExactInteger.parse("2^4121*5^4120");
        require(flipped.toBigIntegerExact().equals(ORACLE.shiftLeft(1)), "Changed exponent");
        int id = 0;
        try (var store = collide ? new RegionColdStore(root, config, unused -> "ca".repeat(32))
                                 : new RegionColdStore(root, config)) {
            for (int sign : new int[]{-1, 1}) for (int offset : new int[]{-1, 1}) {
                var aliases = forms.stream().map(v -> key(v, sign, offset)).toList();
                var target = aliases.get(0);
                var expected = ORACLE.multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf(offset));
                for (var alias : aliases) {
                    require(alias.equals(target) && alias.hashCode() == target.hashCode(), "Unequal aliases");
                    require(alias.x().toBigIntegerExact().equals(expected.shiftLeft(5).add(BigInteger.valueOf(31)))
                            && alias.z().toBigIntegerExact().equals(expected.negate().shiftLeft(5))
                            && alias.storageSlab().toBigIntegerExact().equals(expected), "Signed displacement");
                }
                var r = target.regionAddress().region();
                var twin = new LogicalRegionKey(HOME, r.x().add(ExactInteger.ONE),
                        r.z().subtract(ExactInteger.of(31)), r.storageSlab());
                require(!twin.equals(r) && twin.hashCode() == r.hashCode(), "Missing key hash collision");
                // Change only X for the exponent control. Changing the slab as
                // well would hide a bug in which two X owners alias.
                var changedX = key(flipped, sign, offset).x();
                var controls = List.of(twin.chunk(31, 0),
                        target.inStorageSlab(r.storageSlab().add(ExactInteger.ONE)),
                        new LogicalChunkKey(OTHER, target.x(), target.z(), target.storageSlab()),
                        new LogicalChunkKey(HOME, changedX, target.z(), target.storageSlab()));
                int initial = 10 * ++id;
                if (action.equals("write")) {
                    require(store.read(target).isEmpty(), "Target already exists");
                    store.write(target, new byte[]{(byte) initial}, VERSION);
                    for (int i = 0; i < controls.size(); i++) {
                        var control = controls.get(i);
                        require(store.read(control).isEmpty(), "Aliased unequal owner");
                        store.write(control, new byte[]{(byte) (initial + 1 + i)}, VERSION);
                    }
                }
                Path path = store.regionPath(target);
                require(paths.add(path), "Duplicate target path");
                for (var alias : aliases) {
                    expect(store, alias, action.equals("verify") ? initial + 5 : initial);
                    require(path.equals(store.regionPath(alias)), "Split owner");
                }
                if (action.equals("edit")) store.write(aliases.get(2), new byte[]{(byte) (initial + 5)}, VERSION);
                for (int i = 0; i < controls.size(); i++) {
                    var control = controls.get(i);
                    var other = store.regionPath(control);
                    require(paths.add(other), "Reused control path");
                    if (collide && control.space().equals(HOME))
                        require(path.getParent().equals(other.getParent()), "Missing digest collision");
                    expect(store, control, initial + 1 + i);
                    expect(store, aliases.get(i), action.equals("write") ? initial : initial + 5);
                }
            }
        }
        require(paths.size() == 20, "Wrong owner count");
    }

    private static void legacy(Path root, String action, List<ExactInteger> forms) throws IOException {
        var config = new PagerConfig(0, 1, PagerConfig.Durability.SYNC, VERSION);
        var first = new LogicalChunkKey(HOME, forms.get(0), ExactInteger.ZERO);
        var second = new LogicalChunkKey(HOME, forms.get(3), ExactInteger.ZERO);
        try (var store = new RegionColdStore(root, config)) {
            require(!store.regionPath(first).equals(store.regionPath(second)), "Merged legacy spellings");
            if (action.equals("write")) {
                store.write(first, new byte[]{1}, VERSION);
                store.write(second, new byte[]{2}, VERSION);
            }
            expect(store, second, 2);
            expect(store, first, 1);
        }
    }

    public static void main(String[] args) throws Exception {
        String action = args[0];
        require(List.of("write", "edit", "verify").contains(action), "Unknown stage");
        Path root = Path.of(args[1]);
        require(Runtime.version().feature() == 17, "Need Java 17");
        for (var type : List.of(RegionColdStore.class, ExactInteger.class, LogicalRegionKey.class))
            require(Files.isSameFile(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()),
                    Path.of(args[2])), "Wrong code source");
        if (action.equals("write")) Files.createDirectory(root);
        else require(Files.isDirectory(root), "Missing store");
        var forms = List.of(ExactInteger.parse("10^4120"), ExactInteger.parse("100^2060"),
                ExactInteger.parse("2^4120*5^4120"), ExactInteger.of(BigInteger.valueOf(5).pow(4120).shiftLeft(4120)));
        require(forms.get(0).usesCompactDecimal() && !forms.get(3).usesCompactDecimal(), "Missing distinct encodings");
        for (var form : forms) require(form.toBigIntegerExact().equals(ORACLE), "Incorrect product");
        legacy(root.resolve("legacy"), action, forms);
        compact(root.resolve("normal"), false, action, forms);
        compact(root.resolve("collision"), true, action, forms);
        System.out.println(action + " matched 40 compact and 2 legacy records");
    }
}
