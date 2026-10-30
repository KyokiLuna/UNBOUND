package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FramePersistenceTest {
    @TempDir Path directory;
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void liveFrameAndInterruptedJournalReopenSymbolicSectorsExactly() throws Exception {
        ExactInteger far = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        FrameState before = new FrameState(new SimulationOrigin(SPACE, far, far.negate()), far.add(ExactInteger.of(9)));
        FrameState after = before.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ONE);
        var live = LiveFrame.open(directory, SPACE);
        live.commit(before);
        var journal = new RebaseJournal("symbolic", before, after, List.of(), List.of(), List.of());
        journal.write(directory);
        assertEquals(before, LiveFrame.open(directory, SPACE).state());
        assertEquals(journal, RebaseJournal.read(directory).orElseThrow());
        live.commit(after);
        assertEquals(after, LiveFrame.open(directory, SPACE).state());
        assertNotEquals(before.storageSpace(), after.storageSpace());
        assertTrue(after.storageSpace().value().length() < 100);
        assertEquals(17.25, after.physicalY(after.logicalY(17.25)));
    }

    @Test void literalSectorsSpillToDurablePagesInsteadOfAJsonSizeField() throws Exception {
        ExactInteger literal = ExactInteger.of(new BigInteger(131072, new Random(4751)).setBit(131071));
        FrameState frame = new FrameState(new SimulationOrigin(SPACE, literal, literal.negate()), literal.add(ExactInteger.of(7)));
        var live = LiveFrame.open(directory, SPACE);
        live.commit(frame);
        String json = java.nio.file.Files.readString(directory.resolve(LiveFrame.FILE));
        assertTrue(json.length() < 150, "the live document stores a bounded durable reference");
        assertEquals(frame, LiveFrame.open(directory, SPACE).state());
        assertTrue(java.nio.file.Files.isDirectory(directory.resolve("unbound-frame-values")));
        assertThrows(IllegalArgumentException.class, () -> FrameState.fromJson(json));
    }
}
