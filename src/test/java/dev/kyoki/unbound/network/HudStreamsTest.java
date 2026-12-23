package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.network.packet.s2c.play.KeepAliveS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionTypes;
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

    @Test void placementHookAppliesToThePinnedPlayHandler() {
        assertTrue(java.util.Arrays.stream(net.minecraft.server.network.ServerPlayNetworkHandler.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("unbound$beforeNativePlacement")));
    }

    @Test void nativePlacementsRetireTheTransferEvenWithTheSameHandlerFrameAndPose() throws Exception {
        var frame = FrameState.zero(new SpaceId("pack:valley"));
        var connection = new Connection(UUID.randomUUID());
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var respawn = new PlayerRespawnS2CPacket(
                DimensionTypes.OVERWORLD, World.OVERWORLD,
                0, GameMode.SURVIVAL, null, false, false, (byte)0, Optional.empty(), 0);
        var correction = new PlayerPositionLookS2CPacket(
                0.125, 81, -0.375, 0, 0, Set.of(), 7);
        var keepAlive = new KeepAliveS2CPacket(7);
        try (var streams = new HudStreams<Connection>()) {
            for (var packet : List.of(respawn, correction)) {
                var old = streams.open(connection, frame, null);
                var page = old.ready.get(10, TimeUnit.SECONDS);
                old.sent(page);
                assertNull(streams.beforePlacement(connection, keepAlive, true));
                assertSame(old, streams.open(connection, frame, null));
                var retired = streams.beforePlacement(connection, packet, true);
                assertNotSame(old, streams.open(connection, frame, null), "completed transfer cannot survive placement");
                assertEquals(old.sender.id(), retired.transfer());
                assertNull(retired.resume());

                var current = streams.open(connection, frame, null);
                assertNotEquals(old.sender.id(), current.sender.id());
                var next = current.ready;
                streams.ack(connection, old.sender.id(), page.cursor());
                assertSame(next, current.ready);
                assertEquals(current.sender.id(), streams.beforePlacement(connection, packet, true).transfer());
                assertNull(streams.beforePlacement(connection, packet, true), "duplicate before any new origin");
            }
        }
    }

    @Test void placementWhileAWriterWaitsForCreditDoesNotLeaveTheNextStreamBlocked() throws Exception {
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var connection = new Connection(UUID.randomUUID());
        var origin = CoordinateText.parse(frame.space(), "10^(10^100)", "-0." + "12".repeat(2200), "TREE(3)-2");
        var correction = new PlayerPositionLookS2CPacket(
                11, 0, 0, 0, 0, Set.of(), 10);
        try (var streams = new HudStreams<Connection>()) {
            var old = streams.open(connection, frame, origin);
            var page = old.ready.get(10, TimeUnit.SECONDS);
            assertNotNull(page.next());
            old.sent(page);
            assertEquals(old.sender.id(), streams.beforePlacement(connection, correction, true).transfer());
            var current = streams.open(connection, frame, origin);
            var start = current.ready.get(10, TimeUnit.SECONDS);
            current.sent(start);
            streams.ack(connection, page.transfer(), page.cursor());
            assertNull(current.ready);
            streams.ack(connection, start.transfer(), start.cursor());
            assertEquals(start.next(), current.ready.get(10, TimeUnit.SECONDS).cursor());
        }
    }

    @Test void fullyAcknowledgedOriginResumesOnlyWithAFreshTokenAndUnchangedBinding() throws Exception {
        var frame = FrameState.zero(new SpaceId("pack:valley"));
        var connection = new Connection(UUID.randomUUID());
        var origin = CoordinateText.parse(frame.space(), "10^(10^100)", "-0." + "12".repeat(2200), "TREE(3)-2");
        var correction = new PlayerPositionLookS2CPacket(1, 2, 3, 0, 0, Set.of(), 8);
        try (var streams = new HudStreams<Connection>()) {
            var session = streams.open(connection, frame, origin);
            session.last = new HudPageTransport.Local(session.transfer, 1, 2, 3);
            int pages = 0;
            while (session.ready != null) {
                var page = session.ready.get(10, TimeUnit.SECONDS);
                session.sent(page);
                streams.ack(connection, page.transfer(), page.cursor());
                pages++;
            }
            assertTrue(pages > 2);
            for (int i = 0; i < 10; i++) {
                var previous = session.transfer;
                var change = streams.beforePlacement(connection, correction, true);
                assertEquals(previous, change.transfer());
                assertNotNull(change.resume());
                assertNotEquals(previous, change.resume());
                assertNull(session.last);
                assertNull(streams.beforePlacement(connection, correction, true));
                assertSame(session, streams.open(connection, frame, origin));
                assertEquals(change.resume(), session.transfer);
                assertNull(session.ready, "retaining a confirmed origin must not start another page");
                session.last = new HudPageTransport.Local(session.transfer, 1, 2, 3);
            }
            var last = streams.beforePlacement(connection, correction, true);
            var replacement = streams.open(connection, frame, null);
            assertNotEquals(last.resume(), replacement.transfer);
            assertNotNull(replacement.ready);
            var page = replacement.ready.get(10, TimeUnit.SECONDS);
            replacement.sent(page);
            streams.ack(connection, page.transfer(), page.cursor());
            replacement.last = new HudPageTransport.Local(replacement.transfer, 1, 2, 3);
            assertNull(streams.beforePlacement(connection, correction, false).resume());
            assertNotSame(replacement, streams.open(connection, frame, null));
        }
    }
}
