package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** The actual command, a connected native player, and the journaled live frame transaction. */
public class GameplayTeleportGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void bigTeleportExact(TestContext c) {
        if (skip(c, "bigTeleportExact", "single", "verify")) return;
        ServerWorld w = tall(c);
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(w.getServer());
            player[0] = player(w.getServer(), w, "big-teleport", 4, 80, 4);
            player[0].setNoGravity(true);
            player[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND, 7));
        }));
        for (int magnitude : new int[]{12, 30, 100, 0}) {
            BigInteger n = magnitude == 0 ? BigInteger.ZERO : BigInteger.TEN.pow(magnitude);
            BigInteger x = n.negate().subtract(BigInteger.valueOf(37));
            BigInteger y = n.add(BigInteger.valueOf(83));
            BigInteger z = n.add(BigInteger.valueOf(19));
            steps.add(once(() -> {
                int result = w.getServer().getCommandManager().executeWithPrefix(
                        player[0].getCommandSource().withLevel(4), "unbound tp " + x + " " + y + " " + z);
                c.assertTrue(result == 1, "the real BigInteger teleport command must accept magnitude " + magnitude);
            }));
            steps.add(until(() -> player[0].getWorld() == w && !engine(w).busy(w)));
            steps.add(once(() -> {
                FrameState f = state(w);
                c.assertTrue(exact(f.origin().sectorX(), FrameConstants.SECTOR_BLOCKS, player[0].getX()).compareTo(new BigDecimal(x)) == 0, "exact logical X at " + magnitude);
                c.assertTrue(exact(f.ySector(), FrameConstants.Y_SECTOR_BLOCKS, player[0].getY()).compareTo(new BigDecimal(y)) == 0, "exact logical Y at " + magnitude);
                c.assertTrue(exact(f.origin().sectorZ(), FrameConstants.SECTOR_BLOCKS, player[0].getZ()).compareTo(new BigDecimal(z)) == 0, "exact logical Z at " + magnitude);
                c.assertTrue(player[0].getInventory().getStack(0).getCount() == 7, "inventory survives remote frame travel");
                c.assertTrue(Math.abs(player[0].getX()) <= FrameConstants.SECTOR_BLOCKS / 2 && Math.abs(player[0].getY()) <= FrameConstants.Y_SECTOR_BLOCKS / 2, "vanilla sees only bounded physical coordinates");
            }));
        }
        steps.add(once(() -> disconnect(w.getServer(), player[0])));
        run(c, steps);
    }

    private static BigDecimal exact(BigInteger sector, int size, double physical) {
        return new BigDecimal(sector.multiply(BigInteger.valueOf(size))).add(new BigDecimal(physical));
    }
}
