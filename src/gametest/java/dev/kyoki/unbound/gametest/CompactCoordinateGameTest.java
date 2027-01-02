package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.gameplay.TravelChunkRequests;
import dev.kyoki.unbound.pager.mc.CanonicalIoAccess;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.storage.VersionedChunkStorage;

public final class CompactCoordinateGameTest implements FabricGameTest {
    public static final String FRESH_PRESET_TEST = "logicalCompactTallPresetFull";
    private static final Identifier BOARD = new Identifier("unbound_test", "valley/board");
    private static final Identifier TAGGED_BOARD = new Identifier("unbound_test", "valley/tagged_board");
    private static final Identifier REEF = new Identifier("unbound_test", "valley/reef");
    private static final Identifier PARENT = new Identifier("unbound_test", "valley");
    private static final String GOOGOLPLEX = "10^(10^100)";
    private static final BlockPos EDIT = new BlockPos(0, 78, 8);
    private static final Vec3d WALK = new Vec3d(1, 0, 0);
    private static final ChunkPos EAST = new ChunkPos(0, 0);
    private static final ChunkPos WEST = new ChunkPos(-1, 0);
    private static final ChunkTicketType<ChunkPos> RESIDENCY =
            ChunkTicketType.create("unbound_test_compact_numeric", Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "compactNumeric", tickLimit = 16_000)
    public void logicalCompactCoordinateFull(TestContext context) {
        if (skip(context, "logicalCompactCoordinateFull", "single", "write", "verify")) return;
        var world = GenerationGameTest.world(context, GenerationGameTest.key("d35_compact_numeric"));
        var fixture = new Fixture(context, world, false);
        run(context, fixture.steps(phase().equals("verify")));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "compactTallPreset", tickLimit = 16_000)
    public void logicalCompactTallPresetFull(TestContext context) {
        if (skip(context, FRESH_PRESET_TEST, "single", "write", "verify")) return;
        var world = GenerationGameTest.world(context, GenerationGameTest.key("d35_compact_tall"));
        context.assertTrue(world.getBottomY() == -2032 && world.getHeight() == 4064,
                "the production Normal preset retains the tall native build window");
        var fixture = new Fixture(context, world, true);
        run(context, fixture.steps(phase().equals("verify")));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticNoise", tickLimit = 16000)
    public void logicalAutomaticNoiseFull(TestContext context) {
        if (skip(context, "logicalAutomaticNoiseFull", "single", "write", "verify")) return;
        automatic(context, new Identifier("unbound_test", "valley/automatic"), false, "AutoNoiseAtlas");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticParent", tickLimit = 16000)
    public void logicalAutomaticParentFull(TestContext context) {
        if (skip(context, "logicalAutomaticParentFull", "single", "write", "verify")) return;
        automatic(context, PARENT, false, "ParentNoiseAtlas");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticShort", tickLimit = 16000)
    public void logicalAutomaticShortFull(TestContext context) {
        if (skip(context, "logicalAutomaticShortFull", "single", "write", "verify")) return;
        automatic(context, new Identifier("unbound_test", "valley/short"), true, "ShortNoiseAtlas");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticCheckerboard", tickLimit = 16000)
    public void logicalCheckerboardFull(TestContext context) {
        if (skip(context, "logicalCheckerboardFull", "single", "write", "verify")) return;
        checkerboard(context, BOARD, "BoardAtlas");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticTaggedBoard", tickLimit = 16000)
    public void logicalTaggedCheckerboardFull(TestContext context) {
        if (skip(context, "logicalTaggedCheckerboardFull", "single", "write", "verify")) return;
        checkerboard(context, TAGGED_BOARD, "TaggedBoardAtlas");
    }

    private static boolean isBoard(Identifier id) {
        return BOARD.equals(id) || TAGGED_BOARD.equals(id);
    }

    private static void checkerboard(TestContext context, Identifier dimension, String player) {
        var world = GenerationGameTest.world(context, RegistryKey.of(RegistryKeys.WORLD, dimension));
        context.assertTrue(RebaseEngine.isUnbound(world) && world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS
                        && world.getChunkManager().getChunkGenerator().getBiomeSource()
                                instanceof dev.kyoki.unbound.worldgen.LogicalCheckerboardSource,
                "the native checkerboard and short Nether type require automatic logical enrollment");
        boolean verify = phase().equals("verify");
        var steps = new ArrayList<Step>();
        if (!verify) steps.add(once(() -> {
            var chunk = world.getChunk(0, 0);
            context.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn()
                            && chunk.getBiomeForNoiseGen(0, 16, 0).matchesKey(BiomeKeys.NETHER_WASTES)
                            && chunk.getBiomeForNoiseGen(0, -32, 0).matchesKey(BiomeKeys.NETHER_WASTES),
                    "native and lower extension cells retain the first authored biome");
        }));
        steps.addAll(new Fixture(context, world, true, player).steps(verify));
        run(context, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "automaticFlat", tickLimit = 16000)
    public void logicalAutomaticFlatFull(TestContext context) {
        if (skip(context, "logicalAutomaticFlatFull", "single", "write", "verify")) return;
        var world = GenerationGameTest.world(context, RegistryKey.of(RegistryKeys.WORLD, REEF));
        context.assertTrue(RebaseEngine.isUnbound(world) && world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS
                        && world.getChunkManager().getChunkGenerator() instanceof dev.kyoki.unbound.worldgen.LogicalChunkGenerator generator
                        && generator.logicalDimension().equals(REEF) && generator.generationBand().getBottomY() == -128
                        && generator.generationBand().getHeight() == 192,
                "automatic Superflat must retain the authored floor inside the registered window");
        var flat = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var inventory = flat.extensionInventory().orElseThrow();
        context.assertTrue(inventory.assignments().size() == 1, "the reef has one delayed placement");
        var layer = inventory.assignments().get(0);
        var node = inventory.nodes().get(layer.node());
        context.assertTrue(layer.recipe() == null && layer.seedKey() == null && node.key() == null
                        && "minecraft:fill_layer".equals(node.implementation())
                        && "authored Superflat layer 3 (source band only)".equals(layer.reason()),
                "the anonymous torch belongs to the authored column: " + layer);
        run(context, new Fixture(context, world, true, "ReefAtlas").steps(phase().equals("verify")));
    }

    private static void automatic(TestContext context, Identifier id, boolean expanded, String player) {
        var world = GenerationGameTest.world(context, RegistryKey.of(RegistryKeys.WORLD, id));
        context.assertTrue(RebaseEngine.isUnbound(world) && state(world).space().value().equals(id.toString())
                        && world.getChunkManager().getChunkGenerator() instanceof dev.kyoki.unbound.worldgen.LogicalChunkGenerator generator
                        && generator.logicalDimension().equals(id) && world.getDimension().ambientLight() == 0.125f,
                "original type and exact dimension owner must survive automatic enrollment");
        var types = world.getRegistryManager().get(RegistryKeys.DIMENSION_TYPE);
        var sourceKey = RegistryKey.of(RegistryKeys.DIMENSION_TYPE,
                new Identifier("unbound_test", expanded ? "short_valley" : "valley"));
        context.assertTrue(world.getBottomY() == -FrameConstants.Y_WINDOW_HALF_BLOCKS
                        && world.getHeight() == 2 * FrameConstants.Y_WINDOW_HALF_BLOCKS
                        && types.getOrThrow(sourceKey).height() == (expanded ? 384 : world.getHeight())
                        && world.getDimensionKey().equals(sourceKey) != expanded
                        && types.getOrThrow(world.getDimensionKey()) == world.getDimension(),
                "the registered runtime window and the original type must coexist");
        var fixture = new Fixture(context, world, true, player);
        boolean verify = phase().equals("verify");
        var steps = new ArrayList<Step>();
        if (!verify) {
            steps.add(once(() -> {
                var chunk = world.getChunk(0, 0);
                context.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn()
                                && chunk.getBiomeForNoiseGen(0, 16, 0).matchesKey(RegistryKey.of(
                                        RegistryKeys.BIOME, new Identifier("unbound_test", "cavern"))),
                        "fresh native-band terrain must keep the authored biome");
            }));
        }
        steps.addAll(fixture.steps(verify));
        run(context, steps);
    }

    private static final class Fixture {
        private final TestContext context;
        private final ServerWorld world;
        private final GameplayPosition west;
        private final GameplayPosition east;
        private final FrameState expectedFrame;
        private final Path marker;
        private final boolean tall;
        private final boolean remoteY;
        private final String playerName;
        private final int zOffset;
        private CompletableFuture<RebaseEngine.Result> selection;
        private CompletableFuture<Boolean> inspection;
        private CompletableFuture<Chunk> eastChunk;
        private CompletableFuture<Chunk> westChunk;
        private ServerPlayerEntity player;
        private final TerrainPacketConnection receiver = new TerrainPacketConnection();
        private int view = -1;
        private int simulation = -1;
        private long joinTick;
        private boolean eastResident;
        private boolean westResident;

        Fixture(TestContext context, ServerWorld world, boolean tall) {
            this(context, world, tall, tall ? "CompactTallAtlas" : "CompactAtlas");
        }

        Fixture(TestContext context, ServerWorld world, boolean tall, String playerName) {
            this.context = context;
            this.world = world;
            this.tall = tall;
            // Probe authored layers on both sides of the distant horizontal boundary.
            remoteY = tall && !world.getRegistryKey().getValue().equals(REEF);
            this.playerName = playerName;
            var space = state(world).space();
            var p = ExactInteger.parse(GOOGOLPLEX);
            var alias = ExactInteger.parse("2*5*10^(10^100-1)");
            var y = ExactInteger.of(80);
            // An extra Z sector stops the huge X and Z terms cancelling to the physical pattern.
            zOffset = 8 + (isBoard(world.getRegistryKey().getValue()) ? FrameConstants.SECTOR_BLOCKS : 0);
            west = GameplayPosition.blocks(space, p.subtract(ExactInteger.ONE), remoteY ? p.add(y) : y, p.negate().add(ExactInteger.of(zOffset)));
            east = GameplayPosition.blocks(space, alias, remoteY ? alias.add(y) : y, alias.negate().add(ExactInteger.of(zOffset)));
            expectedFrame = TeleportService.centeredFrame(east);
            marker = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()).resolve("compact-numeric-writer");
        }

        List<Step> steps(boolean verify) {
            var steps = new ArrayList<Step>();
            steps.add(once(() -> {
                var manager = world.getServer().getPlayerManager();
                view = manager.getViewDistance();
                simulation = manager.getSimulationDistance();
                manager.setViewDistance(2);
                manager.setSimulationDistance(2);
                calm(world.getServer());
            }));
            steps.addAll(verify ? reopen() : generate());
            steps.add(once(this::release));
            // TestServer can end a batch with the native unload budget exhausted.
            // Let this fixture's own writes and callbacks retire before handing off.
            steps.add(once(() -> context.assertTrue(world != world.getServer().getOverworld()
                            && world.getPlayers().isEmpty() && world.getForcedChunks().isEmpty(),
                    "only an idle travel fixture may enter retirement")));
            steps.add(AllDimensionsGameTest.retireSavedFixture(world, "post-travel-" + playerName));
            steps.add(once(() -> context.assertTrue(world.getChunkManager().getLoadedChunkCount() == 0
                            && !world.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown(),
                    "the completed travel world must retire its chunk holders and native unload callbacks")));
            return steps.stream().<Step>map(step -> () -> {
                try { return step.run(); }
                catch (Exception | Error failure) {
                    release();
                    throw failure;
                }
            }).toList();
        }

        private List<Step> generate() {
            return List.of(
                    once(() -> selection = engine(world).requestUnoccupied(world, expectedFrame)),
                    waitFor("initial compact frame", () -> selection.isDone()),
                    once(() -> {
                        var result = selection.join();
                        context.assertTrue(result.ok() && expectedFrame.equals(state(world)), result.message());
                        inspect();
                    }),
                    waitFor("fresh storage lookup", () -> inspection.isDone()),
                    once(() -> {
                        context.assertTrue(!inspection.join(), "the compact logical chunk starts absent from storage");
                        eastChunk = keepFull(EAST);
                        westChunk = keepFull(WEST);
                    }),
                    waitFor("normal Overworld FULL terrain", () -> eastChunk.isDone() && westChunk.isDone()),
                    once(() -> {
                        assertFull(eastChunk.join());
                        receiver.checkDelivery(context, world, EAST);
                        assertFull(westChunk.join());
                        // After sampling genuine FULL, prepare the swept player box. Integer
                        // feet positions straddle the blocks on both sides of each grid line.
                        var corridor = PlayerEntity.STANDING_DIMENSIONS.getBoxAt(-1, 80, 8).stretch(WALK);
                        BlockPos.stream(corridor).forEach(pos -> {
                            if (pos.getY() == 80) world.setBlockState(pos.down(), Blocks.STONE.getDefaultState());
                            world.setBlockState(pos.toImmutable(), Blocks.AIR.getDefaultState());
                        });
                        player = player(world.getServer(), world, playerName, 0, 80, 8, receiver);
                        player.changeGameMode(GameMode.SURVIVAL);
                        player.setNoGravity(true);
                        joinTick = context.getTick();
                    }),
                    waitFor("native join placement", () -> context.getTick() > joinTick),
                    () -> {
                        int result = world.getServer().getCommandManager().executeWithPrefix(
                                player.getCommandSource().withLevel(4),
                                "unbound tp \"" + GOOGOLPLEX + "-1\" " + (remoteY ? "\"" + GOOGOLPLEX + "+80\"" : "80") + " \"-" + GOOGOLPLEX + "+" + zOffset + "\"");
                        context.assertTrue(result == 1, "the real command accepts the compact integer expressions");
                        return true;
                    },
                    waitFor("exact command arrival", () -> player.getServerWorld() == world && TeleportService.position(player).equals(west)),
                    () -> {
                        context.assertTrue(player.getX() == -1 && player.getZ() == 8, "the native chart projects the exact signed local coordinates");
                        var path = player.getBoundingBox().stretch(WALK);
                        context.assertTrue(world.isSpaceEmpty(player, path), "unexpected collision on exact walk " + path);
                        player.move(MovementType.SELF, WALK);
                        context.assertTrue(player.getX() == 0 && TeleportService.position(player).equals(east),
                                "ordinary movement reaches the independently expressed googolplex address");
                        world.setBlockState(EDIT, editBlock().getDefaultState());
                        if (isBoard(world.getRegistryKey().getValue())) {
                            boardEvidence(0).copy(TeleportService.position(player));
                            CheckerboardReplay.capture(world, marker, westChunk.join(), eastChunk.join(), false);
                        }
                        TeleportService.persistPlayer(player, east);
                        world.save(null, true, false);
                        ((PhysicalCache) world).unbound$flushPhysical();
                        AtomicFiles.write(marker, Long.toString(ProcessHandle.current().pid()));
                        System.out.println("UNBOUND_COMPACT_NUMERIC_FULL_WRITER: " + world.getRegistryKey().getValue()
                                + " fresh FULL, native carry, saved edit and player");
                        return true;
                    });
        }

        private List<Step> reopen() {
            return List.of(
                    () -> {
                        context.assertTrue(Long.parseLong(AtomicFiles.read(marker)) != ProcessHandle.current().pid(),
                                "the reader is a fresh JVM");
                        context.assertTrue(state(world).equals(expectedFrame), "the exact frame survived process restart");
                        inspect();
                        return true;
                    },
                    waitFor("persisted compact storage owner", () -> inspection.isDone()),
                    once(() -> {
                        context.assertTrue(inspection.join(), "the independently expressed frame finds its persisted owner");
                        player = player(world.getServer(), world, playerName, Double.NaN, 0, 0, receiver);
                    }),
                    waitFor("native exact relog", () -> player.getServerWorld() == world && TeleportService.position(player).equals(east)),
                    once(() -> {
                        eastChunk = keepFull(EAST);
                        var id = world.getRegistryKey().getValue();
                        if (isBoard(id) || id.equals(REEF)) westChunk = keepFull(WEST);
                    }),
                    waitFor("reopened FULL terrain", () -> eastChunk.isDone() && (westChunk == null || westChunk.isDone())),
                    () -> {
                        assertFull(eastChunk.join());
                        receiver.checkDelivery(context, world, EAST);
                        if (westChunk != null) assertFull(westChunk.join());
                        context.assertTrue(state(world).equals(expectedFrame) && player.getX() == 0
                                        && world.getBlockState(EDIT).isOf(editBlock()),
                                "normal login, player position, and the edited block retain the same logical owner");
                        if (isBoard(world.getRegistryKey().getValue())) {
                            boardEvidence(0).paste(TeleportService.position(player));
                            walkBackAcrossBoard();
                            CheckerboardReplay.capture(world, marker, westChunk.join(), eastChunk.join(), true);
                        }
                        System.out.println("UNBOUND_COMPACT_NUMERIC_FULL_READER: " + world.getRegistryKey().getValue()
                                + " exact frame, native relog and persisted edit");
                        return true;
                    });
        }

        private SignedBoundaryEvidence boardEvidence(int step) {
            String path = world.getRegistryKey().getValue().equals(BOARD) ? "board" : "tagged_board";
            return new SignedBoundaryEvidence(context, marker.getParent(), path + "-" + step);
        }

        private void walkBackAcrossBoard() throws IOException {
            // Only the writer prepared this corridor. Check both owners again
            // on the saved player, without teleporting or repairing the path.
            for (int i = 1; i <= 8; i++) {
                player.move(MovementType.SELF, new Vec3d(i <= 4 ? -.25 : .25, 0, 0));
                int stepsWest = i <= 4 ? i : 8 - i;
                var actual = TeleportService.position(player);
                var expected = stepsWest == 0 ? east : west;
                var fraction = ExactDecimal.of(Math.floorMod(-stepsWest, 4)).divideSmall(4);
                context.assertTrue(state(world).equals(expectedFrame) && !engine(world).busy(world)
                                && player.getX() == -stepsWest * .25 && player.getY() == 80 && player.getZ() == 8
                                && actual.space().equals(expected.space())
                                && actual.x().absoluteBlock().equals(expected.x().absoluteBlock())
                                && actual.x().fraction().equals(fraction) && actual.y().equals(expected.y())
                                && actual.z().equals(expected.z())
                                && LogicalSectionKey.containing(actual).equals(LogicalSectionKey.containing(expected)),
                        "wrong reopened checkerboard position at step " + i);
                var evidence = boardEvidence(i);
                evidence.copy(actual);
                evidence.paste(actual);
            }
            context.assertTrue(TeleportService.position(player).equals(east) && world.getBlockState(EDIT).isOf(editBlock()),
                    "checkerboard return lost its exact address or edit");
        }

        private net.minecraft.block.Block editBlock() {
            // The parent and child write at identical logical coordinates in the same save.
            return world.getRegistryKey().getValue().equals(PARENT) ? Blocks.EMERALD_BLOCK : Blocks.DIAMOND_BLOCK;
        }

        private void inspect() {
            if (tall) {
                inspection = world.getChunkManager().threadedAnvilChunkStorage.getNbt(EAST).thenApply(java.util.Optional::isPresent);
                return;
            }
            var storage = (VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage;
            var io = (CanonicalIoAccess)(Object)storage.worker;
            inspection = io.unbound$inspectCaptured(expectedFrame, EAST).thenApply(
                    dev.kyoki.unbound.pager.mc.UnboundStorage.WindowRead::anyStored);
        }

        private Step waitFor(String operation, BooleanSupplier ready) {
            int[] ticks = {0};
            return () -> {
                if (ready.getAsBoolean()) return true;
                context.assertTrue(++ticks[0] < 2_000, "Timed out waiting for " + operation);
                DimensionTicketProbe.pumpNativeTick(world, ready);
                return ready.getAsBoolean();
            };
        }

        private void assertFull(Chunk chunk) {
            context.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                    "the real native window contains complete terrain and lighting");
            if (world.getRegistryKey().getValue().equals(REEF)) {
                int x = chunk.getPos().getStartX();
                var biome = RegistryKey.of(RegistryKeys.BIOME, new Identifier("unbound_test", "cavern"));
                context.assertTrue(chunk.getBlockState(new BlockPos(x, -128, 8)).isOf(Blocks.GRANITE)
                                && chunk.getBlockState(new BlockPos(x, -126, 8)).isOf(Blocks.SANDSTONE)
                                && chunk.getBlockState(new BlockPos(x, -125, 8)).isOf(Blocks.TORCH)
                                && chunk.getBlockState(new BlockPos(x, -124, 8)).isAir()
                                && world.getLightLevel(net.minecraft.world.LightType.BLOCK, new BlockPos(x, -125, 8)) == 14
                                && chunk.getBiomeForNoiseGen(x >> 2, -32, 2).matchesKey(biome)
                                && world.getGeneratorStoredBiome(x >> 2, -64, 2).matchesKey(biome),
                        "flat layers, delayed torches, block light and biome ownership survive both lifetimes");
                // An authored FILL_LAYER is local to the flat source band. A repeated
                // copy can leave all the in-band block and lighting probes untouched.
                context.assertTrue(chunk.getBottomY() < -128 && chunk.getTopY() > 64,
                        "the reef fixture must expose both sides of the authored band");
                var sections = chunk.getSectionArray();
                for (int i = 0; i < sections.length; i++) {
                    int bottom = chunk.getBottomY() + 16 * i;
                    if (bottom >= -128 && bottom < 64) continue;
                    var section = sections[i];
                    if (section.isEmpty() || !section.hasAny(state -> state.isOf(Blocks.TORCH))) continue;
                    // A palette can still name a removed block. Inspect the live cells.
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int dx = 0; dx < 16; dx++) {
                        if (section.getBlockState(dx, y, z).isOf(Blocks.TORCH))
                            context.assertTrue(false, "flat torch repeated outside authored band at "
                                    + new BlockPos(x + dx, bottom + y, chunk.getPos().getStartZ() + z));
                    }
                }
            }
            if (isBoard(world.getRegistryKey().getValue())) {
                // One cell per chunk, with 8192 chunks per Z sector. 8192 mod 3 is 2.
                var expected = chunk.getPos().equals(EAST) ? BiomeKeys.SOUL_SAND_VALLEY : BiomeKeys.CRIMSON_FOREST;
                var qx = chunk.getPos().getStartX() >> 2;
                context.assertTrue(chunk.getBiomeForNoiseGen(qx, 20, 2).matchesKey(expected)
                                && world.getGeneratorStoredBiome(qx, 20, 2).matchesKey(expected),
                        "remote upper Nether palette and live lookup must agree with the logical checkerboard");
            }
        }

        private CompletableFuture<Chunk> keepFull(ChunkPos pos) {
            world.getChunkManager().addTicket(RESIDENCY, pos, 0, pos);
            if (pos.equals(EAST)) eastResident = true;
            else westResident = true;
            return TravelChunkRequests.full(world, pos);
        }

        private void release() {
            var manager = world.getServer().getPlayerManager();
            if (player != null && manager.getPlayer(player.getUuid()) == player) disconnect(world.getServer(), player);
            if (eastResident) world.getChunkManager().removeTicket(RESIDENCY, EAST, 0, EAST);
            if (westResident) world.getChunkManager().removeTicket(RESIDENCY, WEST, 0, WEST);
            if (view >= 0) manager.setViewDistance(view);
            if (simulation >= 0) manager.setSimulationDistance(simulation);
            eastResident = westResident = false;
            view = simulation = -1;
        }
    }
}
