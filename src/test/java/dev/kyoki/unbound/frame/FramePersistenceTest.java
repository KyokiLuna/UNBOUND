package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FramePersistenceTest {
    @TempDir Path directory;
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void frameCommitDoesNotFollowALateTemporaryLink() throws Exception {
        var live = LiveFrame.open(directory, SPACE);
        var initial = live.state();
        live.commit(initial);
        var external = Files.writeString(directory.resolve("unrelated"), "preserve");
        var link = Files.createSymbolicLink(directory.resolve(LiveFrame.FILE + ".tmp"), external);
        var next = initial.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        assertThrows(java.io.IOException.class, () -> live.commit(next));
        assertEquals("preserve", Files.readString(external));
        assertEquals(initial, live.state());
        assertEquals(initial, LiveFrame.open(directory, SPACE).state());
        Files.delete(link);
        live.commit(next);
        assertEquals(next, LiveFrame.open(directory, SPACE).state());
    }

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

    @Test void journalAndResolvedPlayerReturnShareTheSamePagedExactPosition() throws Exception {
        ExactInteger remote = ExactInteger.of(new BigInteger(131072, new Random(4781)).setBit(131071));
        var before = new FrameState(new SimulationOrigin(SPACE, remote, remote.negate()), ExactInteger.ZERO);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO);
        var exact = before.capture(Math.nextUp(4.0), 70.25, -Math.nextUp(4.0));
        var moved = after.project(exact);
        var id = UUID.randomUUID();
        var row = new PlayerReturn(id, new double[]{Math.nextUp(4.0), 70.25, -Math.nextUp(4.0)},
                new double[]{moved.x(), moved.y(), moved.z()}, 35, -15, new double[]{1, -2, 3}, 5)
                .withExactPosition(directory, exact);
        assertTrue(GameplayAddressPersistence.isReference(Base64.getDecoder().decode(row.exactAddress())));

        var journal = new RebaseJournal("exact", before, after, List.of(row), List.of(), List.of());
        journal.write(directory);
        var loaded = RebaseJournal.read(directory).orElseThrow().players().get(0);
        assertEquals(exact, loaded.exactPosition(directory).orElseThrow());
        assertNotEquals(exact, after.capture(moved.x(), moved.y(), moved.z()));

        long pages;
        try (var paths = Files.list(directory.resolve("unbound-return-values"))) { pages = paths.count(); }
        for (boolean committed : new boolean[]{false, true}) {
            var mailbox = PlayerReturns.load(directory);
            mailbox.putAll(List.of(loaded.resolved(committed)));
            var pending = PlayerReturns.load(directory).get(id).orElseThrow();
            assertEquals(row.exactAddress(), pending.exactAddress());
            assertEquals(exact, pending.exactPosition(directory).orElseThrow());
            assertArrayEquals(row.at(committed), pending.from());
            assertArrayEquals(row.at(committed), pending.to());
            assertArrayEquals(row.velocity(), pending.velocity());
        }
        try (var paths = Files.list(directory.resolve("unbound-return-values"))) { assertEquals(pages, paths.count()); }
        RebaseJournal.delete(directory);
        var mailbox = PlayerReturns.load(directory);
        assertEquals(exact, mailbox.get(id).orElseThrow().exactPosition(directory).orElseThrow());
        mailbox.acknowledge(id);
        assertTrue(PlayerReturns.load(directory).get(id).isEmpty());
        loaded.discardExactPosition(directory);
        try (var paths = Files.list(directory.resolve("unbound-return-values"))) { assertEquals(0, paths.count()); }
    }

    @Test void legacyJournalAndUnversionedMailboxRetainNativeReturnValues() throws Exception {
        var before = FrameState.zero(SPACE);
        var after = before.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        var at = new PhysicalPosition(1.25, 63.5, -2.75);
        var exact = before.capture(at.x(), at.y(), at.z());
        var projected = after.project(exact);
        var row = new PlayerReturn(UUID.randomUUID(), new double[]{at.x(), at.y(), at.z()},
                new double[]{projected.x(), projected.y(), projected.z()}, 1, 2, new double[]{0, 0, 0}, 0);
        var rows = new com.google.gson.JsonArray();
        rows.add(row.toJson());
        var json = new com.google.gson.JsonObject();
        json.addProperty("format", 1);
        json.addProperty("id", "legacy");
        json.addProperty("from", before.toJson());
        json.addProperty("to", after.toJson());
        json.add("players", rows);
        json.add("forcedFrom", new com.google.gson.JsonArray());
        json.add("forcedTo", new com.google.gson.JsonArray());
        AtomicFiles.write(directory.resolve(RebaseJournal.FILE), json.toString());
        var restored = RebaseJournal.read(directory).orElseThrow().players().get(0);
        assertTrue(restored.exactPosition(directory).isEmpty());
        assertArrayEquals(row.from(), restored.from());
        assertArrayEquals(row.to(), restored.to());

        var mailbox = new com.google.gson.JsonObject();
        mailbox.add("returns", rows);
        AtomicFiles.write(directory.resolve(PlayerReturns.FILE), mailbox.toString());
        assertArrayEquals(row.to(), PlayerReturns.load(directory).get(row.uuid()).orElseThrow().to());
    }
}
