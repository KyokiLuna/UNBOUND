package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.enums.BedPart;
import net.minecraft.entity.EntityType;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.feature.EndSpikeFeature;
import net.minecraft.world.poi.PointOfInterestTypes;

/** P5.6 keeps P4's full native snapshots and P3's independent live-state oracle in each new dimension. */
public class AllDimensionsGameTest implements FabricGameTest {
    private static final String[] DIMENSIONS = {"nether", "end"};
    private static final int BASE = 1000, STAND_Y = 192;
    // Native radius 0 means FULL33, not BLOCK_TICKING: retain only the cell being observed.
    private static final ChunkTicketType<ChunkPos> RESIDENCY=ChunkTicketType.create(
            "unbound_dimension_fixture",java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final int[] EDIT_X = {0, 29_999_893, -29_999_900, 123_456};
    private static final int[] EDIT_Z = {0, -29_999_899, 29_999_900, -654_321};
    private static final Block[] EDIT_BLOCKS = {Blocks.DIAMOND_BLOCK, Blocks.GOLD_BLOCK, Blocks.EMERALD_BLOCK, Blocks.LAPIS_BLOCK};

    private static ServerWorld dimension(TestContext c, String kind, String suffix) {
        return GenerationGameTest.world(c, GenerationGameTest.key("test5" + kind + suffix));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genEntityLogicalDimension(TestContext c) {
        if (skip(c, "genEntityLogicalDimension", "single", "verify")) return;
        run(c, List.of(once(() -> {
            ServerWorld a = GenerationGameTest.world(c, GenerationGameTest.key("test5entitygeometrya"));
            ServerWorld b = GenerationGameTest.world(c, GenerationGameTest.key("test5entitygeometryb"));
            for (ServerWorld world : List.of(a, b)) {
                var nativeKey = world.getRegistryKey();
                var other = world == a ? b : a;
                var otherKey = other.getRegistryKey();
                var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                var captured = generator.context();
                var home = dev.kyoki.unbound.worldgen.EntityGeneration.call(captured,
                        dev.kyoki.unbound.worldgen.EntityGeneration.Stage.FEATURES, 0, 0, () -> {
                            var brute = EntityType.PIGLIN_BRUTE.create(world);
                            brute.refreshPositionAndAngles(5.5, 74, 10.5, 0, 0);
                            brute.initialize(world, dev.kyoki.unbound.worldgen.GenerationEnvironment.difficulty(world.getDifficulty()),
                                    net.minecraft.entity.SpawnReason.STRUCTURE, null, null);
                            c.assertTrue(other.getRegistryKey().equals(otherKey), "generation does not change another world's identity");
                            return brute.getBrain().getOptionalMemory(net.minecraft.entity.ai.brain.MemoryModuleType.HOME).orElseThrow();
                        });
                c.assertTrue(home.getDimension().getValue().equals(generator.logicalDimension()),
                        "native generated HOME belongs to the logical dimension, not the storage chart");
                c.assertTrue(home.getPos().equals(new BlockPos(5, 74, 10)), "the complete native HOME position is retained");
                c.assertTrue(world.getRegistryKey().equals(nativeKey), "ordinary world identity remains native");
                c.assertTrue(captured.call(world::getRegistryKey).equals(nativeKey), "non-entity generation retains native world identity");
            }
        })));
    }

    /** Native authored template fractions must survive physical chart translation before publication. */
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genTemplateEntityFrameIndependent(TestContext c) {
        if(skip(c,"genTemplateEntityFrameIndependent","single","verify"))return;
        ServerWorld a=GenerationGameTest.world(c,GenerationGameTest.key("test5entitygeometrya"));
        ServerWorld b=GenerationGameTest.world(c,GenerationGameTest.key("test5entitygeometryb"));
        Set<ChunkPos> keptA=new HashSet<>(),keptB=new HashSet<>();
        int ax=1026,az=1030,bx=ax-FrameConstants.SECTOR_CHUNKS,bz=az+FrameConstants.SECTOR_CHUNKS;
        var originA=new BlockPos(ax*16,42,az*16);
        var originB=new BlockPos(bx*16,42,bz*16);
        List<Step> steps=new ArrayList<>();
        steps.add(once(()->calm(a.getServer())));
        steps.add(selectFrame(c,a,BigInteger.ZERO,BigInteger.ZERO));
        steps.add(selectFrame(c,b,BigInteger.ONE,BigInteger.ONE.negate()));
        steps.add(()->{
            retain(a,keptA,new ChunkPos(ax,az));retain(b,keptB,new ChunkPos(bx,bz));
            a.getChunk(ax,az);b.getChunk(bx,bz);
            var authored=net.minecraft.nbt.StringNbtReader.parse("""
                    {size:[4,4,4],palette:[{Name:"minecraft:stone"}],blocks:[{pos:[0,0,0],state:0}],
                    entities:[{pos:[1.5734280153046711d,0.0d,3.6564686467754655d],blockPos:[1,0,3],
                    nbt:{id:"minecraft:piglin",CustomName:'{"text":"UNBOUNDTemplateFraction"}',PersistenceRequired:1b,
                    CanPickUpLoot:1b,Motion:[0.0d,-0.0784000015258789d,0.0d],Rotation:[180.0f,0.0f],OnGround:1b}}]}
                    """);
            net.minecraft.nbt.NbtHelper.putDataVersion(authored);
            var template=a.getStructureTemplateManager().createTemplate(authored);
            for(int chart=0;chart<2;chart++) {
                ServerWorld world=chart==0?a:b;BlockPos origin=chart==0?originA:originB;
                var generator=(dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                boolean placed=dev.kyoki.unbound.worldgen.EntityGeneration.call(generator.context(),
                        dev.kyoki.unbound.worldgen.EntityGeneration.Stage.FEATURES,origin.getX()>>4,origin.getZ()>>4,
                        ()->template.place(world,origin,origin,new net.minecraft.structure.StructurePlacementData()
                                .setIgnoreEntities(false).setInitializeMobs(false),net.minecraft.util.math.random.Random.create(77),2));
                c.assertTrue(placed,"actual native template placement must succeed in both charts");
            }
            // Ordinary runtime template placement retains vanilla's exact double arithmetic.
            var control=authored.copy();
            control.getList("entities",net.minecraft.nbt.NbtElement.COMPOUND_TYPE).getCompound(0).getCompound("nbt")
                    .putString("CustomName","{\"text\":\"UNBOUNDTemplateControl\"}");
            var ordinary=a.getStructureTemplateManager().createTemplate(control);
            c.assertTrue(ordinary.place(a,originA.add(8,0,8),originA,new net.minecraft.structure.StructurePlacementData()
                    .setIgnoreEntities(false).setInitializeMobs(false),net.minecraft.util.math.random.Random.create(77),2),"ordinary native template control placement");
            return true;
        });
        steps.add(awaitStage(a,"template-entity-a",()->GenerationGameTest.entitiesReady(a,ax,az),()->new ChunkPos(ax,az),null));
        steps.add(awaitStage(b,"template-entity-b",()->GenerationGameTest.entitiesReady(b,bx,bz),()->new ChunkPos(bx,bz),null));
        steps.add(once(()->{
            var first=GeneratedEntitySnapshot.capture(a,ax,az).stream().filter(nbt->nbt.contains("UNBOUNDTemplateFraction")).toList();
            var second=GeneratedEntitySnapshot.capture(b,bx,bz).stream().filter(nbt->nbt.contains("UNBOUNDTemplateFraction")).toList();
            c.assertTrue(first.size()==1&&second.size()==1,"both actual native template entities are present");
            GenerationGameTest.compareEntities(c,first,second,"native template entity geometry");
            var control=a.iterateEntities().iterator();int controls=0;
            while(control.hasNext()) {
                var entity=control.next();
                if(entity.getCustomName()!=null&&entity.getCustomName().getString().equals("UNBOUNDTemplateControl")) {
                    controls++;
                    c.assertTrue(entity.getX()==1.5734280153046711+originA.getX()+8,"ordinary template placement must retain its original fractional precision");
                }
            }
            c.assertTrue(controls==1,"ordinary native template control is actually present");
            releaseRetained(a,keptA);releaseRetained(b,keptB);
        }));
        run(c,steps.stream().<Step>map(step->()->{
            try{return step.run();}
            catch(Exception|Error failure){releaseRetained(a,keptA);releaseRetained(b,keptB);throw failure;}
        }).toList());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void netherOccupiedRebaseProbe(TestContext c) {
        if (skip(c, "netherOccupiedRebaseProbe", "single")) return;
        ServerWorld world = dimension(c, "nether", "a");
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        int[] previous = new int[2];
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(world.getServer());
            var manager = world.getServer().getPlayerManager();
            previous[0] = manager.getViewDistance(); previous[1] = manager.getSimulationDistance();
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            GenerationGameTest.generated(world, 0, 0);
            player[0] = player(world.getServer(), world, "p5-nether-probe", 0.5, STAND_Y, 0.5);
            player[0].setNoGravity(true); player[0].setInvulnerable(true);
        }));
        steps.add(() -> DimensionTicketProbe.playerClusterReady(world, 0, 0)
                && GenerationGameTest.entitiesReady(world, 0, 0));
        steps.add(() -> {
            DimensionTicketProbe.capture(world, "probe-before-request");
            move[0] = engine(world).request(world, 1, 0, 0);
            return true;
        });
        steps.add(waitRebase(world, move, "probe-nether"));
        steps.add(once(() -> {
            c.assertTrue(move[0].join().ok(), "one occupied native Nether chunk must drain: " + move[0].join().message());
            c.assertTrue(player[0].getServerWorld() == world && player[0].getX() == 0.5 - FrameConstants.SECTOR_BLOCKS,
                    "the native Nether player returns at the exact translated position");
        }));
        steps.add(once(() -> {
            disconnect(world.getServer(), player[0]);
            var manager = world.getServer().getPlayerManager();
            manager.setViewDistance(previous[0]); manager.setSimulationDistance(previous[1]);
        }));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error problem) {
                var manager = world.getServer().getPlayerManager();
                manager.setViewDistance(previous[0]); manager.setSimulationDistance(previous[1]);
                throw problem;
            }
        }).toList());
    }

    /** A different chart's ready unload callbacks must receive a native unload window too. */
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void idleDimensionUnloadsRetire(TestContext c) {
        if (skip(c, "idleDimensionUnloadsRetire", "single", "verify")) return;
        ServerWorld idle = GenerationGameTest.world(c, GenerationGameTest.key("testgenperfa"));
        ServerWorld observed = dimension(c, "nether", "a");
        run(c, List.of(
                once(() -> {
                    calm(c.getWorld().getServer());
                    GenerationGameTest.generated(idle, 13, 17);
                    // Sample the actual native retirement with its exhausted budget in one
                    // server turn. Other comparison fixtures can grant this chart a real
                    // unload window between separate scheduled test steps.
                    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                    while (idle.getChunkManager().getLoadedChunkCount() != 0 && System.nanoTime() < deadline) {
                        idle.getChunkManager().tick(() -> false, false);
                        DimensionTicketProbe.pumpNativeTick(idle, () -> false);
                    }
                    int visible = idle.getChunkManager().getLoadedChunkCount();
                    c.assertTrue(visible == 0 && idle.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown(),
                            "expected zero visible holders with pending native unload work, visible holders=" + visible);
                }),
                awaitStage(observed, "all-idle-chart-retirement", () -> retireComparisonChart(observed),
                        () -> new ChunkPos(0, 0), null),
                once(() -> c.assertTrue(!idle.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown(),
                        "native unload callbacks in another idle chart must drain before comparison work continues"))));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void allDimensionsSmoke(TestContext c) {
        if (skip(c, "allDimensionsSmoke", "single")) return;
        dimensionSmoke(c,DIMENSIONS);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void endDimensionSmoke(TestContext c) {
        if (skip(c, "endDimensionSmoke", "single")) return;
        dimensionSmoke(c,new String[]{"end"});
    }

    private static void dimensionSmoke(TestContext c,String[] dimensions) {
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> calm(c.getWorld().getServer())));
        for (String kind : dimensions) {
            ServerWorld a = dimension(c, kind, "a"), b = dimension(c, kind, "b");
            steps.add(selectFrame(c, a, BigInteger.ZERO, BigInteger.ZERO));
            steps.add(selectFrame(c, b, BigInteger.ONE, BigInteger.ONE.negate()));
            steps.add(compareFresh(c, a, b, kind, 4, true));
            steps.add(once(() -> {
                for (ServerWorld chart : List.of(a, b)) {
                    c.assertTrue(chart.getChunkManager().getLoadedChunkCount() == 0
                                    && !chart.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown(),
                            "completed comparison samples retire their native holders, unload work and light state before the next stage");
                }
            }));
            steps.addAll(checksum(c, a, kind, 2));
        }
        run(c, steps);
    }

    /** Small two-JVM edge/storage proof before the complete generation and checksum volume. */
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void allDimensionsPersistence(TestContext c) {
        if (skip(c, "allDimensionsPersistence", "write", "verify")) return;
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> calm(c.getWorld().getServer())));
        for (String kind : DIMENSIONS) {
            ServerWorld persisted = dimension(c, kind, "persist");
            Path marker = c.getWorld().getServer().getSavePath(WorldSavePath.ROOT).normalize().resolve("unbound-phase5-" + kind + ".json");
            if (phase().equals("write")) {
                BigInteger far = BigInteger.TEN.pow(12).divide(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS));
                steps.add(selectFrame(c, persisted, far, far.negate()));
                steps.add(() -> { writePersistence(c, persisted, marker); return true; });
            } else {
                steps.add(() -> { verifyPersistence(c, persisted, marker); return true; });
            }
        }
        run(c, steps);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 5000000)
    public void allDimensionsBaseline(TestContext c) {
        if (skip(c, "allDimensionsBaseline", "write", "verify")) return;
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> calm(c.getWorld().getServer())));
        for (String kind : DIMENSIONS) {
            ServerWorld persisted = dimension(c, kind, "persist");
            Path marker = c.getWorld().getServer().getSavePath(WorldSavePath.ROOT).normalize().resolve("unbound-phase5-" + kind + ".json");
            if (phase().equals("write")) {
                BigInteger far = BigInteger.TEN.pow(12).divide(BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS));
                steps.add(selectFrame(c, persisted, far, far.negate()));
                steps.add(() -> { writePersistence(c, persisted, marker); return true; });
            } else {
                steps.add(() -> { verifyPersistence(c, persisted, marker); return true; });
                ServerWorld a = dimension(c, kind, "a"), b = dimension(c, kind, "b");
                steps.add(selectFrame(c, a, BigInteger.ZERO, BigInteger.ZERO));
                steps.add(selectFrame(c, b, BigInteger.ONE, BigInteger.ONE.negate()));
                // Retain a real native central-spike proof in the final gate, beyond the outer grid.
                if (kind.equals("end")) steps.add(compareFresh(c, a, b, kind, 1, true));
                steps.add(compareFresh(c, a, b, kind, 1000, false));
                steps.addAll(checksum(c, a, kind, 32));
                steps.add(retireFixture(a, kind + "-post-checksum"));
            }
        }
        run(c, steps);
    }

    private static Step selectFrame(TestContext c, ServerWorld world, BigInteger x, BigInteger z) {
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        return lazy(() -> List.of(
                once(() -> move[0] = engine(world).requestUnoccupied(world, new FrameState(new SimulationOrigin(state(world).space(), x, z), BigInteger.ZERO))),
                until(() -> move[0].isDone()),
                once(() -> c.assertTrue(move[0].join().ok(), "dimension frame transaction failed: " + move[0].join().message()))));
    }

    private static Step compareFresh(TestContext c, ServerWorld a, ServerWorld b, String kind, int count, boolean smoke) {
        return compareFresh(c, a, b, kind, count, smoke, count);
    }

    static Step compareFresh(TestContext c, ServerWorld a, ServerWorld b, String kind, int count, boolean smoke, int executionLimit) {
        if (executionLimit < 0 || executionLimit > count) throw new IllegalArgumentException("Invalid comparison execution limit");
        int[] permutation = java.util.stream.IntStream.range(0, 1024).toArray();
        var random = new java.util.Random(20261030);
        for (int i = permutation.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1), value = permutation[i]; permutation[i] = permutation[j]; permutation[j] = value;
        }
        // Preserve the exact original random selection, grouping only its chosen targets.
        // A FULL33 lease enables neither block ticking nor entity ticking (native levels32/31).
        var batches = new java.util.LinkedHashMap<Long, List<ComparisonSample>>();
        int smokeX = 13, smokeZ = 17;
        if (smoke && kind.equals("end")) {
            var spike = EndSpikeFeature.getSpikes(a).get(0);
            smokeX = Math.floorDiv(spike.getCenterX(), 16); smokeZ = Math.floorDiv(spike.getCenterZ(), 16);
        }
        for (int ordinal = 0; ordinal < count; ordinal++) {
            int selected = permutation[ordinal];
            int x = BASE + selected % 32, z = BASE + selected / 32;
            if (smoke) {
                // Four adjacent targets exercise a real multi-target lease; retain the central spike.
                x = smokeX + (Math.floorMod(smokeX, 4) == 3 ? -1 : 1) * (ordinal % 2);
                z = smokeZ + (Math.floorMod(smokeZ, 4) == 3 ? -1 : 1) * (ordinal / 2);
            }
            long tile = ChunkPos.toLong(Math.floorDiv(x, 4), Math.floorDiv(z, 4));
            batches.computeIfAbsent(tile, ignored -> new ArrayList<>()).add(new ComparisonSample(ordinal, x, z, tile));
        }
        // Focused replay truncates only after the complete original selection and grouping.
        List<ComparisonSample> samples = batches.values().stream().flatMap(List::stream).limit(executionLimit).toList();
        Set<ChunkPos> keptA = new HashSet<>(), keptB = new HashSet<>();
        int[] at = {0}, xz = new int[4];
        boolean[] waiting = {false};
        boolean[] retiring = {true}; // Drain earlier fixture worlds before leasing this batch.
        long[] retirementSince = {0};
        long[] entitiesSince={0},nextReport={0};
        Step comparison = () -> {
            if (retiring[0]) {
                if (retirementSince[0] == 0) retirementSince[0] = System.nanoTime();
                boolean retiredA = retireComparisonChart(a), retiredB = retireComparisonChart(b);
                if (retiredA && retiredB) retiring[0] = false;
                else if (System.nanoTime() - retirementSince[0] >= java.util.concurrent.TimeUnit.SECONDS.toNanos(120)) {
                    DimensionTicketProbe.capture(a, kind + "-sample-" + (at[0] - 1) + "-retirement");
                    DimensionTicketProbe.capture(b, kind + "-sample-" + (at[0] - 1) + "-retirement");
                    throw new IllegalStateException("Native comparison retirement timed out: " + kind + " sample " + (at[0] - 1));
                }
                // Let the ordinary world tick finish entity unloading before any next sample.
                return false;
            }
            if (at[0] == samples.size()) return true;
            if (!waiting[0]) {
                ComparisonSample sample = samples.get(at[0]);
                int x = sample.x(), z = sample.z();
                if(at[0]==0)dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} first FULL pair begins at {},{}",kind,x,z);
                xz[0] = x; xz[1] = z; xz[2] = x - FrameConstants.SECTOR_CHUNKS; xz[3] = z + FrameConstants.SECTOR_CHUNKS;
                retainNeighborhood(a, keptA, x, z); retainNeighborhood(b, keptB, xz[2], xz[3]);
                GenerationGameTest.compare(c, GenerationGameTest.generated(a, x, z), GenerationGameTest.generated(b, xz[2], xz[3]), kind + " FULL frame pair " + sample.ordinal());
                if(at[0]==0)dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} first FULL snapshots matched; await native entity loading",kind);
                if (smoke && at[0] == 0 && kind.equals("end")) {
                    var spike = EndSpikeFeature.getSpikes(a).get(0);
                    c.assertTrue(a.getBlockState(new BlockPos(spike.getCenterX(), 70, spike.getCenterZ())).isOf(Blocks.OBSIDIAN), "the central End spike must really generate");
                    c.assertTrue(b.getBlockState(new BlockPos(spike.getCenterX() - FrameConstants.SECTOR_BLOCKS, 70, spike.getCenterZ() + FrameConstants.SECTOR_BLOCKS)).isOf(Blocks.OBSIDIAN), "its translated native spike must really generate");
                }
                entitiesSince[0]=System.nanoTime();nextReport[0]=entitiesSince[0]+java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
                waiting[0] = true;
                return false;
            }
            boolean readyA=GenerationGameTest.entitiesReady(a,xz[0],xz[1]);
            boolean readyB=readyA&&GenerationGameTest.entitiesReady(b,xz[2],xz[3]);
            if(!readyA||!readyB) {
                long now=System.nanoTime(),elapsed=now-entitiesSince[0];
                if(at[0]==0&&now>=nextReport[0]) {
                    dev.kyoki.unbound.Unbound.LOGGER.warn("P5.6 {} pair {} still awaits native entities after {} s",kind,at[0],java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(elapsed));
                    nextReport[0]=now+java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
                }
                if(elapsed>=java.util.concurrent.TimeUnit.SECONDS.toNanos(120)) {
                    String stage=kind+"-pair-"+at[0]+"-entities-"+java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(elapsed);
                    DimensionTicketProbe.captureTarget(a,stage,new ChunkPos(xz[0],xz[1]),null);
                    DimensionTicketProbe.captureTarget(b,stage,new ChunkPos(xz[2],xz[3]),null);
                    throw new IllegalStateException("Native dimension pair entity readiness timed out: "+kind+" sample "+at[0]);
                }
                return false;
            }
            GenerationGameTest.compareEntities(c, GeneratedEntitySnapshot.capture(a, xz[0], xz[1]), GeneratedEntitySnapshot.capture(b, xz[2], xz[3]), kind + " frame entities " + samples.get(at[0]).ordinal());
            if(at[0]==0)dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} first native entity snapshots matched",kind);
            waiting[0] = false;
            boolean batchEnd = at[0] + 1 == samples.size() || samples.get(at[0]).tile() != samples.get(at[0] + 1).tile();
            if (batchEnd) {
                releaseRetained(a, keptA); releaseRetained(b, keptB);
                retiring[0] = true;
                retirementSince[0] = System.nanoTime();
            }
            if (++at[0] % 50 == 0) dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} generated {} / {} fresh FULL pairs", kind, at[0], samples.size());
            return false;
        };
        return () -> {
            try { return comparison.run(); }
            catch (Exception | Error failure) {
                if (String.valueOf(failure.getMessage()).contains("generated NBT")) {
                    try { NetherCachedLightGameTest.capture(a, xz[0], xz[1]); NetherCachedLightGameTest.capture(b, xz[2], xz[3]); }
                    catch (Exception diagnostic) { failure.addSuppressed(diagnostic); }
                }
                releaseRetained(a, keptA); releaseRetained(b, keptB); throw failure;
            }
        };
    }

    private record ComparisonSample(int ordinal, int x, int z, long tile) { }

    private static void retainNeighborhood(ServerWorld world, Set<ChunkPos> retained, int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
            retain(world, retained, new ChunkPos(cx + dx, cz + dz));
    }

    private static boolean comparisonRetired(ServerWorld world) {
        return world.getChunkManager().getLoadedChunkCount() == 0
                && !world.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown();
    }

    /** Finish native callbacks before a different fixture can start another large load. */
    static Step retireFixture(ServerWorld world, String name) {
        return awaitStage(world, name, () -> retireComparisonChart(world), () -> new ChunkPos(0, 0), null);
    }

    /** A synchronous arena scan can return with 1,681 holders. Let storage catch up
     * between small unload windows. A holder count of zero does not fence queued NBT. */
    static Step retireArena(ServerWorld world) {
        return retireSavedFixture(world, "post-fountain");
    }

    static Step retireSavedFixture(ServerWorld world, String name) {
        var chunks = world.getChunkManager();
        var storage = chunks.threadedAnvilChunkStorage;
        return awaitStage(world, name, new Step() {
            private CompletableFuture<Void> writes;
            @Override public boolean run() {
                if (writes != null) {
                    if (!writes.isDone()) return false;
                    writes.join();
                    if (comparisonRetired(world)) return true;
                }
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(4);
                int[] checks = {16};
                chunks.tick(() -> checks[0]-- > 0 && System.nanoTime() < deadline, false);
                writes = storage.worker.completeAll(false);
                DimensionTicketProbe.pumpNativeTick(world, writes::isDone);
                return false;
            }
        }, () -> new ChunkPos(0, 0), null);
    }

    private static boolean retireComparisonChart(ServerWorld world) {
        boolean retired = true;
        for (ServerWorld chart : world.getServer().getWorlds()) {
            // TestServer's exhausted tick budget leaves ready unload callbacks in old charts.
            // An ordinary server gives every world a real unload window, including idle limbo.
            // Preserve the primary test world's spawn tickets and any intentionally occupied/forced chart.
            if (chart == world.getServer().getOverworld()
                    || chart != world && (!chart.getPlayers().isEmpty() || !chart.getForcedChunks().isEmpty())) continue;
            if (!retireIdleChart(chart)) retired = false;
        }
        return retired;
    }

    private static boolean retireIdleChart(ServerWorld world) {
        if (comparisonRetired(world)) return true;
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(50);
        // ServerChunkManager:302-313 ages native UNKNOWN tickets and executes real unloads.
        // Queue pumping alone does neither; do not keep refreshing the finished sample's tickets.
        world.getChunkManager().tick(() -> System.nanoTime() < deadline, false);
        DimensionTicketProbe.pumpNativeTick(world, () -> comparisonRetired(world));
        return comparisonRetired(world);
    }

    /** Streaming the complete 32x32 area keeps D17's tall-world memory limit out of the proof. */
    private static List<Step> checksum(TestContext c, ServerWorld world, String kind, int edge) {
        Snapshot[] baseline = new Snapshot[edge * edge];
        ServerPlayerEntity[] player = new ServerPlayerEntity[1];
        NbtList[] inventory = new NbtList[1];
        FrameState[] before = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        UUID sentinel = UUID.nameUUIDFromBytes(("unbound-phase5-" + kind).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        List<Step> steps = new ArrayList<>();
        Set<ChunkPos> retained=new HashSet<>();
        int[] originalDistances = {-1, -1};
        Runnable restoreDistances = () -> {
            if (originalDistances[0] < 0) return;
            var manager = world.getServer().getPlayerManager();
            manager.setViewDistance(originalDistances[0]); manager.setSimulationDistance(originalDistances[1]);
            originalDistances[0] = -1;
        };
        steps.add(once(() -> {
            before[0] = state(world);
            var manager = world.getServer().getPlayerManager();
            originalDistances[0] = manager.getViewDistance(); originalDistances[1] = manager.getSimulationDistance();
            // D17: make the new tall-world fixture's residency explicit. PlayerManager:822-837
            // applies these public native settings; restore them before any accepted fixture runs.
            manager.setViewDistance(2); manager.setSimulationDistance(2);
            // The player makes this an occupied rebase without ticking the photographed fixture itself.
            player[0] = player(world.getServer(), world, "p5-" + kind, -100000.5, STAND_Y, -100000.5);
            player[0].setNoGravity(true); player[0].setInvulnerable(true);
            player[0].getInventory().setStack(0, new ItemStack(Items.DIAMOND, 19));
            inventory[0] = player[0].getInventory().writeNbt(new NbtList());
            retain(world,retained,new ChunkPos(BASE,BASE));
            plant(world, sentinel);
        }));
        steps.add(awaitStage(world,kind+"-sentinel-visible",()->world.getEntity(sentinel)!=null,
                ()->new ChunkPos(BASE,BASE),sentinel));
        steps.add(once(()->releaseRetained(world,retained)));
        // A player join starts substantial asynchronous terrain work even at native view 2.
        // Establish the occupied fixture before asking the bounded rebase transaction to drain it.
        steps.add(awaitStage(world,kind+"-player-cluster-ready",()->DimensionTicketProbe.playerClusterReady(world,
                player[0].getChunkPos().x,player[0].getChunkPos().z),()->player[0].getChunkPos(),null));
        steps.add(photograph(c, world, kind, edge, baseline, 0,retained));
        steps.add(once(() -> {releaseRetained(world,retained);move[0] = engine(world).request(world, 1, 0, 0);}));
        steps.add(waitRebase(world, move, kind + "-positive"));
        steps.add(once(() -> {
            c.assertTrue(move[0].join().ok(), "occupied dimension rebase failed: " + move[0].join().message());
            c.assertTrue(player[0].getServerWorld() == world && player[0].getX() == -100000.5 - FrameConstants.SECTOR_BLOCKS, "the live dimension player followed the frame exactly");
            c.assertTrue(player[0].getInventory().writeNbt(new NbtList()).equals(inventory[0]), "dimension player inventory survived");
        }));
        steps.add(photograph(c, world, kind, edge, baseline, 1,retained));
        steps.add(once(() -> {releaseRetained(world,retained);move[0] = engine(world).request(world, -1, 0, 0);}));
        steps.add(waitRebase(world, move, kind + "-negative"));
        steps.add(once(() -> c.assertTrue(move[0].join().ok() && state(world).equals(before[0]), "dimension frame returned exactly")));
        steps.add(photograph(c, world, kind, edge, baseline, 2,retained));
        steps.add(once(() -> {
            c.assertTrue(player[0].getX() == -100000.5 && player[0].getInventory().writeNbt(new NbtList()).equals(inventory[0]), "dimension player and inventory returned exactly");
            disconnect(world.getServer(), player[0]);
            releaseRetained(world,retained);
            restoreDistances.run();
            dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} {}x{} occupied rebase checksum and shifted views matched", kind, edge, edge);
        }));
        return steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error problem) {
                try { releaseRetained(world,retained); } catch (RuntimeException cleanup) { problem.addSuppressed(cleanup); }
                try { restoreDistances.run(); } catch (RuntimeException restore) { problem.addSuppressed(restore); }
                throw problem;
            }
        }).toList();
    }

    private static Step waitRebase(ServerWorld world, CompletableFuture<RebaseEngine.Result>[] move, String name) {
        int[] ticks = {0};
        return () -> {
            DimensionTicketProbe.pumpNativeTick(world, () -> move[0].isDone());
            if (move[0].isDone()) return true;
            int tick = ++ticks[0];
            if (tick == 100 || tick == 1100) DimensionTicketProbe.capture(world, name + "-tick" + tick);
            return false;
        };
    }

    private static Step awaitStage(ServerWorld world,String name,Step ready,java.util.function.Supplier<ChunkPos> target,UUID sentinel) {
        long[] started={0},nextReport={0};
        return ()->{
            long now=System.nanoTime();
            if(started[0]==0){started[0]=now;nextReport[0]=now+java.util.concurrent.TimeUnit.SECONDS.toNanos(30);dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 stage begins {}",name);}
            if(ready.run()){dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 stage ready {} after {} ms",name,java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started[0]));return true;}
            long elapsed=now-started[0];
            if(now>=nextReport[0]) {
                dev.kyoki.unbound.Unbound.LOGGER.warn("P5.6 stage {} still pending after {} s",name,java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(elapsed));
                nextReport[0]=now+java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
            }
            if(elapsed>=java.util.concurrent.TimeUnit.SECONDS.toNanos(120)) {
                DimensionTicketProbe.captureTarget(world,name+"-timeout",target.get(),sentinel);
                throw new IllegalStateException("Native dimension stage timed out: "+name+"; actual holder/entity evidence retained");
            }
            return false;
        };
    }

    private static void plant(ServerWorld world, UUID sentinel) {
        int block = BASE * 16;
        BlockPos chest = new BlockPos(block + 3, STAND_Y, block + 3), bed = new BlockPos(block + 8, STAND_Y, block + 8);
        world.getChunk(BASE, BASE);
        for (int x = 1; x < 12; x++) for (int z = 1; z < 12; z++) world.setBlockState(new BlockPos(block + x, STAND_Y - 1, block + z), Blocks.STONE.getDefaultState());
        world.setBlockState(chest, Blocks.CHEST.getDefaultState());
        ((ChestBlockEntity)world.getBlockEntity(chest)).setStack(0, new ItemStack(Items.NETHERITE_INGOT, 7));
        world.setBlockState(bed.west(), Blocks.RED_BED.getDefaultState().with(BedBlock.FACING, Direction.EAST).with(BedBlock.PART, BedPart.FOOT));
        world.setBlockState(bed, Blocks.RED_BED.getDefaultState().with(BedBlock.FACING, Direction.EAST).with(BedBlock.PART, BedPart.HEAD));
        world.getPointOfInterestStorage().add(bed, world.getRegistryManager().getWrapperOrThrow(RegistryKeys.POINT_OF_INTEREST_TYPE).getOrThrow(PointOfInterestTypes.HOME));
        var entity = EntityType.ARMOR_STAND.create(world);
        if (entity == null) throw new IllegalStateException("native armor stand could not be created");
        entity.setUuid(sentinel); entity.setNoGravity(true); entity.setInvulnerable(true);
        entity.refreshPositionAndAngles(block + 6.5, STAND_Y, block + 6.5, 0, 0);
        boolean spawned=world.spawnEntity(entity);
        dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 sentinel spawn {} uuid={} admitted={}",world.getRegistryKey().getValue(),sentinel,spawned);
        world.scheduleBlockTick(chest, Blocks.CHEST, 1000000);
        world.scheduleFluidTick(chest.up(), Fluids.WATER, 1000000);
    }

    private static Step photograph(TestContext c, ServerWorld world, String kind, int edge, Snapshot[] baseline, int pass,Set<ChunkPos> retained) {
        int[] at = {0};
        return () -> {
            if (at[0] == baseline.length) return true;
            int x = BASE + at[0] % edge - (pass == 1 ? FrameConstants.SECTOR_CHUNKS : 0), z = BASE + at[0] / edge;
            ChunkPos cell=new ChunkPos(x,z);
            retain(world,retained,cell);
            WorldChunk chunk = world.getChunk(x, z);
            chunk.runPostProcessing();
            world.disableTickSchedulers(chunk);
            if (!GenerationGameTest.entitiesReady(world, x, z)) return false;
            Snapshot snapshot = Snapshot.take(world, x, z, 1);
            if (at[0] == 0) {
                BlockPos chest = new BlockPos(x * 16 + 3, STAND_Y, z * 16 + 3);
                c.assertTrue(chunk.getBlockTickScheduler().isQueued(chest, Blocks.CHEST), kind + " scheduled block work survived pass " + pass);
                c.assertTrue(chunk.getFluidTickScheduler().isQueued(chest.up(), Fluids.WATER), kind + " scheduled fluid work survived pass " + pass);
                c.assertTrue(snapshot.blockEntities.size() > 0 && snapshot.entities.size() > 0 && snapshot.pois.size() > 0,
                        kind + " checksum includes real block entities, a stable UUID entity and POIs");
            }
            if (pass == 0) baseline[at[0]] = snapshot;
            else {
                List<String> differences = baseline[at[0]].diff(snapshot);
                differences.addAll(baseline[at[0]].shiftDiff(snapshot, pass == 1 ? -FrameConstants.SECTOR_BLOCKS : 0, 0, 0));
                if (!differences.isEmpty()) {
                    Path evidence = Path.of("dimension-checksum-diffs", kind, "pass-" + pass + "-cell-" + at[0]);
                    Files.createDirectories(evidence);
                    baseline[at[0]].write(evidence.resolve("before.snapshot"));
                    snapshot.write(evidence.resolve("after.snapshot"));
                    Files.writeString(evidence.resolve("frame-current.json"), state(world).toJson());
                    Files.write(evidence.resolve("differences.txt"), differences);
                }
                c.assertTrue(differences.isEmpty(), kind + " area cell " + at[0] + " pass " + pass + ": " + differences);
            }
            world.getChunkManager().removeTicket(RESIDENCY,cell,0,cell);
            retained.remove(cell);
            // This world stays occupied: service real native unloads without waiting for zero
            // holders or dropping the player's tickets. TestServer otherwise supplies no budget.
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(50);
            world.getChunkManager().tick(() -> System.nanoTime() < deadline, false);
            DimensionTicketProbe.pumpNativeTick(world, () -> false);
            at[0]++;
            if (at[0] % 256 == 0) dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 {} checksum pass {}: {} / {} cells", kind, pass, at[0], baseline.length);
            return false;
        };
    }

    private static void retain(ServerWorld world,Set<ChunkPos> retained,ChunkPos cell) {
        if(retained.add(cell))world.getChunkManager().addTicket(RESIDENCY,cell,0,cell);
    }

    private static void releaseRetained(ServerWorld world,Set<ChunkPos> retained) {
        for(ChunkPos cell:retained)world.getChunkManager().removeTicket(RESIDENCY,cell,0,cell);
        retained.clear();
    }

    private static void writePersistence(TestContext c, ServerWorld world, Path marker) throws Exception {
        JsonObject stored = new JsonObject();
        stored.addProperty("writer", ProcessHandle.current().pid());
        stored.addProperty("frame", state(world).toJson());
        for (int i = 0; i < EDIT_X.length; i++) {
            BlockPos position = new BlockPos(EDIT_X[i], STAND_Y, EDIT_Z[i]);
            world.getChunk(position.getX() >> 4, position.getZ() >> 4);
            world.setBlockState(position, EDIT_BLOCKS[i].getDefaultState());
            c.assertTrue(world.getBlockState(position).isOf(EDIT_BLOCKS[i]), "far dimension edit is visible");
        }
        world.getServer().save(false, true, true);
        Files.writeString(marker, new Gson().toJson(stored));
        noVanillaRegions(c, world);
    }

    private static void verifyPersistence(TestContext c, ServerWorld world, Path marker) throws Exception {
        c.assertTrue(Files.exists(marker), "the far-dimension write lifetime must run first");
        JsonObject stored = new Gson().fromJson(Files.readString(marker), JsonObject.class);
        c.assertTrue(stored.get("writer").getAsLong() != ProcessHandle.current().pid(), "far edits require an independent JVM");
        c.assertTrue(state(world).equals(FrameState.fromJson(stored.get("frame").getAsString())), "logical far dimension frame survived restart");
        c.assertTrue(state(world).origin().sectorX().abs().compareTo(BigInteger.valueOf(1000000)) > 0, "the saved window is actually far away logically");
        for (int i = 0; i < EDIT_X.length; i++) {
            BlockPos position = new BlockPos(EDIT_X[i], STAND_Y, EDIT_Z[i]);
            world.getChunk(position.getX() >> 4, position.getZ() >> 4);
            c.assertTrue(world.getBlockState(position).isOf(EDIT_BLOCKS[i]), "after independent restart, dimension edit " + i + " survived at " + position);
        }
        noVanillaRegions(c, world);
    }

    private static void noVanillaRegions(TestContext c, ServerWorld world) throws Exception {
        Path region = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()).resolve("region");
        if (!Files.isDirectory(region)) return;
        try (var paths = Files.walk(region)) { c.assertTrue(paths.noneMatch(p -> p.toString().endsWith(".mca")), "logical dimension never writes vanilla .mca regions"); }
    }
}
