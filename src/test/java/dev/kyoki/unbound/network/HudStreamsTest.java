package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HudStreamsTest {
    private record Connection(UUID profile) { }
    @TempDir Path directory;

    @Test void sameProfileReconnectHasItsOwnOriginCreditsAndTeardown() throws Exception {
        var old = new Connection(UUID.randomUUID());
        var fresh = new Connection(old.profile());
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var origin = CoordinateText.parse(frame.space(), "10^(10^100)", "-0." + "12".repeat(2200), "TREE(3)-2");
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(directory));
        try (var streams = new HudStreams<Connection>()) {
            var abandoned = streams.open(old, frame, origin);
            var current = streams.open(fresh, frame, origin);
            assertNotSame(abandoned, current);
            assertNotEquals(abandoned.sender.id(), current.sender.id());
            assertSame(current, streams.open(fresh, frame, origin));
            var page = current.ready.get(10, TimeUnit.SECONDS);
            assertNotNull(page.next());
            current.sent(page);
            assertTrue(receiver.accept(page).isEmpty());
            streams.ack(old, page.transfer(), page.cursor());
            assertNull(current.ready, "an old connection cannot grant page credit");
            streams.disconnect(old);
            assertSame(current, streams.open(fresh, frame, origin));
            while (page.next() != null) {
                streams.ack(fresh, page.transfer(), page.cursor());
                var work = current.ready;
                streams.ack(fresh, page.transfer(), page.cursor());
                assertSame(work, current.ready, "a repeated credit cannot advance the stream");
                page = work.get(10, TimeUnit.SECONDS);
                current.sent(page);
                var decoded = receiver.accept(page);
                if (page.next() == null) assertEquals(origin, decoded.orElseThrow().position());
                else assertTrue(decoded.isEmpty());
            }
            var replacement = streams.open(fresh, frame, null);
            assertNotSame(current, replacement);
            var first = replacement.ready;
            streams.ack(fresh, page.transfer(), page.cursor());
            assertSame(first, replacement.ready);
            streams.disconnect(fresh);
            assertNotSame(replacement, streams.open(fresh, frame, null));
        }
    }
}
