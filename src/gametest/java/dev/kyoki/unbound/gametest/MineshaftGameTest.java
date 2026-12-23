package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.state.PositionShifter;
import dev.kyoki.unbound.worldgen.GenerationRawSource;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.MobSpawnerBlockEntity;
import net.minecraft.entity.vehicle.ChestMinecartEntity;
import net.minecraft.loot.LootTables;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.MineshaftGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructureStart;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;

/** D56: one native seed-zero Normal start spanning four real pager regions. */
public final class MineshaftGameTest implements FabricGameTest {
    private static final ChunkPos OWNER = new ChunkPos(4479, 4224);
    private static final int REGION = LogicalRegionKey.REGION_CHUNKS * 16;
    private static final ChunkTicketType<ChunkPos> HOLD = ChunkTicketType.create(
            "unbound_mineshaft", java.util.Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genMineshaftLootContinuity(TestContext c) {
        if (skip(c, "genMineshaftLootContinuity", "single", "write", "verify")) return;
        var world = GenerationGameTest.world(c, GenerationGameTest.key("perf_launch_normal"));
        var fixture = new Fixture(c, world);
        var steps = new ArrayList<Step>();
        steps.add(fixture::prepare);
        if (phase().equals("verify")) {
            steps.add(fixture.visit(0, false));
        } else {
            steps.add(fixture.visit(0, true));
            fixture.shift(steps, 1);
            steps.add(fixture.visit(1, false));
            fixture.shift(steps, -1);
            steps.add(fixture.visit(0, false));
        }
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { fixture.release(); throw failure; }
        }).toList());
    }

    private static final class Fixture {
        private final TestContext c;
        private final ServerWorld world;
        private final File marker;
        private final Structure type;
        private final List<ChunkPos> retained = new ArrayList<>();
        private BlockBox bounds;
        private NbtCompound expected;
        private NativeGenerationProbe.Measurement probe;

        Fixture(TestContext c, ServerWorld world) {
            this.c = c;
            this.world = world;
            marker = world.getServer().getSavePath(WorldSavePath.ROOT).resolve("unbound-mine.nbt").toFile();
            type = world.getRegistryManager().get(RegistryKeys.STRUCTURE).entryOf(StructureKeys.MINESHAFT).value();
        }

        boolean prepare() throws Exception {
            calm(world.getServer());
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            c.assertTrue(world.getSeed() == 0 && state(world).isZero() && generator.preset().equals("normal"),
                    "seed-zero shipping Normal fixture in the original frame");
            var source = new GenerationRawSource(generator, world, generator.context());
            var raw = source.structures(OWNER.x, OWNER.z).getStructureStart(type);
            c.assertTrue(raw != null && raw.getChildren().size() == 152, "native header with all 152 pieces");
            bounds = raw.getBoundingBox();
            if (phase().equals("verify")) {
                var data = NbtIo.readCompressed(marker);
                c.assertTrue(data.getLong("writer") != ProcessHandle.current().pid(), "verification requires a fresh process");
                expected = data.getCompound("snapshot");
            }
            return true;
        }

        void shift(List<Step> steps, int delta) {
            var future = new AtomicReference<CompletableFuture<RebaseEngine.Result>>();
            steps.add(once(() -> future.set(engine(world).request(world, delta, delta, 0))));
            steps.add(until(() -> future.get().isDone()));
            steps.add(once(() -> {
                var result = future.get().join();
                c.assertTrue(result.ok() && result.after().equals(state(world)), "mine frame transaction " + result.message());
                c.assertTrue(world.getEntity(expected.getUuid("looted")) == null, "old frame released the cart");
            }));
        }

        void release() {
            if (probe != null) {
                NativeGenerationProbe.end(probe);
                probe = null;
            }
            for (var pos : retained) world.getChunkManager().removeTicket(HOLD, pos, 0, pos);
            retained.clear();
        }

        Step visit(int sector, boolean fresh) {
            int shift = sector * FrameConstants.SECTOR_CHUNKS;
            return lazy(() -> {
                var cells = new ArrayList<ChunkPos>();
                for (int z = bounds.getMinZ() >> 4; z <= bounds.getMaxZ() >> 4; z++)
                    for (int x = bounds.getMinX() >> 4; x <= bounds.getMaxX() >> 4; x++)
                        cells.add(new ChunkPos(x - shift, z - shift));
                if (sector != 0) Collections.reverse(cells);
                var steps = new ArrayList<Step>();
                // Keep observing between ticks too. A neighbor can promote the next request early.
                steps.add(once(() -> probe = NativeGenerationProbe.begin(world, cells.get(0).x, cells.get(0).z)));
                steps.add(() -> {
                    if (retained.size() == cells.size()) return true;
                    var pos = cells.get(retained.size());
                    world.getChunkManager().addTicket(HOLD, pos, 0, pos);
                    retained.add(pos);
                    var chunk = world.getChunk(pos.x, pos.z);
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(), "lit FULL " + pos);
                    return false;
                });
                long[] started = {0};
                steps.add(() -> {
                    if (started[0] == 0) started[0] = System.nanoTime();
                    for (var pos : cells) if (!GeneratedEntitySnapshot.ready(world, pos.x, pos.z)) {
                        c.assertTrue(System.nanoTime() - started[0] < 120_000_000_000L, "mine entities did not load at " + pos);
                        return false;
                    }
                    return true;
                });
                steps.add(() -> {
                    var actual = snapshot(shift, fresh);
                    var noise = probe.result().getAsJsonObject("public_noise_chunk_calls");
                    for (var cell : cells) c.assertTrue(noise.has(cell.x + "," + cell.z) == fresh,
                            "generation versus persisted load " + cell);
                    if (fresh) {
                        expected = actual;
                        var data = new NbtCompound();
                        data.putLong("writer", ProcessHandle.current().pid());
                        data.put("snapshot", expected);
                        NbtIo.writeCompressed(data, marker);
                    } else c.assertTrue(expected.equals(actual), "mine mismatch " + expected.getKeys().stream()
                            .filter(k -> !expected.get(k).equals(actual.get(k))).toList());
                    System.out.println("UNBOUND_MINE: phase=" + phase() + " fresh=" + fresh + " sector=" + sector
                            + " full=" + retained.size() + " looted=" + actual.getUuid("looted"));
                    release();
                    return true;
                });
                return steps;
            });
        }

        private NbtCompound snapshot(int shift, boolean fresh) {
            var owner = new ChunkPos(OWNER.x - shift, OWNER.z - shift);
            var start = world.getChunk(owner.x, owner.z).getStructureStart(type);
            c.assertTrue(start != null && start.getPos().equals(owner) && start.getChildren().size() == 152,
                    "all native pieces still have one owner");
            var regions = new HashSet<LogicalRegionKey>();
            for (var pos : retained) {
                var key = state(world).chunkKey(pos.x, pos.z);
                c.assertTrue(key.equals(FrameState.zero(state(world).space()).chunkKey(pos.x + shift, pos.z + shift)),
                        "exact logical ownership " + pos);
                regions.add(key.regionAddress().region());
                var chunk = world.getChunk(pos.x, pos.z);
                c.assertTrue(chunk.getStructureReferences(type).contains(owner.toLong()), "missing reference at " + pos);
                var other = chunk.getStructureStart(type);
                c.assertTrue(other == null || !other.hasChildren() || pos.equals(owner), "unexpected other start at " + pos);
            }
            c.assertTrue(regions.size() == 4, "the network crosses both region edges");
            var snapshot = new NbtCompound();
            var starts = new NbtCompound();
            starts.put("minecraft:mineshaft", start.toNbt(StructureContext.from(world), start.getPos()));
            var structures = new NbtCompound();
            structures.put("starts", starts);
            snapshot.put("structures", structures);
            PositionShifter.shiftChunk(snapshot, shift * 16, shift * 16);
            inspectPieces(start, snapshot);
            inspectCarts(start, snapshot, shift * 16, fresh);
            return snapshot;
        }

        private void inspectPieces(StructureStart start, NbtCompound snapshot) {
            var palette = new LinkedHashMap<BlockState, Integer>();
            var pieces = new NbtList();
            int rails = 0, supports = 0, webs = 0, spawners = 0, crossings = 0;
            for (var piece : start.getChildren()) {
                BlockBox b = piece.getBoundingBox();
                var states = new int[b.getBlockCountX() * b.getBlockCountY() * b.getBlockCountZ()];
                int i = 0;
                boolean crosses = false;
                for (var pos : BlockPos.iterate(b.getMinX(), b.getMinY(), b.getMinZ(), b.getMaxX(), b.getMaxY(), b.getMaxZ())) {
                    var state = world.getBlockState(pos);
                    states[i++] = palette.computeIfAbsent(state, unused -> palette.size());
                    if (state.isOf(Blocks.RAIL)) rails++;
                    if (state.isOf(Blocks.OAK_FENCE)) supports++;
                    if (state.isOf(Blocks.COBWEB)) webs++;
                    if (state.isOf(Blocks.SPAWNER) && world.getBlockEntity(pos) instanceof MobSpawnerBlockEntity) spawners++;
                    if (piece instanceof MineshaftGenerator.MineshaftCorridor && pos.getY() == b.getMinY()
                            && open(pos) && ((Math.floorMod(pos.getX(), REGION) == 0 && b.contains(pos.west()) && open(pos.west()))
                            || (Math.floorMod(pos.getZ(), REGION) == 0 && b.contains(pos.north()) && open(pos.north())))) crosses = true;
                }
                if (crosses) crossings++;
                pieces.add(new net.minecraft.nbt.NbtIntArray(states));
            }
            var dictionary = new NbtList();
            palette.keySet().forEach(block -> dictionary.add(NbtHelper.fromBlockState(block)));
            snapshot.put("palette", dictionary);
            snapshot.put("blocks", pieces);
            System.out.println("UNBOUND_MINE_PIECES: pieces=" + pieces.size() + " crossings=" + crossings
                    + " rails=" + rails + " supports=" + supports + " webs=" + webs + " spawners=" + spawners);
            c.assertTrue(crossings > 0 && rails > 0 && supports > 0 && webs > 0 && spawners > 0,
                    "physical through-corridor, rails, posts, webs and spawners");
        }

        private boolean open(BlockPos at) {
            var floor = world.getBlockState(at);
            return (floor.isAir() || floor.isOf(Blocks.RAIL)) && world.getBlockState(at.up()).isAir();
        }

        private void inspectCarts(StructureStart start, NbtCompound snapshot, int shift, boolean fresh) {
            var carts = new NbtCompound();
            for (var entity : world.iterateEntities()) {
                if (!(entity instanceof ChestMinecartEntity cart) || !start.getBoundingBox().contains(cart.getBlockPos())) continue;
                var at = cart.getBlockPos();
                c.assertTrue(start.getChildren().stream().anyMatch(p -> p instanceof MineshaftGenerator.MineshaftCorridor
                        && p.getBoundingBox().contains(at)) && world.getBlockState(at).isOf(Blocks.RAIL), "cart on a corridor rail");
                boolean target = at.getX() + shift == 71694 && at.getY() == 6 && at.getZ() + shift == 67588;
                if (fresh || !target) c.assertTrue(LootTables.ABANDONED_MINESHAFT_CHEST.equals(cart.getLootTableId()),
                        "untouched generated mine cart retains native loot");
                if (target) {
                    c.assertTrue(open(at), "the looted cart has headroom");
                    if (fresh) loot(cart);
                    c.assertTrue(cart.getLootTableId() == null, "opened cart no longer has a loot table");
                    snapshot.putUuid("looted", cart.getUuid());
                    c.assertTrue(world.getEntity(cart.getUuid()) == cart, "server resolves the same cart");
                }
                var saved = new NbtCompound();
                cart.writeInventoryToNbt(saved);
                saved.putDouble("x", cart.getX() + shift);
                saved.putDouble("y", cart.getY());
                saved.putDouble("z", cart.getZ() + shift);
                carts.put(cart.getUuidAsString(), saved);
            }
            c.assertTrue(carts.getSize() == 4 && snapshot.containsUuid("looted"), "four original carts including the looted one");
            snapshot.put("carts", carts);
        }

        private void loot(ChestMinecartEntity cart) {
            // A real server-side container and inventory, without a player ticket ticking the photographed rails.
            var player = new ServerPlayerEntity(world.getServer(), c.getWorld(), new GameProfile(UUID.randomUUID(), "MineInspector"));
            player.setServerWorld(world);
            player.setPosition(cart.getPos());
            var menu = cart.createMenu(1, player.getInventory(), player);
            c.assertTrue(menu != null && menu.canUse(player), "native minecart menu opened");
            try {
                int slot = 0;
                while (slot < cart.size() && cart.getStack(slot).isEmpty()) slot++;
                c.assertTrue(slot < cart.size(), "the minecart generated loot");
                var taken = menu.quickMove(player, slot);
                c.assertTrue(!taken.isEmpty() && player.getInventory().contains(taken) && cart.getStack(slot).isEmpty()
                        && !cart.isEmpty(), "one actual stack taken with more loot left");
            } finally { menu.onClosed(player); }
        }
    }
}
