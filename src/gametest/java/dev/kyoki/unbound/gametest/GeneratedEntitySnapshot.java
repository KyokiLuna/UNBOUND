package dev.kyoki.unbound.gametest;

import dev.kyoki.unbound.state.PositionShifter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;

/** Fresh-generation entity data missing from ChunkSerializer's FULL-chunk representation. */
final class GeneratedEntitySnapshot {
    private GeneratedEntitySnapshot() { }

    /**
     * The public long overload delegates to ServerEntityManager.isLoaded, whose LOADED state is assigned only after
     * loadChunks has drained that chunk's disk-read result and registered its entities. FULL alone does not imply this.
     * Callers must keep the FULL ticket alive while yielding ticks until this returns true.
     */
    static boolean ready(ServerWorld world, int cx, int cz) {
        return world.getChunkManager().getWorldChunk(cx, cz) != null && world.isChunkLoaded(ChunkPos.toLong(cx, cz));
    }

    static void assertNoPending(ServerWorld world, int cx, int cz) {
        if (!ready(world, cx, cz)) {
            throw new IllegalStateException("Entity snapshot requires a resident FULL chunk with completed entity loading: "
                    + world.getRegistryKey().getValue() + " " + cx + "," + cz + "; keep its ticket alive and yield ticks until ready()");
        }
    }

    /**
     * Capture every tracked non-player whose actual position belongs to this chunk, with no Y/bounding-box exclusions.
     * Each passenger is included in its own right AND kept in its vehicle's saved passenger tree. This preserves every
     * entity in the requested chunk and the ordered riding relationship instead of silently discarding either view.
     */
    static List<String> capture(ServerWorld world, int cx, int cz) {
        assertNoPending(world, cx, cz);
        int dx = Math.multiplyExact(Math.negateExact(cx), 16), dz = Math.multiplyExact(Math.negateExact(cz), 16);
        List<String> result = new ArrayList<>();
        for (Entity entity : world.iterateEntities()) {
            if (entity instanceof PlayerEntity || entity.getChunkPos().x != cx || entity.getChunkPos().z != cz) continue;
            NbtCompound saved = new NbtCompound();
            // saveNbt would skip passengers; saveSelfNbt keeps their complete persisted gameplay state.
            if (!entity.saveSelfNbt(saved)) {
                throw new IllegalStateException("Cannot serialize generated entity " + entity.getType() + " in " + cx + "," + cz);
            }
            PositionShifter.shiftDeep(saved, dx, dz);
            canonicalEntity(saved);
            // StringNbtWriter (used by NbtCompound.asString) sorts compound keys recursively, retaining list order.
            result.add(saved.asString());
        }
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    private static void canonicalEntity(NbtCompound entity) {
        // Entity.random is Random.create(); its UUID is MathHelper.randomUuid(random), not worldgen identity.
        // Entity.writeNbt saves that root UUID and recursively saves Passengers. Its network int id is NOT saved;
        // "id" here is the entity TYPE and must remain. Owner, Leash, modifier and other gameplay UUIDs remain too.
        entity.remove(Entity.UUID_KEY);
        if (entity.contains("Attributes", NbtElement.LIST_TYPE)) {
            NbtList attributes = entity.getList("Attributes", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < attributes.size(); i++) {
                NbtCompound attribute = attributes.getCompound(i);
                if (attribute.contains("Modifiers", NbtElement.LIST_TYPE))
                    sortUnordered(attribute.getList("Modifiers", NbtElement.COMPOUND_TYPE));
            }
            // AttributeContainer.custom is a map; EntityAttributeInstance.persistentModifiers is a set.
            sortUnordered(attributes);
        }
        // Entity.commandTags is a set. No other list, especially Passengers/Inventory, is reordered.
        if (entity.contains("Tags", NbtElement.LIST_TYPE)) sortUnordered(entity.getList("Tags", NbtElement.STRING_TYPE));
        if (entity.contains(Entity.PASSENGERS_KEY, NbtElement.LIST_TYPE)) {
            NbtList passengers = entity.getList(Entity.PASSENGERS_KEY, NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < passengers.size(); i++) canonicalEntity(passengers.getCompound(i));
        }
    }

    private static void sortUnordered(NbtList list) {
        List<NbtElement> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparing(NbtElement::asString));
        list.clear();
        list.addAll(sorted);
    }
}
