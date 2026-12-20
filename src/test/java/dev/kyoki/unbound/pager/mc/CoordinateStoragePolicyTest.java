package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoordinateStoragePolicyTest {
    @TempDir Path root;

    @Test void coordinateIdentityRetainsOldSectionFormatAndProtectsAnExistingDimension() throws IOException {
        Path legacy = root.resolve("legacy");
        CoordinateIdentityStorage.enroll(legacy, CoordinateIdentity.LEGACY);
        assertFalse(Files.exists(legacy));
        SectionStorageFormat.enable(legacy, -768, 1536, CoordinateIdentity.LEGACY);
        assertEquals("{\"format\":2,\"bottomY\":-768,\"height\":1536}\n", Files.readString(legacy.resolve(SectionStorageFormat.MARKER)));
        assertThrows(IOException.class, () -> CoordinateIdentityStorage.enroll(legacy, CoordinateIdentity.COMPACT_NUMERIC));
        assertEquals(CoordinateIdentity.LEGACY, CoordinateIdentityStorage.open(legacy));
    }

    @Test void compactSectionMarkerRefusesLegacyAndRequiresItsOwnEnrollment() throws IOException {
        Path compact = root.resolve("compact");
        CoordinateIdentityStorage.enroll(compact, CoordinateIdentity.COMPACT_NUMERIC);
        assertThrows(IOException.class, () -> SectionStorageFormat.open(compact, CoordinateIdentity.COMPACT_NUMERIC));
        SectionStorageFormat.enable(compact, -768, 1536, CoordinateIdentity.COMPACT_NUMERIC);
        assertEquals(CoordinateIdentity.COMPACT_NUMERIC, CoordinateIdentityStorage.open(compact));
        assertEquals("{\"format\":3,\"bottomY\":-768,\"height\":1536}\n", Files.readString(compact.resolve(SectionStorageFormat.MARKER)));
        assertThrows(IOException.class, () -> CoordinateIdentityStorage.enroll(compact, CoordinateIdentity.LEGACY));

        Path copied = Files.createDirectories(root.resolve("copied"));
        Files.copy(compact.resolve(SectionStorageFormat.MARKER), copied.resolve(SectionStorageFormat.MARKER));
        assertThrows(IOException.class, () -> SectionStorageFormat.open(copied, CoordinateIdentity.LEGACY),
                "an uncached reader cannot silently open compact sections with missing enrollment");
        assertEquals(new SectionStorageFormat.Window(-768, 1536),
                SectionStorageFormat.open(compact, CoordinateIdentity.COMPACT_NUMERIC).orElseThrow());
    }

    @Test void compactSlabLayoutKeepsItsNativeGeometryAndRequiresItsMarker() throws IOException {
        Path tall = root.resolve("tall");
        CoordinateIdentityStorage.enroll(tall, CoordinateIdentity.COMPACT_NUMERIC);
        SectionStorageFormat.enableCompactSlabs(tall, -2032, 4064);
        assertEquals("{\"format\":4,\"bottomY\":-2032,\"height\":4064}\n",
                Files.readString(tall.resolve(SectionStorageFormat.MARKER)));
        assertFalse(SectionStorageFormat.enabled(tall));
        assertFalse(SectionStorageFormat.open(tall, CoordinateIdentity.COMPACT_NUMERIC).isPresent());
        assertThrows(IOException.class, () -> SectionStorageFormat.enableCompactSlabs(tall, -768, 1536));
        assertThrows(IOException.class, () -> SectionStorageFormat.enable(tall, -2032, 4064, CoordinateIdentity.COMPACT_NUMERIC));

        Path damaged = root.resolve("damaged");
        CoordinateIdentityStorage.enroll(damaged, CoordinateIdentity.COMPACT_NUMERIC);
        Files.createDirectories(damaged.resolve(SectionStorageFormat.SLAB_DIRECTORY));
        assertThrows(IOException.class, () -> SectionStorageFormat.enableCompactSlabs(damaged, -2032, 4064));

        Path missingIdentity = Files.createDirectories(root.resolve("missing-identity"));
        Files.copy(tall.resolve(SectionStorageFormat.MARKER), missingIdentity.resolve(SectionStorageFormat.MARKER));
        assertThrows(IOException.class, () -> SectionStorageFormat.open(missingIdentity, CoordinateIdentity.LEGACY));
    }

    @Test void compactSlabBodiesStayWithTheirExactOwnerAcrossFrames() throws IOException {
        Path dimension = root.resolve("dimensions/unbound/exact-slabs");
        CoordinateIdentityStorage.enroll(dimension, CoordinateIdentity.COMPACT_NUMERIC);
        SectionStorageFormat.enableCompactSlabs(dimension, -2032, 4064);
        Path region = dimension.resolve("region");
        var sector = ExactInteger.parse("10^(10^100)");
        var sameSector = ExactInteger.parse("5*2*10^(10^100-1)");
        var writtenAt = new ChunkPos(4, -3);
        var shiftedAt = new ChunkPos(writtenAt.x - FrameConstants.SECTOR_CHUNKS, writtenAt.z);
        FrameState frame;
        try (var store = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            assertFalse(store.canonicalSections());
            assertEquals(dimension.resolve(SectionStorageFormat.SLAB_DIRECTORY).resolve("region"), store.root());
            frame = store.captureFrame();
            store.writeCaptured(slab(frame, sector), writtenAt, body(writtenAt, "upper"));
            store.writeCaptured(slab(frame, sector.negate()), writtenAt, body(writtenAt, "lower"));
        }
        try (var store = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            var shifted = slab(frame.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO), sameSector);
            var upper = store.readCaptured(shifted, shiftedAt);
            assertNotNull(upper, "same exact column and slab after the horizontal frame shift");
            assertEquals("upper", upper.getString("fixture"));
            assertEquals(shiftedAt.x, upper.getInt("xPos"));
            assertEquals(shiftedAt.z, upper.getInt("zPos"));
            assertFalse(upper.contains(StorageTranslation.STAMP));
            assertNull(store.readCaptured(frame, writtenAt));
            store.writeCaptured(shifted, shiftedAt, null);
            assertNull(store.readCaptured(slab(frame, sector), writtenAt));
            assertEquals("lower", store.readCaptured(slab(frame, sector.negate()), writtenAt).getString("fixture"));
        }
    }

    @Test void d35CompactStorageBoundAcrossSignedGoogolplexWindows() throws IOException {
        var magnitude = ExactInteger.parse("10^(10^100)");
        var near = footprint("near", ExactInteger.ZERO);
        assertEquals(new Footprint(9, 4, 4), near);
        assertEquals(near, footprint("positive", magnitude));
        assertEquals(near, footprint("negative", magnitude.negate()));
    }

    private record Footprint(int visitedChunks, long owners, long logs) { }

    private Footprint footprint(String name, ExactInteger offset) throws IOException {
        Path dimension = root.resolve("dimensions/unbound/" + name);
        CoordinateIdentityStorage.enroll(dimension, CoordinateIdentity.COMPACT_NUMERIC);
        SectionStorageFormat.enableCompactSlabs(dimension, -2032, 4064);
        Path region = dimension.resolve("region");
        var visited = new java.util.HashSet<ChunkPos>();
        FrameState frame;
        Path directory;
        try (var store = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            var position = dev.kyoki.unbound.spatial.GameplayPosition.blocks(
                    store.captureFrame().space(), offset, offset, offset.negate());
            frame = dev.kyoki.unbound.gameplay.TeleportService.centeredFrame(position);
            directory = store.root();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                var pos = new ChunkPos(x, z);
                assertNull(store.readCaptured(frame, pos));
                store.writeCaptured(frame, pos, body(pos, pos.toString()));
                visited.add(pos);
            }
        }
        try (var store = UnboundStorage.forDirectory(region, true).orElseThrow()) {
            for (var pos : visited)
                assertEquals(pos.toString(), store.readCaptured(frame, pos).getString("fixture"));
            assertNull(store.readCaptured(frame, new ChunkPos(32, 32)));
            if (offset.signum() != 0) assertNull(store.readCaptured(store.captureFrame(), new ChunkPos(0, 0)));
        }
        try (var paths = Files.walk(directory)) {
            var files = paths.filter(Files::isRegularFile).map(Path::toString).toList();
            var result = new Footprint(visited.size(), files.stream().filter(f -> f.endsWith(".owner")).count(),
                    files.stream().filter(f -> f.endsWith(".ubr")).count());
            System.out.println("D35 storage " + name + " " + result);
            return result;
        }
    }

    private static FrameState slab(FrameState frame, ExactInteger sector) {
        return new FrameState(frame.origin(), sector);
    }

    private static NbtCompound body(ChunkPos pos, String fixture) {
        var nbt = new NbtCompound();
        nbt.putInt("xPos", pos.x);
        nbt.putInt("zPos", pos.z);
        nbt.putString("fixture", fixture);
        return nbt;
    }
}
