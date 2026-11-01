package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.ZombieSiegeManager;
import net.minecraft.world.WanderingTraderManager;
import net.minecraft.world.spawner.CatSpawner;
import net.minecraft.world.spawner.PatrolSpawner;
import net.minecraft.world.spawner.PhantomSpawner;
import org.junit.jupiter.api.Test;

class LogicalOverworldGameplayTest {
    @Test void nativeOverworldSpecialSpawnersKeepOrderAndIndependentInstances() {
        var first = LogicalOverworldGameplay.createSpawners(properties(new LogicalOverworldGameplay.TraderState()));
        var second = LogicalOverworldGameplay.createSpawners(properties(new LogicalOverworldGameplay.TraderState()));
        assertEquals(List.of(PhantomSpawner.class, PatrolSpawner.class, CatSpawner.class, ZombieSiegeManager.class,
                WanderingTraderManager.class), first.stream().map(Object::getClass).toList());
        for (int i = 0; i < first.size(); i++) assertNotSame(first.get(i), second.get(i));
    }

    @Test void nativeTraderInitializationAndSavedCountdownBelongOnlyToTheLogicalWorld() {
        var state = new LogicalOverworldGameplay.TraderState(); var properties = properties(state);
        new WanderingTraderManager(properties);
        assertEquals(24000, properties.getWanderingTraderSpawnDelay());
        assertEquals(25, properties.getWanderingTraderSpawnChance()); assertTrue(state.isDirty());
        var id = UUID.randomUUID(); properties.setWanderingTraderSpawnDelay(13200);
        properties.setWanderingTraderSpawnChance(50); properties.setWanderingTraderId(id);
        var reopened = LogicalOverworldGameplay.TraderState.read(state.writeNbt(new NbtCompound())); var restored = properties(reopened);
        new WanderingTraderManager(restored);
        assertEquals(13200, restored.getWanderingTraderSpawnDelay()); assertEquals(50, restored.getWanderingTraderSpawnChance());
        assertEquals(id, restored.getWanderingTraderId());
        var other = properties(new LogicalOverworldGameplay.TraderState()); new WanderingTraderManager(other);
        assertEquals(24000, other.getWanderingTraderSpawnDelay()); assertEquals(25, other.getWanderingTraderSpawnChance());
        assertNull(other.getWanderingTraderId());
        restored.setWanderingTraderId(null);
        assertFalse(reopened.writeNbt(new NbtCompound()).containsUuid("trader"));
        assertEquals(13200, reopened.writeNbt(new NbtCompound()).getInt("delay"));
    }

    @Test void siegeStartUsesExactSharedSlotsAcrossSignedPagesAndSymbolicCoordinates() {
        var space = new SpaceId("unbound:overworld"); var huge = ExactInteger.parse("2^(10^100)");
        var source = new FrameState(new SimulationOrigin(space, huge, huge.negate()), huge, 7);
        var state = new LogicalSiegeAnchors.State(); var start = new BlockPos(131077, 300, -131069);
        state.capture(source, start);
        var next = source.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        var shifted = state.project(next, start, -768, 768).orElseThrow();
        assertEquals(new BlockPos(5, 44, 3), shifted);
        var unavailable = next.moved(huge, huge, huge);
        assertTrue(state.project(unavailable, shifted, -768, 768).isEmpty());
        assertEquals(shifted, state.project(next, shifted, -768, 768).orElseThrow());
        assertEquals(start, state.project(source, shifted, -768, 768).orElseThrow());
        assertTrue(new LogicalSiegeAnchors.State().project(source, start, -768, 768).isEmpty(),
                "unknown siege positions never acquire guessed ownership");
    }

    private static net.minecraft.world.level.ServerWorldProperties properties(LogicalOverworldGameplay.TraderState state) {
        // Native trader initialization touches only its three owned fields, never inherited world state.
        return LogicalOverworldGameplay.traderProperties(null, null, state);
    }
}
