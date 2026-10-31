package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FramePageOffsetTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void symbolicPageOffsetsSurviveLiveFrameAndJournalPublication() throws Exception {
        var far = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var before = new FrameState(new SimulationOrigin(SPACE, far, far.negate()), far, 7);
        var after = before.movedPages(1);
        assertEquals(far.add(ExactInteger.ONE), after.coarseYSector());
        assertEquals(0, after.yPageOffset());
        assertEquals(ExactInteger.of(256), after.originYBlocks().subtract(before.originYBlocks()));
        var live = LiveFrame.open(directory, SPACE);
        live.commit(before);
        assertEquals(before, LiveFrame.open(directory, SPACE).state());
        var journal = new RebaseJournal("paged-y", before, after, List.of(), List.of(), List.of());
        journal.write(directory);
        assertEquals(journal, RebaseJournal.read(directory).orElseThrow());
        assertEquals(before, FrameState.fromJson(before.toJson(directory), directory));
        assertEquals(12.125, before.physicalY(before.logicalY(12.125)));
    }

    @Test void oldFrameDocumentsAndConstructorsKeepZeroPageOffset() {
        var old = new FrameState(SimulationOrigin.zero(SPACE), ExactInteger.of(-3));
        assertEquals(0, old.yPageOffset());
        assertEquals(ExactInteger.of(-3), old.ySector());
        var v2 = JsonParser.parseString(old.toJson()).getAsJsonObject();
        v2.addProperty("format", 2);
        v2.remove("yPageOffset");
        assertEquals(old, FrameState.fromJson(v2.toString()));
        assertEquals(old, FrameState.fromJson("{\"format\":1,\"space\":\"unbound:overworld\",\"sectorX\":\"0\",\"sectorZ\":\"0\",\"ySector\":\"-3\"}"));
        var v3 = JsonParser.parseString(old.toJson()).getAsJsonObject();
        v3.addProperty("yPageOffset", 8);
        assertThrows(IllegalArgumentException.class, () -> FrameState.fromJson(v3.toString()));
        v3.addProperty("yPageOffset", "4294967296");
        assertThrows(IllegalArgumentException.class, () -> FrameState.fromJson(v3.toString()));
    }

    @Test void nonzeroPageOffsetsCannotSilentlyEnterLegacySectorOnlyPaths() {
        var page = FrameState.zero(SPACE).movedPages(-1);
        assertEquals(ExactInteger.ONE.negate(), page.coarseYSector());
        assertEquals(7, page.yPageOffset());
        assertFalse(page.isZero());
        assertThrows(IllegalStateException.class, page::ySector);
        assertThrows(IllegalStateException.class, page::storageSpace);
        assertThrows(IllegalStateException.class, () -> page.chunkKey(0, 0));
        var shifted = page.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ONE);
        assertEquals(7, shifted.yPageOffset());
        assertEquals(ExactInteger.of(1792), shifted.originYBlocks());
        var captured = page.capture(1.5, 12.125, -2.5);
        assertEquals(new dev.kyoki.unbound.spatial.PhysicalPosition(1.5, 12.125, -2.5), page.project(captured));
    }
}
