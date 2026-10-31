package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.ExactInteger;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtList;
import org.junit.jupiter.api.Test;

class StorageTranslationTest {
    @Test void storedEntitiesAndChunkContainersKeepForeignDimensionAnchors() {
        for (var kind : new StorageTranslation.Kind[]{StorageTranslation.Kind.REGION, StorageTranslation.Kind.ENTITIES}) {
            var entity = new NbtCompound(); entity.putString("id", "minecraft:villager");
            var position = new NbtList();
            position.add(NbtDouble.of(3)); position.add(NbtDouble.of(70)); position.add(NbtDouble.of(5));
            entity.put("Pos", position);
            entity.put("LastDeathLocation", global("minecraft:the_nether", 11));
            var memories = new NbtCompound();
            var local = new NbtCompound(); local.put("value", global("unbound:overworld", 21));
            var foreign = new NbtCompound(); foreign.put("value", global("minecraft:the_end", 31));
            memories.put("minecraft:home", local); memories.put("minecraft:job_site", foreign);
            var brain = new NbtCompound(); brain.put("memories", memories); entity.put("Brain", brain);
            var tag = new NbtCompound(); tag.putString("LodestoneDimension", "minecraft:the_nether");
            var lodestone = new NbtCompound(); lodestone.putInt("X", 41); lodestone.putInt("Y", 42); lodestone.putInt("Z", 43);
            tag.put("LodestonePos", lodestone); var item = new NbtCompound(); item.put("tag", tag);
            var inventory = new NbtList(); inventory.add(item); entity.put("Inventory", inventory);
            var original = entity.copy(); var entities = new NbtList(); entities.add(entity);
            var root = new NbtCompound(); root.put(kind == StorageTranslation.Kind.REGION ? "entities" : "Entities", entities);
            StorageTranslation.stamp(root, 0, 0);
            var key = new LogicalChunkKey(new SpaceId("unbound:overworld"), ExactInteger.ONE, ExactInteger.ONE);
            StorageTranslation.toCurrent(kind, root, key, 1, -1);
            assertEquals(19, entity.getList("Pos", 6).getDouble(0));
            assertEquals(-11, entity.getList("Pos", 6).getDouble(2));
            assertArrayEquals(new int[]{37, 22, 7}, local.getCompound("value").getIntArray("pos"));
            assertEquals(original.getCompound("LastDeathLocation"), entity.getCompound("LastDeathLocation"));
            assertEquals(original.getCompound("Brain").getCompound("memories").get("minecraft:job_site"), foreign);
            assertEquals(original.getList("Inventory", 10), inventory);
            assertFalse(root.contains(StorageTranslation.STAMP));
        }
    }

    @Test void slabStorageKeysDoNotBecomeAnchorDimensions() {
        var entity = new NbtCompound(); entity.putString("id", "minecraft:villager");
        entity.put("LastDeathLocation", global("unbound:overworld", 8));
        var list = new NbtList(); list.add(entity);
        var root = new NbtCompound(); root.put("Entities", list);
        StorageTranslation.stamp(root, 0, 0);
        var key = new LogicalChunkKey(new SpaceId("unbound:overworld/yslab1"), ExactInteger.ONE, ExactInteger.ONE);
        StorageTranslation.toCurrent(StorageTranslation.Kind.ENTITIES, root, key, 1, -1, "unbound:overworld");
        assertArrayEquals(new int[]{24, 9, -6}, entity.getCompound("LastDeathLocation").getIntArray("pos"));
    }

    private static NbtCompound global(String dimension, int x) {
        var value = new NbtCompound(); value.putString("dimension", dimension);
        value.putIntArray("pos", new int[]{x, x + 1, x + 2}); return value;
    }
}
