package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.UUID;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LogicalTravelTest {
    @BeforeAll static void bootstrap() { SharedConstants.createGameVersion(); Bootstrap.initialize(); }
    @Test void logicalEntrySurvivesNetherMovementAndParkingButClearsOnlyOnGenuineDeparture() {
        var overworld = at("unbound:overworld", 0); var nether = at("unbound:the_nether", 0);
        var limbo = at("unbound_limbo:limbo", 0); var end = at("unbound:the_end", 0);
        assertEquals(overworld, LogicalTravel.nextEntry(null, overworld, nether));
        assertEquals(overworld, LogicalTravel.nextEntry(overworld, nether, at("unbound:the_nether", 7000)));
        assertEquals(overworld, LogicalTravel.nextEntry(overworld, nether, limbo));
        assertEquals(overworld, LogicalTravel.nextEntry(overworld, limbo, nether));
        assertEquals(overworld, LogicalTravel.nextEntry(overworld, null, nether));
        assertNull(LogicalTravel.nextEntry(overworld, nether, overworld));
        assertNull(LogicalTravel.nextEntry(overworld, nether, end));
    }
    @Test void pendingJourneyRetainsIdentityExactSourceTargetAndPortalOrientationAcrossReopen() {
        var frame = FrameState.zero(new SpaceId("unbound:overworld"))
                .moved(ExactInteger.parse("2^(10^100)"), ExactInteger.ZERO, ExactInteger.ZERO).movedPages(-7);
        var source = frame.capture(-17.5, -300, 3.25); var target = at("unbound:the_nether", 3);
        var journey = new LogicalTravel.Journey(UUID.randomUUID(), source, target, 90f, -13f, source);
        var json = new com.google.gson.Gson().fromJson(LogicalTravel.pending(null, journey).toString(), com.google.gson.JsonObject.class);
        assertEquals(journey, LogicalTravel.pending(null, json));
    }
    @Test void historicalTargetOnlyJournalDoesNotInventAnEntryOrSourceDimension() {
        var target = at("unbound:the_nether", 37);
        var restored = LogicalTravel.pending(null, GameplayAddresses.encode(target));
        assertEquals(target, restored.target()); assertNull(restored.source()); assertNotNull(restored.id());
        assertNull(restored.yaw()); assertNull(restored.pitch());
    }
    private static GameplayPosition at(String space, int x) { return FrameState.zero(new SpaceId(space)).capture(x, 64, 0); }
}
