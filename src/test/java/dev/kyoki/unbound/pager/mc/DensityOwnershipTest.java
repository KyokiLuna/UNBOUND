package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.worldgen.NetherExtensions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DensityOwnershipTest {
    @TempDir Path root;
    private final Identifier id = new Identifier("unbound:overworld");

    @AfterEach void stop() {
        CanonicalStorageBootstrap.reset();
        FrameRegistry.reset();
    }

    @Test void missingProvenanceStopsBeforeLayoutChanges() throws IOException {
        var dir = root.resolve("dimensions/unbound/overworld");
        var old = Files.createDirectories(dir.resolve("unbound-pager"));
        var file = dir.resolve(UnboundDimensions.OWNER);
        assertThrows(IllegalStateException.class, () ->
                UnboundDimensions.bind(dir, id, true, "", true, () -> fail("opened old terrain")));
        assertTrue(Files.isDirectory(old));
        assertFalse(Files.exists(file));
        for (String policy : new String[]{"", "noise_v1 11 original\n", "flat_v1 11 original\n"}) {
            Files.writeString(file, id + "\n" + policy);
            assertThrows(IllegalStateException.class, () ->
                    UnboundDimensions.bind(dir, id, true, policy, true, () -> fail("accepted unverified build")));
            assertEquals(id + "\n" + policy, Files.readString(file));
        }
    }

    @Test void unsupportedExtensionPlanCannotClaimAFreshDirectoryOrChangeAnOlderOwner() throws IOException {
        var key = new Identifier("foreign:lava/valley");
        var dir = root.resolve("dimensions/foreign/lava/valley");
        var file = dir.resolve(UnboundDimensions.OWNER);
        String policy = "noise_v1 11 minecraft:the_nether\n";
        assertThrows(IllegalArgumentException.class, () -> UnboundDimensions.bind(dir, key, true, policy, true, true,
                generation -> {
                    assertEquals(NetherExtensions.SUPPORT, generation.extensions());
                    throw new IllegalArgumentException("unsupported climate");
                }, () -> fail("layout after failed selection")));
        assertFalse(Files.exists(file));
        Files.createDirectories(dir);
        var old = key + "\n" + policy + NetherExtensions.TWISTING.ownerRecord() + "density_v1 logical\n";
        Files.writeString(file, old);
        var selected = UnboundDimensions.bind(dir, key, true, policy, true, true,
                UnboundDimensions.Generation::extensions, () -> {});
        assertEquals(NetherExtensions.TWISTING, selected);
        assertEquals(old, Files.readString(file));
    }

    @Test void interruptedNetherEnrollmentKeepsItsOriginalRecipeAndProtectsLateReaders() throws IOException {
        var key = new Identifier("foreign:lava/valley");
        var dir = root.resolve("dimensions/foreign/lava/valley");
        var file = dir.resolve(UnboundDimensions.OWNER);
        String policy = "noise_v1 11 minecraft:the_nether\n";
        String current = key + "\n" + policy + "extension_v12 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests support\n"
                + "density_v1 logical\n";
        assertThrows(IOException.class, () -> UnboundDimensions.bind(dir, key, true, policy, true, true, () -> {
            assertEquals(current, Files.readString(file));
            throw new IOException("interrupted before layout");
        }));
        stop();
        assertEquals(current, Files.readString(file));
        assertEquals(NetherExtensions.SUPPORT, UnboundDimensions.bind(dir, key, true, policy, true, true, () -> {}).extensions());
        stop();
        for (var revision : NetherExtensions.values()) {
            String recorded = key + "\n" + policy + revision.ownerRecord() + "density_v1 logical\n";
            Files.writeString(file, recorded);
            var reopened = UnboundDimensions.bind(dir, key, true, policy, true, true, () -> {});
            assertEquals(revision, reopened.extensions());
            assertEquals(recorded, Files.readString(file));
            for (String kind : new String[]{"region", "poi", "entities"})
                assertEquals(key.toString(), UnboundDimensions.spaceOf(dir.resolve(kind)).orElseThrow().value());
            Files.writeString(file, revision == NetherExtensions.SUPPORT ? current.replace(" support", "") : current);
            for (String kind : new String[]{"region", "poi", "entities"})
                assertThrows(IOException.class, () -> UnboundDimensions.spaceOf(dir.resolve(kind)));
            stop();
        }
    }

    @Test void restartedIntentPinsDensityAndLateReadersCheckIt() throws IOException {
        var dir = root.resolve("dimensions/unbound/overworld");
        var file = dir.resolve(UnboundDimensions.OWNER);
        String current = id + "\ndensity_v1 logical\n";
        String legacy = id + "\ndensity_v1 packaged_v11\n";
        assertThrows(IOException.class, () -> UnboundDimensions.bind(dir, id, true, "", true, () -> {
            assertEquals(current, Files.readString(file));
            throw new IOException("interruption after publishing intent");
        }));
        assertThrows(IOException.class, () -> UnboundDimensions.spaceOf(dir.resolve("region")));
        assertEquals(UnboundDimensions.Density.LOGICAL, UnboundDimensions.bind(dir, id, true, "", true, () -> {}));
        Files.writeString(file, legacy);
        assertThrows(IllegalStateException.class, () -> UnboundDimensions.bind(dir, id, true, "", true, () -> fail()));
        for (String kind : new String[]{"region", "poi", "entities"})
            assertThrows(IOException.class, () -> UnboundDimensions.spaceOf(dir.resolve(kind)));
        stop();
        assertEquals(UnboundDimensions.Density.PACKAGED_V11, UnboundDimensions.bind(dir, id, true, "", true, () -> {}));
        assertEquals(id.toString(), UnboundDimensions.spaceOf(dir.resolve("region")).orElseThrow().value());
    }

    @Test void packagedIntentKeepsStoredEditsInAllThreeCompactStores() throws IOException {
        var dir = Files.createDirectories(root.resolve("dimensions/unbound/overworld"));
        var file = Files.writeString(dir.resolve(UnboundDimensions.OWNER), id + "\ndensity_v1 packaged_v11\n");
        for (int pass = 0; pass < 2; pass++) {
            assertEquals(UnboundDimensions.Density.PACKAGED_V11, UnboundDimensions.bind(dir, id, true, "", true, () -> {
                CoordinateIdentityStorage.enroll(dir, CoordinateIdentity.COMPACT_NUMERIC, true);
                SectionStorageFormat.enableCompactSlabs(dir, -2032, 4064);
            }));
            for (String kind : new String[]{"region", "entities", "poi"}) {
                try (var store = UnboundStorage.forDirectory(dir.resolve(kind), true).orElseThrow()) {
                    for (int x : new int[]{-4096, -1, 0, 2048}) {
                        var pos = new ChunkPos(x, 3 - x);
                        if (pass == 0) {
                            var edit = new NbtCompound();
                            edit.putInt("xPos", pos.x);
                            edit.putInt("zPos", pos.z);
                            edit.putInt("marker", x + kind.length());
                            store.write(pos, edit);
                        }
                        assertEquals(x + kind.length(), store.read(pos).getInt("marker"), kind);
                    }
                }
            }
            assertEquals(id + "\ndensity_v1 packaged_v11\n", Files.readString(file));
            stop();
        }
    }
}
