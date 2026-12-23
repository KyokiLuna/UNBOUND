package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NestedDimensionTest {
    @TempDir Path root;
    private static final String POLICY = "noise_v1 11 minecraft:overworld multi_overworld inline\n{}\n";
    private static final ChunkPos POS = new ChunkPos(-4, 9);

    @AfterEach void stop() {
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
    }

    private Path path(String name) { return root.resolve("dimensions/foreign").resolve(name); }

    private void bind(String name) throws IOException {
        var dir = path(name);
        UnboundDimensions.bind(dir, new Identifier("foreign", name), true, POLICY, true, () -> {
            SectionStorageFormat.requireNoNativeRegions(dir);
            CoordinateIdentityStorage.enroll(dir, CoordinateIdentity.COMPACT_NUMERIC, true);
            SectionStorageFormat.enableCompactSlabs(dir, -2032, 4064);
        });
    }

    private void visit(String name, boolean write) throws IOException {
        bind(name);
        for (var kind : List.of("entities", "region", "poi")) {
            try (var store = UnboundStorage.forDirectory(path(name).resolve(kind), true).orElseThrow()) {
                assertEquals("foreign:" + name, store.captureFrame().space().value());
                if (write) {
                    assertNull(store.read(POS));
                    var edit = new NbtCompound();
                    edit.putInt("xPos", POS.x);
                    edit.putInt("zPos", POS.z);
                    edit.putString("edit", name + "/" + kind);
                    store.write(POS, edit);
                }
                assertEquals(name + "/" + kind, store.read(POS).getString("edit"));
            }
        }
    }

    @Test void childFirstAndParentFirstRetainIndependentEditsAtTheSameChunk() throws IOException {
        visit("blue/caves/lower", true);
        visit("blue/ridge", true);
        visit("blue", true);
        visit("blue/caves", true);
        stop();
        for (String key : List.of("blue", "blue/caves", "blue/caves/lower", "blue/ridge")) visit(key, false);
    }

    @Test void coldParentCanEnrollAboveOwnedDescendantsAfterAnInterruptedSetup() throws IOException {
        visit("blue/caves/lower", true);
        stop();
        Files.writeString(path("blue").resolve(UnboundDimensions.OWNER),
                "foreign:blue\n" + POLICY + "density_v1 logical\n");
        visit("blue", true);
        stop();
        visit("blue/caves/lower", false);
        visit("blue", false);
    }

    @Test void unknownSiblingOrConflictingChildCannotAuthorizeTheParent() throws IOException {
        bind("blue/valley");
        stop();
        var owner = path("blue").resolve(UnboundDimensions.OWNER);
        var other = Files.writeString(path("blue").resolve("unrelated.dat"), "preserve");
        assertThrows(IOException.class, () -> bind("blue"));
        assertFalse(Files.exists(owner));
        assertEquals("preserve", Files.readString(other));
        Files.delete(other);
        var child = path("blue/valley").resolve(UnboundDimensions.OWNER);
        for (String invalid : List.of("foreign:blue/other\ndensity_v1 logical\n",
                "foreign:blue/valley\ndensity_v1", "foreign:blue/valley\ndensity_v1 unknown\n")) {
            Files.writeString(child, invalid);
            assertThrows(IOException.class, () -> bind("blue"));
            assertFalse(Files.exists(owner));
            assertEquals(invalid, Files.readString(child));
        }
    }

    @Test void linksAndNativeStoresCannotBeHiddenByAChild() throws IOException {
        bind("blue/valley");
        stop();
        var link = Files.createSymbolicLink(path("blue/alias"), path("blue/valley"));
        assertThrows(IOException.class, () -> bind("blue"));
        Files.delete(link);
        var region = Files.createDirectories(path("blue/region"));
        var saved = Files.writeString(region.resolve("r.0.0.mca"), "native");
        assertThrows(IOException.class, () -> bind("blue"));
        assertEquals("native", Files.readString(saved));
        assertFalse(Files.exists(path("blue").resolve(UnboundDimensions.OWNER)));
    }

    @Test void childCannotClaimAStoreInsideALiveOrRecordedParent() throws IOException {
        bind("blue");
        for (String name : List.of("region", "entities/deep", "poi", "data",
                SectionStorageFormat.SLAB_DIRECTORY + "/region/another", "unbound-frame-values")) {
            assertThrows(IOException.class, () -> bind("blue/" + name), name);
            assertFalse(Files.exists(path("blue/" + name).resolve(UnboundDimensions.OWNER)));
        }
        stop();
        assertThrows(IOException.class, () -> bind("blue/data/deep"));
        assertFalse(Files.exists(path("blue/data")));
    }

    @Test void aLinkedAncestorCannotPublishAnotherWorldsOwner() throws IOException {
        var real = Files.createDirectories(path("blue/real"));
        Files.createSymbolicLink(path("blue/alias"), real);
        assertThrows(IOException.class, () -> bind("blue/alias/valley"));
        assertFalse(Files.exists(real.resolve("valley")));
    }

    private void requireRejectedBeforeRecovery(Path directory) {
        for (String kind : List.of("region", "entities", "poi")) {
            assertThrows(IOException.class, () -> {
                try (var ignored = UnboundStorage.forDirectory(directory.resolve(kind), true).orElseThrow()) { }
            }, kind);
            assertNull(FrameRegistry.existing(directory));
        }
    }

    @Test void lateReadersRefuseAnotherSaveEvenWithTheSameKeyAndPolicy() throws IOException {
        bind("blue/valley");
        var original = Files.move(path("blue"), root.resolve("original"));
        stop();
        bind("blue/valley");
        var foreign = Files.move(path("blue"), root.resolve("foreign"));
        var pending = Files.writeString(foreign.resolve("valley/unbound-frame.json.tmp"), "other save");
        Files.createSymbolicLink(path("blue"), foreign);
        requireRejectedBeforeRecovery(path("blue/valley"));
        assertEquals("other save", Files.readString(pending));
        Files.delete(path("blue"));
        Files.move(original, path("blue"));
        visit("blue/valley", true);
    }

    @Test void linksCannotSupplySetupMarkersOrRedirectStoreRoots() throws IOException {
        bind("blue");
        Path dir = path("blue");
        for (String name : List.of(UnboundDimensions.OWNER, CoordinateIdentityStorage.MARKER,
                SectionStorageFormat.MARKER, SectionStorageFormat.SLAB_DIRECTORY)) {
            Path file = dir.resolve(name);
            if (name.equals(SectionStorageFormat.SLAB_DIRECTORY)) Files.createDirectories(file);
            Path saved = Files.move(file, root.resolve(name));
            Files.createSymbolicLink(file, saved);
            assertThrows(IOException.class, () -> bind("blue"), name);
            requireRejectedBeforeRecovery(dir);
            Files.delete(file);
            Files.move(saved, file);
        }
        var external = Files.createDirectory(root.resolve("other"));
        for (String kind : List.of("region", "entities", "poi")) {
            var store = dir.resolve(SectionStorageFormat.SLAB_DIRECTORY).resolve(kind);
            Files.createSymbolicLink(store, external);
            assertThrows(IOException.class, () -> {
                try (var ignored = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) { }
            }, kind);
            assertNull(FrameRegistry.existing(dir));
            Files.delete(store);
        }
        visit("blue", true);
    }

    @Test void interruptedLayoutCannotOverwriteALinkTarget() throws IOException {
        bind("blue");
        stop();
        Path layout = path("blue").resolve(SectionStorageFormat.MARKER);
        Files.delete(layout);
        Path external = Files.writeString(root.resolve("unrelated"), "preserve");
        Files.createSymbolicLink(layout.resolveSibling(SectionStorageFormat.MARKER + ".tmp"), external);
        assertThrows(IOException.class, () -> bind("blue"));
        assertEquals("preserve", Files.readString(external));
        assertFalse(Files.exists(layout));
    }

    @Test void nativeFallbackCannotClaimAnActiveChildAsItsStorage() throws IOException {
        visit("blue/region/deep", true);
        assertThrows(IOException.class, () -> UnboundDimensions.bind(path("blue"),
                new Identifier("foreign:blue"), false, "", false, () -> fail("opened an overlapping store")));
        visit("blue/region/deep", false);
    }

    @Test void coldParentRequiresCompleteChildBranchesAndMatchingSavePath() throws IOException {
        bind("blue/deep/left");
        bind("blue/deep/right");
        stop();
        var parent = new Identifier("foreign:blue");
        assertTrue(UnboundDimensions.fresh(path("blue"), parent));
        assertFalse(UnboundDimensions.fresh(path("blue"), new Identifier("another:blue")));
        var empty = Files.createDirectory(path("blue/deep/unknown"));
        assertFalse(UnboundDimensions.fresh(path("blue"), parent));
        Files.delete(empty);
        var marker = path("blue/deep/left").resolve(UnboundDimensions.OWNER);
        Files.writeString(marker.resolveSibling(UnboundDimensions.OWNER + ".tmp"), "unfinished");
        assertFalse(UnboundDimensions.fresh(path("blue"), parent));
        assertThrows(IOException.class, () -> bind("blue"));
        assertFalse(Files.exists(path("blue").resolve(UnboundDimensions.OWNER)));
    }
}
