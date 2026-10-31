package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.gameplay.LogicalScreenHandlerContext;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Actual native factory coverage; no live origin is changed by this focused hook prerequisite. */
public final class ScreenHandlerContextGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1000)
    public void nativeContainerContextsCaptureLogicalFrames(TestContext c) {
        if (skip(c, "nativeContainerContextsCaptureLogicalFrames", "single", "verify")) return;
        // This only observes factory closures; it needs no mutation lease and must not wait behind
        // unrelated generation/rebase fixtures while its own native tick deadline keeps advancing.
        var server = c.getWorld().getServer();
        BlockPos position = new BlockPos(11, 300, 13);
        for (String dimension : List.of("unbound:overworld", "unbound:canonical_sections")) {
            var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier(dimension)));
            c.assertTrue(world != null, "actual native logical dimension exists: " + dimension);
            ScreenHandlerContext context = ScreenHandlerContext.create(world, position);
            c.assertTrue(context instanceof LogicalScreenHandlerContext, "native factory installs logical context: " + dimension);
            c.assertTrue(context.get((seenWorld, seenPos) -> seenWorld == world && seenPos.equals(position)).orElse(false),
                    "native get retains exact original World and its current local anchor");
            BlockPos[] observed = new BlockPos[1]; context.run((seenWorld, seenPos) -> observed[0] = seenPos);
            c.assertTrue(position.equals(observed[0]), "native run delegates through the same logical context");
        }
        var vanillaWorld = server.getOverworld();
        ScreenHandlerContext vanilla = ScreenHandlerContext.create(vanillaWorld, position);
        c.assertTrue(!(vanilla instanceof LogicalScreenHandlerContext), "native Overworld keeps vanilla factory closure");
        c.assertTrue(vanilla.get((seenWorld, seenPos) -> seenWorld == vanillaWorld && seenPos == position).orElse(false),
                "vanilla context preserves original native world and position identities");
        c.complete();
    }
}
