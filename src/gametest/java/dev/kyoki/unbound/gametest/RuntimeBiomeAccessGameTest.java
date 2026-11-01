package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.RuntimeBiomeAccess;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Real ServerWorld biome access resolves its own authoritative frame without loading terrain. */
public final class RuntimeBiomeAccessGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1000)
    public void runtimeBiomeJitterUsesItsOwningServerWorldFrame(TestContext c) {
        if (skip(c, "runtimeBiomeJitterUsesItsOwningServerWorldFrame", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections")));
        var other = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld")));
        c.assertTrue(world != null && other != null, "independent logical worlds exist");
        run(c, List.of(once(() -> {
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            var otherGenerator = (LogicalChunkGenerator)other.getChunkManager().getChunkGenerator();
            var captured = generator.context(state(world));
            int loaded = world.getChunkManager().getLoadedChunkCount();
            c.assertTrue(GenerationContext.current() == null && RuntimeBiomeAccess.context(world) == captured,
                    "runtime storage resolves the real logical world's recovered frame without an active generation scope");
            for (var position : List.of(new BlockPos(-65001, -33, 61003), new BlockPos(65001, 77, -61003),
                    new BlockPos(-54003, -127, -59001), new BlockPos(51001, 255, 57003))) {
                var expected = captured.call(() -> world.getBiomeAccess().getBiome(position));
                c.assertTrue(world.getBiomeAccess().getBiome(position).equals(expected),
                        "actual runtime BiomeAccess matches explicit captured-context sampling at signed coordinates");
            }
            var foreign = otherGenerator.context(state(other).movedPages(1));
            foreign.call(() -> {
                var resolved = RuntimeBiomeAccess.context(world);
                c.assertTrue(resolved.generator() == generator && resolved.frame().equals(captured.frame()),
                        "another generator's active scope cannot become this world's runtime frame");
                c.assertTrue(RuntimeBiomeAccess.context(server.getOverworld()) == null,
                        "native ServerWorld storage retains native jitter under an unrelated active context");
                return null;
            });
            for (var frame : List.of(captured.frame().movedPages(-1), captured.frame().movedPages(1),
                    captured.frame().moved(ExactInteger.parse("2^(10^100)"), ExactInteger.parse("-2^(10^100)"), ExactInteger.parse("2^(10^100)")))) {
                var source = generator.context(frame);
                source.call(() -> {
                    c.assertTrue(RuntimeBiomeAccess.context(world) == source, "matching captured generation context takes precedence without mutating the live frame");
                    return null;
                });
            }
            c.assertTrue(state(world).equals(captured.frame()) && RuntimeBiomeAccess.context(world).frame().equals(captured.frame()),
                    "read-only captured scopes never move the authoritative world frame");
            c.assertTrue(world.getChunkManager().getLoadedChunkCount() == loaded && GenerationContext.current() == null,
                    "runtime jitter queries neither request terrain nor leak a generation scope");
        })));
    }
}
