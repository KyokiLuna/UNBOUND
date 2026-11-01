package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.WorldSeaLevel;
import java.lang.reflect.Proxy;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.passive.GlowSquidEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.World;

/** Real installed World getter and native sea-relative spawn predicates, without loading chunks. */
public final class WorldSeaLevelGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void nativeSeaPlaneAndSpawnPredicatesFollowTheCapturedChart(TestContext c) {
        if (skip(c, "nativeSeaPlaneAndSpawnPredicatesFollowTheCapturedChart", "single", "verify")) return;
        run(c, List.of(once(() -> {
            var server = c.getWorld().getServer();
            for (var world : List.of(server.getOverworld(), flat(c))) {
                c.assertTrue(!(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator), "native controls have native generators");
                c.assertTrue(world.getSeaLevel() == 63, "native and foreign World getters keep their own sea plane");
                c.assertTrue(WorldSeaLevel.skyVisibleAllowingSea(world, BlockPos.ORIGIN) == null, "native SKY default remains untouched");
            }
            var canonical = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections"));
            var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
            EntityType<? extends LivingEntity> glowType = EntityType.GLOW_SQUID;
            for (var key : List.of(canonical, PortalTravel.NETHER, PortalTravel.END)) {
                var world = server.getWorld(key);
                c.assertTrue(world != null && world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator, "logical control dimension exists");
                var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                var zero = FrameState.zero(state(world).space());
                int loaded = world.getChunkManager().getLoadedChunkCount();
                var live = state(world);
                for (var frame : new FrameState[]{zero, zero.movedPages(1), zero.movedPages(-1),
                        new FrameState(zero.origin(), huge), new FrameState(zero.origin(), huge.negate())}) {
                    var context = generator.context(frame);
                    context.run(() -> {
                        int expectedSea = frame == zero ? 63 : frame.equals(zero.movedPages(1)) ? -193
                                : frame.equals(zero.movedPages(-1)) ? 319 : frame.originYBlocks().signum() > 0
                                ? world.getBottomY() - 34 : world.getTopY() + 34;
                        c.assertTrue(world.getSeaLevel() == expectedSea, "installed native World getter projects logical63, including Nether instead of lava32");
                        var access = water(world, true);
                        for (int y : new int[]{-207, -206, -193, -192, 29, 30, 49, 50, 63, 64, 285, 286, 305, 306, 319, 320}) {
                            var logicalY = frame.originYBlocks().add(ExactInteger.of(y));
                            var pos = new BlockPos(8, y, 8);
                            boolean inWaterBand = logicalY.compareTo(ExactInteger.of(50)) >= 0 && logicalY.compareTo(ExactInteger.of(63)) <= 0;
                            c.assertTrue(WaterCreatureEntity.canSpawn(EntityType.SQUID, access, SpawnReason.NATURAL, pos, Random.create(7)) == inWaterBand,
                                    "actual water-creature native spawn band follows logical[50,63]");
                            c.assertTrue(GlowSquidEntity.canSpawn(glowType, access, SpawnReason.NATURAL, pos, Random.create(7))
                                            == (logicalY.compareTo(ExactInteger.of(30)) <= 0),
                                    "actual glow-squid native minus33 predicate retains exact symbolic ordering");
                        }
                        c.assertTrue(!WaterCreatureEntity.canSpawn(EntityType.SQUID, water(world, false), SpawnReason.NATURAL,
                                new BlockPos(8, expectedSea, 8), Random.create(7)), "native water requirements are still enforced");
                    });
                }
                c.assertTrue(state(world).equals(live), "captured-chart test never changes the live origin");
                c.assertTrue(world.getChunkManager().getLoadedChunkCount() == loaded, "sea predicates never request terrain");
            }
        })));
    }

    private static ServerWorldAccess water(ServerWorld world, boolean wet) {
        return (ServerWorldAccess)Proxy.newProxyInstance(ServerWorldAccess.class.getClassLoader(), new Class<?>[]{ServerWorldAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getSeaLevel" -> world.getSeaLevel();
                    case "getBlockState" -> wet ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    case "getFluidState" -> wet ? Fluids.WATER.getDefaultState() : Fluids.EMPTY.getDefaultState();
                    case "getBaseLightLevel" -> 0;
                    default -> throw new AssertionError("Native spawn oracle accessed unrelated world state: " + method.getName());
                });
    }
}
