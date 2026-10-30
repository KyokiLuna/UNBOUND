package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** P3.7: the vertical half of the frame. A free-falling player crosses several slab boundaries. */
public class VerticalGameTest implements FabricGameTest {

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void verticalRebaseFall(TestContext context) {
        if (skip(context, "verticalRebaseFall", "single", "verify")) return;
        ServerWorld w = tall(context);
        final double START_Y = 1400.0;
        final int SLAB = FrameConstants.Y_SECTOR_BLOCKS;
        FrameState[] f0 = new FrameState[1];
        ServerPlayerEntity[] p = new ServerPlayerEntity[1];
        String[] inv = new String[1];
        double[] vy = {0}, ref = {START_Y}, fall = {0}, maxAbsY = {0};
        BigDecimal[] before = new BigDecimal[1];
        int[] crossed = {0}, samples = {0};
        long[] rebases0 = {0};

        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            f0[0] = state(w);
            p[0] = player(w.getServer(), w, "faller", 0.5, START_Y, 0.5);
            p[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND, 12));
            p[0].getInventory().setStack(8, new ItemStack(Items.ELYTRA, 1));
            inv[0] = p[0].getInventory().writeNbt(new NbtList()).toString();
            rebases0[0] = engine(w).completedRebases();
        }));
        steps.add(() -> {
            if (p[0].getWorld() != w) return false;                     // parked: wait for the engine to put the player back
            FrameState f = state(w);
            BigDecimal logical = new BigDecimal(f.ySector().toBigIntegerExact().multiply(java.math.BigInteger.valueOf(SLAB))).add(new BigDecimal(p[0].getY()));
            if (before[0] != null) {
                // The engine has just handed the player back after a vertical rebase.
                context.assertTrue(before[0].compareTo(logical) == 0, "logical Y is exact across the rebase: " + before[0] + " vs " + logical);
                context.assertTrue(p[0].getVelocity().y == vy[0], "vertical velocity survived the rebase: " + p[0].getVelocity().y + " vs " + vy[0]);
                context.assertTrue(p[0].fallDistance == (float) fall[0], "fall distance survived the rebase: " + p[0].fallDistance + " vs " + (float) fall[0]);
                context.assertTrue(p[0].getInventory().writeNbt(new NbtList()).toString().equals(inv[0]), "inventory intact after the rebase");
                before[0] = null;
                crossed[0]++;
            }
            context.assertTrue(logical.subtract(new BigDecimal(ref[0])).abs().doubleValue() < 1e-6, "logical Y tracks the unbounded reference: " + logical + " vs " + ref[0]);
            maxAbsY[0] = Math.max(maxAbsY[0], Math.abs(p[0].getY()));
            samples[0]++;
            if (state(w).ySector().intValue() <= -3 && !engine(w).busy(w)) return true;
            if (!engine(w).busy(w)) {
                // free fall, vanilla's per-tick rule: v = (v - 0.08) * 0.98
                vy[0] = (vy[0] - 0.08) * 0.98;
                ref[0] += vy[0];
                fall[0] += -vy[0];
                p[0].networkHandler.requestTeleport(p[0].getX(), p[0].getY() + vy[0], p[0].getZ(), 0f, 0f);
                p[0].setVelocity(0, vy[0], 0);
                p[0].fallDistance = (float) fall[0];
                // The engine may decide to rebase on its next tick; remember where we are in exact terms for the comparison after the hand-back.
                before[0] = new BigDecimal(f.ySector().toBigIntegerExact().multiply(java.math.BigInteger.valueOf(SLAB))).add(new BigDecimal(p[0].getY()));
                if (Math.abs(p[0].getY()) < FrameConstants.Y_REBASE_THRESHOLD_BLOCKS) before[0] = null;
            }
            return false;
        });
        steps.add(once(() -> {
            long done = engine(w).completedRebases() - rebases0[0];
            context.assertTrue(done >= 3, "at least three vertical rebases happened while falling: " + done);
            context.assertTrue(state(w).ySector().intValue() == f0[0].ySector().intValue() - 3 || state(w).ySector().intValue() <= -3, "ended three slabs down: " + state(w).ySector());
            context.assertTrue(maxAbsY[0] < w.getTopY(), "the physical Y never left the dimension: " + maxAbsY[0]);
            context.assertTrue(p[0].getInventory().writeNbt(new NbtList()).toString().equals(inv[0]), "inventory intact at the end");
            disconnect(w.getServer(), p[0]);
        }));
        run(context, steps, false);   // the fall relies on the automatic vertical trigger
    }
}
