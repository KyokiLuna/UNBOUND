package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrameOwnershipTest {
    private static final SpaceId SPACE = new SpaceId("pack:valley/deep");
    private static final SpaceId OTHER = new SpaceId("other:valley/deep");
    @TempDir Path directory;

    @Test void aLiveDirectoryCannotAcquireAnotherOwnerThroughAnAlias() throws IOException {
        var live = FrameRegistry.forDimension(directory, SPACE);
        var alias = directory.resolve("sub/..");
        assertSame(live, FrameRegistry.forDimension(alias, SPACE));
        assertThrows(IOException.class, () -> FrameRegistry.forDimension(alias, OTHER));
        assertSame(live, FrameRegistry.existing(directory));
    }

    @Test void crossDimensionCommitCannotReplaceAnExistingFrame() throws IOException {
        var live = FrameRegistry.forDimension(directory, SPACE);
        var prior = live.state().moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        live.commit(prior);
        var saved = Files.readAllBytes(directory.resolve(LiveFrame.FILE));
        assertThrows(IOException.class, () -> live.commit(FrameState.zero(OTHER)));
        assertEquals(prior, live.state());
        assertArrayEquals(saved, Files.readAllBytes(directory.resolve(LiveFrame.FILE)));
        assertEquals(prior, LiveFrame.open(directory, SPACE).state());
    }

    @Test void interruptedRecoveryOnlyRemovesItsOwnFilesOnEitherSideOfCommit() throws IOException {
        var from = FrameState.zero(SPACE);
        var to = from.moved(ExactInteger.parse("10^(10^100)"), ExactInteger.ZERO, ExactInteger.ONE);
        for (var state : List.of(from, to)) {
            var root = directory.resolve(state == from ? "before" : "after");
            var live = LiveFrame.open(root, SPACE);
            live.commit(state);
            var journal = new RebaseJournal("interrupted", from, to, List.of(), List.of(), List.of());
            journal.write(root);
            var temps = List.of(LiveFrame.FILE, RebaseJournal.FILE, PlayerReturns.FILE);
            for (String name : temps) Files.writeString(root.resolve(name + ".tmp"), "unfinished");
            var foreign = Files.writeString(root.resolve("unbound-other-mod.tmp"), "belongs to another writer");
            var reopened = FrameRegistry.forDimension(root, SPACE);
            assertEquals(state, reopened.state());
            assertEquals(journal, RebaseJournal.read(root).orElseThrow());
            assertEquals("belongs to another writer", Files.readString(foreign));
            for (String name : temps) assertFalse(Files.exists(root.resolve(name + ".tmp")));
        }
    }

    @Test void inconsistentJournalCannotPassJustBecauseOneEndpointMatches() throws IOException {
        var from = FrameState.zero(SPACE);
        var journal = new RebaseJournal("mismatch", from, from, List.of(), List.of(), List.of());
        journal.write(directory);
        Path file = directory.resolve(RebaseJournal.FILE);
        var json = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        json.addProperty("to", FrameState.zero(OTHER).toJson());
        Files.writeString(file, json.toString());
        Path temp = Files.writeString(directory.resolve(LiveFrame.FILE + ".tmp"), "evidence");
        assertThrows(IOException.class, () -> FrameRegistry.forDimension(directory, SPACE));
        assertNull(FrameRegistry.existing(directory));
        assertEquals("evidence", Files.readString(temp));
        assertEquals(json.toString(), Files.readString(file));
    }
}
