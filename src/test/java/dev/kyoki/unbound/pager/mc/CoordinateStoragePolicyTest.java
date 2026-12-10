package dev.kyoki.unbound.pager.mc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
