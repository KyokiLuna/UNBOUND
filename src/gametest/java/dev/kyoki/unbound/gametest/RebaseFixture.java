package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;

/**
 * A square of the flat test dimension, defined by LOGICAL chunk coordinates so it can be found again under any frame: generated once
 * (with real village/outpost structures), then planted with sentinels (one entity or block entity per kind of position-bearing field)
 * and every entity frozen, so any later difference is the rebase and not the passage of time.
 */
final class RebaseFixture {
    /** Edge of the square in chunks. Fixed when the fixture is first built in a JVM. */
    static int size = 32;
    /** Y at which entities and block entities stand: just above the flat test world's grass layer (standard height: min_y -64, grass at -60). */
    static final int STAND_Y = -59;

    private static BigInteger logicalX, logicalZ;     // logical chunk coordinates of the square's base corner
    private static boolean ready;
    /** Relative block offsets (x, z) of the planted scheduled ticks. Fixed by the planting code, so a second JVM can re-derive them. */
    private static final List<int[]> TICK_SPOTS = new ArrayList<>();
    static { for (int i = 0; i < 6; i++) TICK_SPOTS.add(new int[]{100 + i * 3, 100 + i * 5}); }

    private RebaseFixture() { }

    static boolean ready() { return ready; }

    static BigInteger logicalX() { return logicalX; }
    static BigInteger logicalZ() { return logicalZ; }

    /** Adopt a square that an earlier server lifetime built and saved (the kill test recovers it in a new JVM). */
    static void adopt(BigInteger lx, BigInteger lz, int edge) { logicalX = lx; logicalZ = lz; size = edge; ready = true; }

    // ------------------------------------------------------------------ geometry

    static BigInteger chunksPerSector() { return BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS); }

    /** Physical base chunk of the fixture square under {@code frame}. Fails if the square would not fit the physical window. */
    static int baseChunkX(FrameState f) { return logicalX.subtract(f.origin().sectorX().toBigIntegerExact().multiply(chunksPerSector())).intValueExact(); }
    static int baseChunkZ(FrameState f) { return logicalZ.subtract(f.origin().sectorZ().toBigIntegerExact().multiply(chunksPerSector())).intValueExact(); }

    // ------------------------------------------------------------------ loading a square (forced chunks, so entities tick and load)

    /** Steps that force-load a physical chunk square, wait until blocks and entities are all present and stable, and leave it loaded. */
    /** When set (a snapshot from another lifetime), loading also waits until at least this many non-player entities are present: entity IO is asynchronous. */
    static int expectEntities = 0;

    static List<Step> load(ServerWorld w, int[] base, int size) {
        int[] ticks = {0}, last = {-1}, stable = {0};
        return List.of(
                once(() -> { for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) w.setChunkForced(base[0] + x, base[1] + z, true); }),
                () -> {
                    ticks[0]++;
                    for (int z = 0; z < size; z++) for (int x = 0; x < size; x++)
                        if (w.getChunk(base[0] + x, base[1] + z, net.minecraft.world.chunk.ChunkStatus.FULL, false) == null) return false;
                    int n = count(w, base, size);
                    stable[0] = n == last[0] ? stable[0] + 1 : 0;
                    last[0] = n;
                    return ticks[0] >= 10 && stable[0] >= 5 && (n >= expectEntities || ticks[0] > 1200);
                });
    }

    static Step unload(ServerWorld w, int[] base, int size) {
        return once(() -> { for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) w.setChunkForced(base[0] + x, base[1] + z, false); });
    }

    static int count(ServerWorld w, int[] base, int size) {
        return w.getOtherEntities(null, new Box(base[0] * 16.0, w.getBottomY(), base[1] * 16.0, (base[0] + size) * 16.0, w.getTopY(), (base[1] + size) * 16.0), e -> !(e instanceof PlayerEntity)).size();
    }

    /** Wait until the world has nothing loaded again (the square has been saved and released). */
    static Step drained(ServerWorld w) { return until(() -> w.getChunkManager().getLoadedChunkCount() == 0 && !w.iterateEntities().iterator().hasNext()); }

    // ------------------------------------------------------------------ building the fixture

    static List<Step> ensure(ServerWorld w, int edge, Snapshot[] out) {
        if (ready) {
            if (edge > size) throw new IllegalStateException("fixture was built with " + size + " chunks; cannot satisfy " + edge);
            return List.of();
        }
        size = edge;
        FrameState f = state(w);
        logicalX = f.origin().sectorX().toBigIntegerExact().multiply(chunksPerSector()).add(BigInteger.valueOf(-size / 2));
        logicalZ = f.origin().sectorZ().toBigIntegerExact().multiply(chunksPerSector()).add(BigInteger.valueOf(-size / 2));
        int[] base = {baseChunkX(f), baseChunkZ(f)};
        List<Step> steps = new ArrayList<>(load(w, base, size));
        steps.add(once(() -> { purgeNatural(w, base); plant(w, base); freeze(w, base); expectEntities = planted; }));
        // Give worldgen time to finish around the square (villagers and animals are placed when neighbouring chunks complete), then drop them again:
        // only the sentinels may exist, frozen, or two looks at the square would differ by who walked where in between.
        int[] settle = {0};
        steps.add(until(() -> ++settle[0] > 300));
        steps.add(once(() -> { purgeNatural(w, base); freeze(w, base); w.save(null, true, false); }));
        steps.add(once(() -> {
            Snapshot s = Snapshot.take(w, base[0], base[1], size);
            if (out != null) out[0] = s;
            check(s.structures.size() >= 1, "fixture needs at least one real structure start, got " + s.structures.size());
            check(s.pois.size() >= 1, "fixture needs points of interest");
            check(s.blockEntities.size() >= 8, "fixture needs block entities, got " + s.blockEntities.size());
            check(s.entities.size() >= 8, "fixture needs entities, got " + s.entities.size());
            ready = true;
        }));
        steps.add(unload(w, base, size));
        steps.add(drained(w));
        return steps;
    }

    private static void check(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }

    /** Removes everything that is not one of our sentinels (their UUIDs are name-based, version 3): villagers and animals from worldgen keep acting however they are frozen. */
    static void purgeNatural(ServerWorld w, int[] base) {
        for (Entity e : w.getOtherEntities(null, new Box(base[0] * 16.0, w.getBottomY(), base[1] * 16.0, (base[0] + size) * 16.0, w.getTopY(), (base[1] + size) * 16.0), x -> !(x instanceof PlayerEntity))) {
            if (e.getUuid().version() != 3) e.discard();
        }
    }

    static void freeze(ServerWorld w, int[] base) {
        for (Entity e : w.getOtherEntities(null, new Box(base[0] * 16.0, w.getBottomY(), base[1] * 16.0, (base[0] + size) * 16.0, w.getTopY(), (base[1] + size) * 16.0), x -> !(x instanceof PlayerEntity))) {
            if (e instanceof MobEntity m) { m.setAiDisabled(true); m.setPersistent(); }
            e.setNoGravity(true);
            e.setInvulnerable(true);   // some placed mobs sit inside structure blocks and would otherwise suffocate between two looks
            e.setVelocity(0, 0, 0);
        }
    }

    // ------------------------------------------------------------------ sentinels

    private static NbtCompound ent(String id, int n, double x, double y, double z) {
        NbtCompound c = new NbtCompound();
        c.putString("id", id);
        NbtList pos = new NbtList();
        pos.add(NbtDouble.of(x)); pos.add(NbtDouble.of(y)); pos.add(NbtDouble.of(z));
        c.put("Pos", pos);
        c.put("UUID", NbtHelper.fromUuid(UUID.nameUUIDFromBytes(("unbound-sentinel-" + n).getBytes())));
        c.putBoolean("NoAI", true); c.putBoolean("NoGravity", true); c.putBoolean("Silent", true); c.putBoolean("PersistenceRequired", true);
        return c;
    }

    private static NbtCompound xyz(int x, int y, int z) {
        NbtCompound c = new NbtCompound();
        c.putInt("X", x); c.putInt("Y", y); c.putInt("Z", z);
        return c;
    }

    private static int planted;

    private static void spawn(ServerWorld w, NbtCompound nbt) {
        planted++;
        Entity e = EntityType.loadEntityWithPassengers(nbt, w, x -> x);
        if (e == null) throw new IllegalStateException("could not create sentinel " + nbt.getString("id"));
        w.spawnNewEntityAndPassengers(e);
    }

    private static void plant(ServerWorld w, int[] baseChunk) {
        planted = 0;
        int bx = baseChunk[0] << 4, bz = baseChunk[1] << 4, y = STAND_Y;
        String dim = w.getRegistryKey().getValue().toString();

        // entities: one per kind of position-bearing field
        NbtCompound stand = ent("minecraft:armor_stand", 0, bx + 40.5, y, bz + 40.5);
        stand.putBoolean("Marker", true);
        spawn(w, stand);

        NbtCompound bee = ent("minecraft:bee", 1, bx + 60.25, y + 1, bz + 60.75);
        bee.put("HivePos", xyz(bx + 70, y, bz + 70)); bee.put("FlowerPos", xyz(bx + 71, y, bz + 72));
        spawn(w, bee);

        NbtCompound villager = ent("minecraft:villager", 2, bx + 100.5, y, bz + 100.5);
        NbtCompound memories = new NbtCompound();
        for (String m : new String[]{"minecraft:home", "minecraft:job_site", "minecraft:meeting_point"}) {
            NbtCompound gp = new NbtCompound();
            gp.putString("dimension", dim);
            gp.putIntArray("pos", new int[]{bx + 101, y, bz + 102 + m.length()});
            NbtCompound mem = new NbtCompound();
            mem.put("value", gp);
            memories.put(m, mem);
        }
        NbtCompound brain = new NbtCompound();
        brain.put("memories", memories);
        villager.put("Brain", brain);
        spawn(w, villager);

        BlockPos knotPos = new BlockPos(bx + 130, y, bz + 130);
        NbtCompound knot = ent("minecraft:leash_knot", 3, knotPos.getX() + 0.5, y + 0.5, knotPos.getZ() + 0.5);
        knot.putInt("TileX", knotPos.getX()); knot.putInt("TileY", y); knot.putInt("TileZ", knotPos.getZ());
        spawn(w, knot);
        NbtCompound cow = ent("minecraft:cow", 4, bx + 131.5, y, bz + 130.5);
        cow.put("Leash", xyz(knotPos.getX(), y, knotPos.getZ()));
        spawn(w, cow);

        BlockPos framePos = new BlockPos(bx + 160, y, bz + 160);
        w.setBlockState(framePos.down(), Blocks.STONE.getDefaultState());
        NbtCompound frame = ent("minecraft:item_frame", 5, framePos.getX() + 0.5, y + 0.03, framePos.getZ() + 0.5);
        frame.putInt("TileX", framePos.getX()); frame.putInt("TileY", y); frame.putInt("TileZ", framePos.getZ());
        frame.putByte("Facing", (byte) 1);
        NbtCompound item = new NbtCompound();
        item.putString("id", "minecraft:diamond"); item.putByte("Count", (byte) 1);
        frame.put("Item", item);
        spawn(w, frame);

        NbtCompound drop = ent("minecraft:item", 6, bx + 190.5, y, bz + 190.5);
        NbtCompound stack = new NbtCompound();
        stack.putString("id", "minecraft:emerald"); stack.putByte("Count", (byte) 3);
        drop.put("Item", stack); drop.putShort("Age", (short) -32768); drop.putShort("PickupDelay", (short) 32767);
        spawn(w, drop);

        NbtCompound turtle = ent("minecraft:turtle", 7, bx + 220.5, y, bz + 220.5);
        turtle.putInt("HomePosX", bx + 221); turtle.putInt("HomePosY", y); turtle.putInt("HomePosZ", bz + 222);
        turtle.putInt("TravelPosX", bx + 225); turtle.putInt("TravelPosY", y); turtle.putInt("TravelPosZ", bz + 226);
        turtle.putBoolean("HasEgg", false);
        spawn(w, turtle);

        spawn(w, ent("minecraft:minecart", 8, bx + 250.5, y, bz + 250.5));
        spawn(w, ent("minecraft:boat", 9, bx + 240.5, y, bz + 240.5));

        // block entities (the vanilla block places the real block entity; its data is then loaded from NBT where the type stores positions)
        place(w, new BlockPos(bx + 200, y, bz + 20), Blocks.CHEST, nbt -> {
            NbtList items = new NbtList();
            NbtCompound slot = new NbtCompound();
            slot.putByte("Slot", (byte) 0); slot.putString("id", "minecraft:gold_ingot"); slot.putByte("Count", (byte) 7);
            items.add(slot);
            nbt.put("Items", items);
        });
        place(w, new BlockPos(bx + 201, y, bz + 21), Blocks.FURNACE, nbt -> nbt.putShort("BurnTime", (short) 0));
        place(w, new BlockPos(bx + 202, y, bz + 22), Blocks.BARREL, nbt -> { });
        place(w, new BlockPos(bx + 203, y, bz + 23), Blocks.BEE_NEST, nbt -> nbt.put("FlowerPos", xyz(bx + 210, y, bz + 211)));
        place(w, new BlockPos(bx + 204, y, bz + 24), Blocks.HOPPER, nbt -> { });
        place(w, new BlockPos(bx + 205, y, bz + 25), Blocks.LECTERN, nbt -> { });

        // scheduled block and fluid ticks, far enough in the future that they stay put for the whole test
        for (int i = 0; i < 6; i++) {
            BlockPos p = new BlockPos(bx + 100 + i * 3, y, bz + 100 + i * 5);
            w.setBlockState(p, Blocks.STONE.getDefaultState());
            w.scheduleBlockTick(p, Blocks.STONE, 10_000_000 + i);
        }
    }

    private interface NbtEdit { void edit(NbtCompound nbt); }

    private static void place(ServerWorld w, BlockPos pos, net.minecraft.block.Block block, NbtEdit edit) {
        w.setBlockState(pos, block.getDefaultState());
        BlockEntity be = w.getBlockEntity(pos);
        if (be == null) throw new IllegalStateException(block + " has no block entity at " + pos);
        NbtCompound nbt = be.createNbt();
        edit.edit(nbt);
        be.readNbt(nbt);
        be.markDirty();
    }

    /** The planted scheduled ticks must still be queued, at the same logical spots, under {@code f}. Returns failures. */
    static List<String> checkTicks(ServerWorld w, FrameState f) {
        List<String> bad = new ArrayList<>();
        int bx = baseChunkX(f) << 4, bz = baseChunkZ(f) << 4;
        for (int[] s : TICK_SPOTS) {
            BlockPos p = new BlockPos(bx + s[0], STAND_Y, bz + s[1]);
            if (!w.getBlockTickScheduler().isQueued(p, Blocks.STONE)) {
                StringBuilder where = new StringBuilder();
                for (int ox = -3; ox <= 3; ox++) for (int oz = -3; oz <= 3; oz++)
                    if (w.getBlockTickScheduler().isQueued(p.add(ox * 16, 0, oz * 16), Blocks.STONE)) where.append(" found@chunk-offset(" + ox + "," + oz + ")");
                bad.add("scheduled block tick missing at " + p + " (block there: " + w.getBlockState(p).getBlock() + ", chunk loaded: " + w.isChunkLoaded(p) + ", total queued: " + w.getBlockTickScheduler().getTickCount() + where + ")");
            }
        }
        return bad;
    }

    static int[] baseChunk(FrameState f) { return new int[]{baseChunkX(f), baseChunkZ(f)}; }
}
