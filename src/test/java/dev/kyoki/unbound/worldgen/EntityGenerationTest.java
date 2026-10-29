package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.decoration.ArmorStandEntity;
import org.junit.jupiter.api.Test;

/** Actual vanilla constructors observe the scoped hook before subclass RNG fields are initialized. */
class EntityGenerationTest {
    @Test void freshModifierConstructorIdsMatchAcrossFramesAndPreserveExplicitGameplayIds() {
        var sampling = new WorldgenSampling(41);
        var frame = WorldgenSampling.tileFrame(BigInteger.TEN.pow(12), BigInteger.TEN.pow(12).negate());
        var first = sampling.logical.context(frame);
        var shifted = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        var a = EntityGeneration.call(first, EntityGeneration.Stage.POPULATION, 100, 200,
                () -> List.of(freshModifier("Random spawn bonus"), freshModifier("Random spawn bonus")));
        var b = EntityGeneration.call(shifted, EntityGeneration.Stage.POPULATION,
                100 - FrameConstants.SECTOR_CHUNKS, 200 + FrameConstants.SECTOR_CHUNKS,
                () -> List.of(freshModifier("Random spawn bonus"), freshModifier("Random spawn bonus")));
        assertEquals(a.get(0).getId(), b.get(0).getId(), "MobEntity.initialize persists this fresh modifier UUID");
        assertEquals(a.get(1).getId(), b.get(1).getId());
        assertNotEquals(a.get(0).getId(), a.get(1).getId());
        assertEquals(0.125, b.get(0).getValue());
        assertEquals(EntityAttributeModifier.Operation.MULTIPLY_BASE, b.get(0).getOperation());
        var differentName = EntityGeneration.call(first, EntityGeneration.Stage.POPULATION, 100, 200,
                () -> freshModifier("Different bonus"));
        var differentStage = EntityGeneration.call(first, EntityGeneration.Stage.FEATURES, 100, 200,
                () -> freshModifier("Random spawn bonus"));
        assertNotEquals(a.get(0).getId(), differentName.getId());
        assertNotEquals(a.get(0).getId(), differentStage.getId());
        UUID gameplayId = UUID.fromString("12345678-1234-4234-9234-123456789abc");
        var explicit = EntityGeneration.call(first, EntityGeneration.Stage.POPULATION, 100, 200,
                () -> new EntityAttributeModifier(gameplayId, "Fixed gameplay id", 2.0,
                        EntityAttributeModifier.Operation.ADDITION));
        assertEquals(gameplayId, explicit.getId(), "explicit UUID constructors must never be rewritten");
        assertFalse(EntityGeneration.active());
        assertNotEquals(freshModifier("Random spawn bonus").getId(), freshModifier("Random spawn bonus").getId(),
                "outside generation, fresh modifiers retain vanilla random identities");
    }

    private static EntityAttributeModifier freshModifier(String name) {
        return new EntityAttributeModifier(name, 0.125, EntityAttributeModifier.Operation.MULTIPLY_BASE);
    }

    @Test void livingConstructorMathRandomUsesTheSameScopedStreamBeforeFeatureNbtIsWritten() {
        var sampling = new WorldgenSampling(41);
        var frame = WorldgenSampling.tileFrame(BigInteger.TEN.pow(12), BigInteger.TEN.pow(12).negate());
        var first = sampling.logical.context(frame);
        var shifted = sampling.logical.context(frame.moved(BigInteger.ONE.negate(), BigInteger.ONE, BigInteger.ZERO));
        // ArmorStand's real constructor traverses LivingEntity, but unlike MobEntity does not consult a world.
        ArmorStandEntity a = EntityGeneration.call(first, EntityGeneration.Stage.FEATURES, 100, 200,
                () -> new ArmorStandEntity(EntityType.ARMOR_STAND, null));
        ArmorStandEntity b = EntityGeneration.call(shifted, EntityGeneration.Stage.FEATURES,
                100 + FrameConstants.SECTOR_CHUNKS, 200 - FrameConstants.SECTOR_CHUNKS,
                () -> new ArmorStandEntity(EntityType.ARMOR_STAND, null));
        assertEquals(a.getUuid(), b.getUuid());
        assertEquals(a.randomSmallSeed, b.randomSmallSeed);
        assertEquals(a.randomLargeSeed, b.randomLargeSeed);
        assertEquals(a.getYaw(), b.getYaw(), "LivingEntity's constructor yaw is persisted by constructor-only feature entities");
        assertFalse(EntityGeneration.active());
    }

    @Test void itemConstructorValuesMatchAcrossPhysicalFramesWithoutResettingNetworkIds() {
        var sampling = new WorldgenSampling(41);
        var frame = WorldgenSampling.tileFrame(BigInteger.TEN.pow(30), BigInteger.TEN.pow(30).negate());
        var first = sampling.logical.context(frame);
        var shifted = sampling.logical.context(frame.moved(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        // This vanilla constructor only needs the EntityType/its data tracker; no world is consulted and no mock is used.
        ItemEntity a = EntityGeneration.call(first, EntityGeneration.Stage.POPULATION, 100, 200, () -> new ItemEntity(EntityType.ITEM, null));
        ItemEntity b = EntityGeneration.call(shifted, EntityGeneration.Stage.POPULATION,
                100 - FrameConstants.SECTOR_CHUNKS, 200 + FrameConstants.SECTOR_CHUNKS, () -> new ItemEntity(EntityType.ITEM, null));
        assertEquals(a.getUuid(), b.getUuid());
        assertEquals(a.uniqueOffset, b.uniqueOffset);
        assertEquals(a.getYaw(), b.getYaw());
        assertNotEquals(a.getId(), b.getId(), "ephemeral network ids must remain distinct");
        assertFalse(EntityGeneration.active());
    }

    @Test void stageTypeAndCreationOrdinalGiveDifferentActualEntityIdentities() {
        var sampling = new WorldgenSampling(41);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        List<ItemEntity> pair = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES, 1, 2,
                () -> List.of(new ItemEntity(EntityType.ITEM, null), new ItemEntity(EntityType.ITEM, null)));
        ItemEntity population = EntityGeneration.call(context, EntityGeneration.Stage.POPULATION, 1, 2,
                () -> new ItemEntity(EntityType.ITEM, null));
        ExperienceOrbEntity differentType = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES, 1, 2,
                () -> new ExperienceOrbEntity(EntityType.EXPERIENCE_ORB, null));
        assertNotEquals(pair.get(0).getUuid(), pair.get(1).getUuid());
        assertNotEquals(pair.get(0).getUuid(), population.getUuid());
        assertNotEquals(pair.get(0).getUuid(), differentType.getUuid());
    }

    @Test void exceptionalOperationsRestoreScopeAndDoNotLeakTheCreationOrdinal() {
        var sampling = new WorldgenSampling(41);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var failure = new IllegalStateException("intentional fixture failure");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> EntityGeneration.run(context,
                EntityGeneration.Stage.FEATURES, 1, 2, () -> { new ItemEntity(EntityType.ITEM, null); throw failure; })));
        assertFalse(EntityGeneration.active());
        var a = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES, 1, 2, () -> new ItemEntity(EntityType.ITEM, null));
        var b = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES, 1, 2, () -> new ItemEntity(EntityType.ITEM, null));
        assertEquals(a.getUuid(), b.getUuid());
        assertEquals(a.uniqueOffset, b.uniqueOffset);
    }
}
