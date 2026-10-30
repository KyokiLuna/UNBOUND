package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

/**
 * P3.4: two server lifetimes. The write lifetime moves the world to a nonzero frame, edits and saves; the verify lifetime (a new JVM, the same
 * world folder) must find the player at the exact same logical position with the same inventory and the same blocks. A second player who was
 * offline across the rebase is checked too: their file was written under the OLD frame and has to be translated when they log in.
 */
public class ReopenGameTest implements FabricGameTest {
    private static final String MARKER = "unbound-reopen-marker.txt";
    private static final BigInteger SECTOR = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);

    private static BigDecimal logical(FrameState f, boolean x, double physical) {
        BigInteger sector = (x ? f.origin().sectorX() : f.origin().sectorZ()).toBigIntegerExact();
        return new BigDecimal(sector.multiply(SECTOR)).add(new BigDecimal(physical));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void reopenNonzero(TestContext context) throws IOException {
        if (skip(context, "reopenNonzero", "write", "verify")) return;
        ServerWorld w = flat(context);
        Path marker = w.getServer().getSavePath(WorldSavePath.ROOT).normalize().resolve(MARKER);
        if (phase().equals("write")) write(context, w, marker); else verify(context, w, marker);
    }

    private void write(TestContext context, ServerWorld w, Path marker) throws IOException {
        forgetPlayer(w.getServer(), "reopen-offline");
        forgetPlayer(w.getServer(), "reopen-player");
        FrameState f0 = state(w);
        BlockPos diamond = new BlockPos(103, RebaseFixture.STAND_Y, 100), chest = new BlockPos(104, RebaseFixture.STAND_Y, 100);
        ServerPlayerEntity[] online = new ServerPlayerEntity[1];
        ServerPlayerEntity[] offline = new ServerPlayerEntity[1];
        CompletableFuture<?>[] r = new CompletableFuture[1];
        double[] off0 = new double[3];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            offline[0] = player(w.getServer(), w, "reopen-offline", 50.5, RebaseFixture.STAND_Y, 50.5);
            offline[0].getInventory().setStack(2, new ItemStack(Items.COOKED_BEEF, 13));
            off0[0] = offline[0].getX(); off0[1] = offline[0].getY(); off0[2] = offline[0].getZ();
            disconnect(w.getServer(), offline[0]);                      // saved now, stamped with the OLD frame
            online[0] = player(w.getServer(), w, "reopen-player", 100.5, RebaseFixture.STAND_Y, 100.5);
            online[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND_SWORD, 1));
            online[0].getInventory().setStack(4, new ItemStack(Items.ARROW, 33));
            w.getChunk(diamond.getX() >> 4, diamond.getZ() >> 4);
            w.setBlockState(diamond, Blocks.DIAMOND_BLOCK.getDefaultState());
            w.setBlockState(chest, Blocks.CHEST.getDefaultState());
            ((ChestBlockEntity) w.getBlockEntity(chest)).setStack(0, new ItemStack(Items.NETHERITE_INGOT, 2));
        }));
        steps.add(rebaseSteps(w, 3, -2, r));
        steps.add(once(() -> {
            try {
                // In-JVM first: if the block is already gone here, the rebase lost it; if it is only gone after the restart, persistence did.
                FrameState fNow = state(w);
                BlockPos moved = new BlockPos(diamond.getX() - 3 * FrameConstants.SECTOR_BLOCKS, diamond.getY(), diamond.getZ() + 2 * FrameConstants.SECTOR_BLOCKS);
                w.getChunk(moved.getX() >> 4, moved.getZ() >> 4);
                context.assertTrue(w.getBlockState(moved).isOf(Blocks.DIAMOND_BLOCK), "in the write lifetime, right after the rebase, the diamond block is at " + moved + " but found " + w.getBlockState(moved));
                ServerPlayerEntity p = online[0];
                p.networkHandler.requestTeleport(p.getX() + 7.75, p.getY(), p.getZ() + 3.25, 0f, 0f);   // moves after the rebase, so the file holds a non-trivial spot
                FrameState f1 = state(w);
                List<String> lines = new ArrayList<>();
                lines.add("frame " + f1.toJson());
                lines.add("player.x " + logical(f1, true, p.getX()).toPlainString());
                lines.add("player.y " + p.getY());
                lines.add("player.z " + logical(f1, false, p.getZ()).toPlainString());
                lines.add("player.inv " + p.getInventory().writeNbt(new NbtList()));
                lines.add("offline.x " + logical(f0, true, off0[0]).toPlainString());
                lines.add("offline.y " + off0[1]);
                lines.add("offline.z " + logical(f0, false, off0[2]).toPlainString());
                lines.add("diamond " + logical(f0, true, diamond.getX()).toPlainString() + " " + diamond.getY() + " " + logical(f0, false, diamond.getZ()).toPlainString());
                lines.add("chest " + logical(f0, true, chest.getX()).toPlainString() + " " + chest.getY() + " " + logical(f0, false, chest.getZ()).toPlainString());
                w.getServer().getPlayerManager().saveAllPlayerData();
                w.getServer().save(false, true, true);
                Files.write(marker, lines);
                context.assertTrue(!f1.isZero() && !f1.equals(f0), "the world really is on a nonzero, different frame now");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }));
        run(context, steps);
    }

    private static Step rebaseSteps(ServerWorld w, int sx, int sz, CompletableFuture<?>[] slot) {
        return lazy(() -> List.of(
                once(() -> slot[0] = engine(w).request(w, sx, sz, 0)),
                until(() -> slot[0].isDone()),
                once(() -> { if (!((dev.kyoki.unbound.frame.RebaseEngine.Result) slot[0].join()).ok()) throw new IllegalStateException("rebase failed"); })));
    }

    private void verify(TestContext context, ServerWorld w, Path marker) throws IOException {
        context.assertTrue(Files.exists(marker), "no write lifetime ran against this world (missing " + marker + ")");
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (String line : Files.readAllLines(marker)) { int i = line.indexOf(' '); m.put(line.substring(0, i), line.substring(i + 1)); }
        FrameState recorded = FrameState.fromJson(m.get("frame"));
        FrameState now = state(w);
        context.assertTrue(now.equals(recorded), "the nonzero frame was restored from disk: " + now + " vs " + recorded);
        context.assertTrue(!now.isZero(), "the frame being restored is not the origin");

        ServerPlayerEntity p = connect(w.getServer(), w, "reopen-player");
        ServerPlayerEntity o = connect(w.getServer(), w, "reopen-offline");
        context.assertTrue(p.getWorld() == w && o.getWorld() == w, "both players come back in the UNBOUND dimension");
        context.assertTrue(logical(now, true, p.getX()).compareTo(new BigDecimal(m.get("player.x"))) == 0, "player logical X is exact: " + logical(now, true, p.getX()) + " vs " + m.get("player.x"));
        context.assertTrue(p.getY() == Double.parseDouble(m.get("player.y")), "player Y is exact");
        context.assertTrue(logical(now, false, p.getZ()).compareTo(new BigDecimal(m.get("player.z"))) == 0, "player logical Z is exact: " + logical(now, false, p.getZ()) + " vs " + m.get("player.z"));
        context.assertTrue(p.getInventory().writeNbt(new NbtList()).toString().equals(m.get("player.inv")), "inventory restored exactly");
        context.assertTrue(logical(now, true, o.getX()).compareTo(new BigDecimal(m.get("offline.x"))) == 0, "the player who was offline across the rebase is translated to the same logical X: "
                + logical(now, true, o.getX()) + " vs " + m.get("offline.x"));
        context.assertTrue(logical(now, false, o.getZ()).compareTo(new BigDecimal(m.get("offline.z"))) == 0, "... and the same logical Z");
        context.assertTrue(o.getY() == Double.parseDouble(m.get("offline.y")), "... and Y");
        context.assertTrue(o.getInventory().getStack(2).isOf(Items.COOKED_BEEF) && o.getInventory().getStack(2).getCount() == 13, "the offline player's inventory is intact");

        for (String key : new String[]{"diamond", "chest"}) {
            String[] t = m.get(key).split(" ");
            BlockPos pos = new BlockPos(new BigDecimal(t[0]).subtract(new BigDecimal(now.origin().sectorX().multiply(SECTOR).toBigIntegerExact())).intValueExact(), Integer.parseInt(t[1]),
                    new BigDecimal(t[2]).subtract(new BigDecimal(now.origin().sectorZ().multiply(SECTOR).toBigIntegerExact())).intValueExact());
            w.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            if (key.equals("diamond")) context.assertTrue(w.getBlockState(pos).isOf(Blocks.DIAMOND_BLOCK), "the diamond block is where it was left, logically (" + pos + "); found " + w.getBlockState(pos) + ", column above/below: "
                        + w.getBlockState(pos.up()).getBlock() + "/" + w.getBlockState(pos.down()).getBlock() + ", chunk " + w.getChunk(pos.getX() >> 4, pos.getZ() >> 4).getStatus());
            else {
                context.assertTrue(w.getBlockState(pos).isOf(Blocks.CHEST), "the chest is where it was left, logically (" + pos + ")");
                context.assertTrue(((ChestBlockEntity) w.getBlockEntity(pos)).getStack(0).isOf(Items.NETHERITE_INGOT), "and holds what it held");
            }
        }
        disconnect(w.getServer(), p);
        disconnect(w.getServer(), o);
        context.complete();
    }
}
