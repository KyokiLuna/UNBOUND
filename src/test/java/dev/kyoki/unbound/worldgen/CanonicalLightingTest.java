package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.InitializedDarkSky;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.LightingProvider;
import org.junit.jupiter.api.Test;

class CanonicalLightingTest {
    @Test void settledEmitterSectionIsReadOnlyOnceDuringRestore() {
        var target = lightChamber(true);
        var at = new BlockPos.Mutable();
        for (int y = 16; y < 32; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            target.setBlockState(at.set(x, y, z), Blocks.MAGMA_BLOCK.getDefaultState(), false);
        var lighting = lightChamberProvider(target);
        lighting.propagateLight(target.getPos());
        drain(lighting);
        var expected = blockLightValues(lighting, target);
        var section = target.getSection(1);
        var counted = new ChunkSection(section.getBlockStateContainer(), section.getBiomeContainer()) {
            int reads;
            @Override public BlockState getBlockState(int x, int y, int z) {
                reads++;
                return super.getBlockState(x, y, z);
            }
        };
        target.getSectionArray()[1] = counted;
        GenerationLightRestore.reconcileEdgesOnLightThread(lighting, target);
        assertEquals(4096, counted.reads, "a settled emitter needs no second source search");
        drain(lighting);
        assertArrayEquals(expected, blockLightValues(lighting, target));
    }

    @Test void settledLavaDoesNotQueueInteriorRepairs() {
        assertSettledEmission(Blocks.LAVA.getDefaultState());
    }

    @Test void opaqueEmittersRecoverFromDarknessThenStaySettled() {
        assertSettledEmission(Blocks.MAGMA_BLOCK.getDefaultState());
    }

    private static void assertSettledEmission(BlockState source) {
        var target = lightChamber(true);
        var at = new BlockPos.Mutable();
        for (int y = 16; y < 32; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            target.setBlockState(at.set(x, y, z), source, false);
        var oracle = lightChamberProvider(target);
        oracle.propagateLight(target.getPos());
        drain(oracle);
        var expected = blockLightValues(oracle, target);
        var lighting = lightChamberProvider(target);
        GenerationLightRestore.reconcileEdgesOnLightThread(lighting, target);
        int recovery = ((ChunkLightProvider<?, ?>) lighting.get(LightType.BLOCK)).doLightUpdates();
        drain(lighting);
        assertArrayEquals(expected, blockLightValues(lighting, target));
        assertTrue(recovery <= 4096, "a dark section only needs one increase per emitter, got " + recovery);
        assertEquals(source.getLuminance(), lighting.get(LightType.BLOCK).getLightLevel(new BlockPos(8, 24, 8)));
        GenerationLightRestore.reconcileEdgesOnLightThread(lighting, target);
        int work = ((ChunkLightProvider<?, ?>) lighting.get(LightType.BLOCK)).doLightUpdates();
        drain(lighting);
        assertArrayEquals(expected, blockLightValues(lighting, target));
        int shell = 16 * 16 * 16 - 14 * 14 * 14;
        assertTrue(work <= shell, "unchanged emission should need at most one increase per boundary cell, got " + work);
    }

    @Test void restoredGradientsSurviveDarkHolesButLoseRemovedAndObstructedSources() {
        var random = new java.util.Random(845719);
        var at = new BlockPos.Mutable();
        for (int trial = 0; trial < 12; trial++) {
            var target = lightChamber(false);
            var oldSource = new BlockPos(8, 16, 8);
            var retained = new BlockPos(4, 31, 8);
            target.setBlockState(oldSource, Blocks.LAVA.getDefaultState(), false);
            target.setBlockState(retained, Blocks.GLOWSTONE.getDefaultState(), false);
            for (int n = 0; n < 160; n++) {
                at.set(1 + random.nextInt(14), 3 + random.nextInt(42), 1 + random.nextInt(14));
                if (at.equals(oldSource) || at.equals(retained)) continue;
                target.setBlockState(at,
                        (n % 2 == 0 ? Blocks.NETHERRACK : Blocks.STONE_SLAB).getDefaultState(), false);
            }
            var original = lightChamberProvider(target);
            original.propagateLight(target.getPos());
            drain(original);
            target.setBlockState(oldSource, Blocks.AIR.getDefaultState(), false);
            target.setBlockState(retained.east(), Blocks.NETHERRACK.getDefaultState(), false);
            target.setBlockState(new BlockPos(9, 4, 4), Blocks.TORCH.getDefaultState(), false);
            target.setBlockState(new BlockPos(4, 30, 8), Blocks.MAGMA_BLOCK.getDefaultState(), false);
            var oracle = lightChamberProvider(target);
            oracle.propagateLight(target.getPos());
            drain(oracle);
            var restored = lightChamberProvider(target);
            for (int y = 0; y < 3; y++) {
                var pos = ChunkSectionPos.from(target.getPos(), y);
                var saved = original.get(LightType.BLOCK).getLightSection(pos).copy();
                for (int i = 0; i < 160; i++) saved.set(random.nextInt(16), random.nextInt(16),
                        random.nextInt(16), i % 4 == 0 ? 15 : 0);
                restored.enqueueSectionData(LightType.BLOCK, pos, saved);
            }
            GenerationLightRestore.reconcileEdgesOnLightThread(restored, target);
            drain(restored);
            assertArrayEquals(blockLightValues(oracle, target), blockLightValues(restored, target), "trial " + trial);
        }
    }

    private static ProtoChunk lightChamber(boolean sealMiddleSection) {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var target = chunk(biomes, 0, 0, 0, 48);
        var at = new BlockPos.Mutable();
        for (int y = 0; y < 48; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            if (x == 0 || x == 15 || z == 0 || z == 15 || y == 0 || y == 47 || sealMiddleSection && (y == 15 || y == 32))
                target.setBlockState(at.set(x, y, z), Blocks.NETHERRACK.getDefaultState(), false);
        return target;
    }

    private static LightingProvider lightChamberProvider(ProtoChunk target) {
        var lighting = new LightingProvider(new View(target), true, false);
        for (int section = 0; section < 3; section++)
            lighting.setSectionStatus(ChunkSectionPos.from(target.getPos(), section), false);
        drain(lighting);
        return lighting;
    }

    @Test void freshDarkExtensionRecoversNativeLightBelowTheFloor() {
        extensionHalo(false, false);
    }

    @Test void savedDarkExtensionRecoversNativeLightBelowTheFloor() {
        extensionHalo(false, true);
    }

    @Test void freshDarkExtensionRecoversNativeLightAboveTheCeiling() {
        extensionHalo(true, false);
    }

    @Test void savedDarkExtensionRecoversNativeLightAboveTheCeiling() {
        extensionHalo(true, true);
    }

    // Pair 12: the north column retained level 2 one block below the floor, but the
    // newly installed center column was dark at (14,-129,0). No path through solid rock.
    private static void extensionHalo(boolean upper, boolean saved) {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var context = generator.context(FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId("unbound:the_nether")));
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var target = chunk(biomes, 0, 0, -128, 512);
        var donor = chunk(biomes, 0, -1, -128, 512);
        int edge = upper ? 383 : -128;
        var emitter = new BlockPos(14, edge, -13);
        var witness = new BlockPos(14, upper ? 384 : -129, 0);
        var geometry = Map.of(target.getPos().toLong(), target, donor.getPos().toLong(), donor);
        for (var column : geometry.values()) {
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                column.setBlockState(new BlockPos(x, edge, column.getPos().getStartZ() + z), Blocks.NETHERRACK.getDefaultState(), false);
        }
        donor.setBlockState(emitter, Blocks.GLOWSTONE.getDefaultState(), false);
        var lighting = new LightingProvider(new View(geometry), true, false);
        for (var column : geometry.values())
            lighting.setSectionStatus(ChunkSectionPos.from(column.getPos(), edge >> 4), false);
        drain(lighting);
        for (var column : geometry.values()) lighting.propagateLight(column.getPos());
        drain(lighting);
        var block = lighting.get(LightType.BLOCK);
        var section = ChunkSectionPos.from(witness);
        var expected = block.getLightSection(section).copy();
        assertEquals(2, block.getLightLevel(witness.north()));
        assertEquals(1, block.getLightLevel(witness));
        if (saved) lighting.enqueueSectionData(LightType.BLOCK, section, new ChunkNibbleArray());
        else CanonicalLighting.prepareExtensions(lighting, context, target);
        drain(lighting);
        assertEquals(0, block.getLightLevel(witness), "the replacement dark array must be installed");
        assertEquals(2, block.getLightLevel(witness.north()));
        if (saved) GenerationLightRestore.load(context, () -> GenerationLightRestore.restoreTask(lighting, target)).run();
        else GenerationLightBatch.scoped(lighting, () -> {
            context.run(() -> GenerationLightRestore.reconcileProjectedBlockLight(lighting, target));
            GenerationLightBatch.flush(lighting); // the submitting context has already exited
        });
        drain(lighting);
        assertEquals(1, block.getLightLevel(witness), "the native donor must reach the new halo");
        assertArrayEquals(expected.asByteArray(), block.getLightSection(section).asByteArray());
        donor.setBlockState(emitter, Blocks.NETHERRACK.getDefaultState(), false);
        lighting.checkBlock(emitter);
        drain(lighting);
        assertEquals(0, block.getLightLevel(witness), "the repaired boundary cannot become a permanent emitter");
    }

    @Test void excludedSourceAndPagedBoundaryLightSurviveDeferredRestore() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var paged = new LogicalChunkGenerator(generator.getBiomeSource(), generator.settings(), generator.logicalDimension(), "", true);
        paged.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        var frame = FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId("unbound:the_nether"));
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        // The Nether density band ends at 128, but the feature source continues to 256.
        // A light source at 192 must not disappear just because the physical clip hides it.
        for (int top : new int[]{192, 384}) {
            var context = (top == 192 ? generator : paged).context(frame);
            var target = chunk(biomes, 0, 0, -128, top + 128);
            var lighting = new LightingProvider(new View(target), true, false);
            var at = new BlockPos(8, top, 8);
            var section = ChunkSectionPos.from(at);
            lighting.setSectionStatus(ChunkSectionPos.from(at.down()), false);
            lighting.setColumnEnabled(target.getPos(), true);
            drain(lighting);
            var guard = new ChunkNibbleArray();
            guard.set(8, 0, 8, 15);
            lighting.enqueueSectionData(LightType.BLOCK, section, guard);
            drain(lighting);
            assertEquals(15, lighting.get(LightType.BLOCK).getLightLevel(at));
            var task = GenerationLightRestore.load(context, () -> GenerationLightRestore.restoreTask(lighting, target));
            generator.context(frame).run(task); // unrelated context on the consuming thread
            drain(lighting);
            assertEquals(15, lighting.get(LightType.BLOCK).getLightLevel(at), "hidden geometry at " + top);
        }
    }

    @Test void restoredBlockEdgesRetainQueuedNeighborLight() {
        assertRestoredBlockEdges(false);
    }

    @Test void queuedDarkTargetCannotOverwriteIncomingBlockRestoration() {
        assertRestoredBlockEdges(true);
    }

    @Test void initializedNeighborEmissionAnchorsRestoredBlockEdges() {
        assertRestoredBlockEdges(false, false);
    }

    private static void assertRestoredBlockEdges(boolean queuedDarkTarget) {
        assertRestoredBlockEdges(queuedDarkTarget, true);
    }

    private static void assertRestoredBlockEdges(boolean queuedDarkTarget, boolean queuedDonor) {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> geometry = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var source = chunk(biomes, x, z, 0, 256);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++)
                source.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            geometry.put(source.getPos().toLong(), source);
        }
        ProtoChunk target = geometry.get(ChunkPos.toLong(0, 0)), donor = geometry.get(ChunkPos.toLong(1, 0));
        var emitter = new BlockPos(19, 52, 11);
        donor.setBlockState(emitter, Blocks.SHROOMLIGHT.getDefaultState(), false);
        Map<Long, BlockState[]> unchanged = new HashMap<>();
        geometry.forEach((key, source) -> unchanged.put(key, blockStates(source)));

        var oracle = new LightingProvider(new View(geometry), true, false);
        for (var source : geometry.values()) for (int section = 0; section < source.countVerticalSections(); section++)
            if (!source.getSectionArray()[section].isEmpty())
                oracle.setSectionStatus(ChunkSectionPos.from(source.getPos(), source.sectionIndexToCoord(section)), false);
        drain(oracle);
        for (var source : geometry.values()) oracle.propagateLight(source.getPos());
        drain(oracle);
        int[] expected = blockLightValues(oracle, target);
        var targetEdge = new BlockPos(15, 51, 11);
        var donorEdge = targetEdge.east();
        assertEquals(15, oracle.get(LightType.BLOCK).getLightLevel(emitter));
        assertEquals(11, oracle.get(LightType.BLOCK).getLightLevel(donorEdge));
        assertEquals(10, oracle.get(LightType.BLOCK).getLightLevel(targetEdge));

        var restored = new LightingProvider(new View(geometry), true, false);
        for (int section = 0; section < target.countVerticalSections(); section++)
            restored.setSectionStatus(ChunkSectionPos.from(target.getPos(), target.sectionIndexToCoord(section)), false);
        for (int section = 0; section < donor.countVerticalSections(); section++)
            if (!donor.getSectionArray()[section].isEmpty())
                restored.setSectionStatus(ChunkSectionPos.from(donor.getPos(), donor.sectionIndexToCoord(section)), false);
        restored.setColumnEnabled(target.getPos(), true);
        restored.setColumnEnabled(donor.getPos(), false);
        for (int section = restored.getBottomY(); section < restored.getTopY(); section++) {
            var pos = ChunkSectionPos.from(target.getPos(), section);
            var saved = oracle.get(LightType.BLOCK).getLightSection(pos);
            restored.enqueueSectionData(LightType.BLOCK, pos, saved == null ? new ChunkNibbleArray() : saved.copy());
        }
        drain(restored);
        assertArrayEquals(expected, blockLightValues(restored, target), "the target's correct saved field is already installed before restoration checks");
        assertTrue(restored.isLightingEnabled(ChunkSectionPos.from(targetEdge)));
        assertFalse(restored.isLightingEnabled(ChunkSectionPos.from(donorEdge)), "the initialized donor has not enabled native emission");
        assertEquals(0, restored.get(LightType.BLOCK).getLightLevel(donorEdge), "the donor's installed field is genuinely weak");
        assertEquals(15, donor.getBlockState(emitter).getLuminance(), "real donor geometry is available throughout");

        if (queuedDarkTarget) {
            for (int section = restored.getBottomY(); section < restored.getTopY(); section++)
                restored.enqueueSectionData(LightType.BLOCK, ChunkSectionPos.from(target.getPos(), section), new ChunkNibbleArray());
            assertEquals(0, restored.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(targetEdge)).get(15, 3, 11),
                    "a queued stale target import is genuinely dark");
            assertEquals(10, restored.get(LightType.BLOCK).getLightLevel(targetEdge),
                    "the previously published target still contains its earlier correct field");
        }

        // Native queueData is visible through getLightSection before updateLight installs it.
        // Do not drain: production edge checks must handle this real queued-versus-installed state.
        if (queuedDonor) {
            for (int section = restored.getBottomY(); section < restored.getTopY(); section++) {
                var pos = ChunkSectionPos.from(donor.getPos(), section);
                var saved = oracle.get(LightType.BLOCK).getLightSection(pos);
                restored.enqueueSectionData(LightType.BLOCK, pos, saved == null ? new ChunkNibbleArray() : saved.copy());
            }
            var queued = restored.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(donorEdge));
            assertNotNull(queued);
            assertEquals(11, queued.get(0, 3, 11), "the public donor section exposes its correct queued incoming light");
        }
        assertEquals(0, restored.get(LightType.BLOCK).getLightLevel(donorEdge), "the same donor's published field is still weak until the native update");

        GenerationLightRestore.reconcileEdgesOnLightThread(restored, target);
        drain(restored);
        assertFalse(restored.hasUpdates(), "native checks, decreases, increases and queued installation all complete");
        assertTrue(restored.isLightingEnabled(ChunkSectionPos.from(donorEdge)), "initialized real donor geometry anchors native sources before boundary decreases");
        geometry.forEach((key, source) -> assertArrayEquals(unchanged.get(key), blockStates(source), "restoration changed geometry in " + source.getPos()));
        assertArrayEquals(expected, blockLightValues(restored, target), "restored BLOCK edges must retain the complete field with initialized donor geometry, including pending imports");

        // A live block edit notifies native lighting before the saved donor arrays are replaced.
        // Published halo values must not resurrect the removed emitter during reconciliation.
        donor.setBlockState(emitter, Blocks.AIR.getDefaultState(), false);
        restored.checkBlock(emitter);
        for (int section = restored.getBottomY(); section < restored.getTopY(); section++)
            restored.enqueueSectionData(LightType.BLOCK, ChunkSectionPos.from(donor.getPos(), section), new ChunkNibbleArray());
        GenerationLightRestore.reconcileEdgesOnLightThread(restored, target);
        // Both cached columns run their native LIGHT restore pass; merely replacing donor
        // arrays does not enqueue the donor's boundary decreases into its other neighbors.
        GenerationLightRestore.reconcileEdgesOnLightThread(restored, donor);
        drain(restored);
        assertArrayEquals(new int[expected.length], blockLightValues(restored, target), "removing the donor emitter still darkens the entire restored field");
        assertTrue(donor.getBlockState(emitter).isAir(), "restoration does not recreate the removed emitter");

        var unallocated = new LightingProvider(new View(geometry), true, false);
        unallocated.setSectionStatus(ChunkSectionPos.from(target.getPos(), 0), false);
        drain(unallocated);
        var absent = ChunkSectionPos.from(donorEdge);
        assertEquals(net.minecraft.world.chunk.light.LightStorage.Status.EMPTY,
                ((ChunkLightProvider<?, ?>)unallocated.get(LightType.BLOCK)).getStatus(absent.asLong()));
        assertEquals(net.minecraft.world.chunk.light.LightStorage.Status.LIGHT_ONLY,
                ((ChunkLightProvider<?, ?>)unallocated.get(LightType.BLOCK)).getStatus(ChunkSectionPos.from(donor.getPos(), 0).asLong()));
        var pending = new ChunkNibbleArray(); pending.set(0, 3, 11, 11);
        unallocated.enqueueSectionData(LightType.BLOCK, absent, pending);
        GenerationLightRestore.reconcileEdgesOnLightThread(unallocated, target);
        assertDoesNotThrow(() -> drain(unallocated), "queued data without allocated native storage cannot become an increase source");
        assertFalse(unallocated.isLightingEnabled(absent), "a halo-only column is not activated without its own initialized data");
    }

    @Test void obsoleteOpenCageNeighborLightCannotEscapeAnEnclosedSource() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> geometry = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            // Keep the full open-source reach inside real sections. Excluded-Y halos
            // represent genuine unseen geometry and must not be revalidated as AIR.
            var source = chunk(biomes, x, z, 80, 48);
            geometry.put(source.getPos().toLong(), source);
        }
        ProtoChunk target = geometry.get(ChunkPos.toLong(0, 0)), donor = geometry.get(ChunkPos.toLong(1, 1));
        var emitter = new BlockPos(20, 103, 17);
        var removedEmitter = new BlockPos(20, 94, 17);
        var witness = new BlockPos(15, 101, 15);
        BlockPos[] cage = {emitter.west(), emitter.east(), emitter.down(), emitter.up(), emitter.north(), emitter.south()};
        donor.setBlockState(emitter, Blocks.LAVA.getDefaultState(), false);
        donor.setBlockState(removedEmitter, Blocks.GLOWSTONE.getDefaultState(), false);

        // Independent native solves use the same actual geometry, before and after closing the cage.
        java.util.function.Supplier<LightingProvider> solveNative = () -> {
            var provider = new LightingProvider(new View(geometry), true, false);
            for (var source : geometry.values()) for (int section = 5; section <= 7; section++)
                if (!source.getSection(source.getSectionIndex(section * 16)).isEmpty())
                    provider.setSectionStatus(ChunkSectionPos.from(source.getPos(), section), false);
            drain(provider);
            for (var source : geometry.values()) provider.propagateLight(source.getPos());
            drain(provider);
            return provider;
        };
        var open = solveNative.get();
        assertEquals(15, open.get(LightType.BLOCK).getLightLevel(emitter));
        assertEquals(6, open.get(LightType.BLOCK).getLightLevel(witness), "the open native source really produces the retained pair146 Manhattan halo");
        Map<Long, Map<Integer, ChunkNibbleArray>> obsolete = new HashMap<>();
        for (var source : geometry.values()) {
            Map<Integer, ChunkNibbleArray> sections = new HashMap<>();
            for (int section = open.getBottomY(); section < open.getTopY(); section++) {
                var saved = open.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(source.getPos(), section));
                sections.put(section, saved == null ? new ChunkNibbleArray() : saved.copy());
            }
            obsolete.put(source.getPos().toLong(), sections);
        }

        for (BlockPos wall : cage) donor.setBlockState(wall, Blocks.NETHERRACK.getDefaultState(), false);
        donor.setBlockState(removedEmitter, Blocks.AIR.getDefaultState(), false);
        Map<Long, BlockState[]> unchanged = new HashMap<>();
        geometry.forEach((key, source) -> unchanged.put(key, blockStates(source)));
        var closed = solveNative.get();
        int[] expected = blockLightValues(closed, target);
        assertArrayEquals(new int[12288], expected, "a fully enclosed native source cannot illuminate any target voxel");
        assertEquals(15, closed.get(LightType.BLOCK).getLightLevel(emitter));
        for (BlockPos wall : cage) assertEquals(0, closed.get(LightType.BLOCK).getLightLevel(wall));
        var snapshot = CanonicalLighting.solve(target.getPos(), geometry, false);
        assertEquals(0, snapshot.light(LightType.BLOCK, witness.getX(), witness.getY(), witness.getZ()), "the private canonical solve also sees the completed cage");
        var context = generator.context(FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId("unbound:the_nether")));

        java.util.function.Supplier<LightingProvider> restoreQueuedNeighbors = () -> {
            var provider = new LightingProvider(new View(geometry), true, false);
            for (var source : geometry.values()) {
                // Native INITIALIZE_LIGHT marks only nonempty sections. An actual
                // initialized empty column can own LIGHT_ONLY data without any DATA.
                source.setLightingProvider(provider);
                source.setStatus(ChunkStatus.INITIALIZE_LIGHT);
                for (int section = 5; section <= 7; section++)
                    if (!source.getSection(source.getSectionIndex(section * 16)).isEmpty())
                        provider.setSectionStatus(ChunkSectionPos.from(source.getPos(), section), false);
                provider.setColumnEnabled(source.getPos(), source == target);
            }
            drain(provider);
            assertEquals(net.minecraft.world.chunk.light.LightStorage.Status.LIGHT_ONLY,
                    ((ChunkLightProvider<?, ?>)provider.get(LightType.BLOCK)).getStatus(ChunkSectionPos.from(target.getPos(), 6).asLong()),
                    "the real initialized empty target has no own DATA section");
            assertEquals(net.minecraft.world.chunk.light.LightStorage.Status.LIGHT_ONLY,
                    ((ChunkLightProvider<?, ?>)provider.get(LightType.BLOCK)).getStatus(ChunkSectionPos.from(donor.getPos(), 5).asLong()),
                    "real empty air below the donor is LIGHT_ONLY, inside its physical bounds");
            assertTrue(donor.getBlockState(removedEmitter).isAir(), "the removed source is now real empty air");
            for (var source : geometry.values()) {
                for (int section = provider.getBottomY(); section < provider.getTopY(); section++) {
                    var pos = ChunkSectionPos.from(source.getPos(), section);
                    var saved = source == target ? closed.get(LightType.BLOCK).getLightSection(pos)
                            : obsolete.get(source.getPos().toLong()).get(section);
                    provider.enqueueSectionData(LightType.BLOCK, pos, saved == null ? new ChunkNibbleArray() : saved.copy());
                }
            }
            assertFalse(provider.isLightingEnabled(ChunkSectionPos.from(emitter)), "the initialized donor has not activated its real enclosed source");
            assertEquals(14, provider.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(cage[0])).get(3, 7, 1),
                    "the queued donor still contains the obsolete open-cage field inside a now-solid wall");
            assertEquals(0, provider.get(LightType.BLOCK).getLightLevel(cage[0]), "the obsolete donor array has not been installed yet");
            assertEquals(15, provider.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(removedEmitter)).get(4, 14, 1),
                    "an obsolete native field remains at the removed source inside LIGHT_ONLY air");
            return provider;
        };
        java.util.function.IntConsumer exercise = mode -> {
            var restored = restoreQueuedNeighbors.get();
            if (mode == 2) GenerationLightBatch.scoped(restored, () -> {
                snapshot.projectTo(restored, context, target);
                GenerationLightRestore.reconcileProjectedBlockLight(restored, donor);
                GenerationLightBatch.flush(restored);
            });
            else if (mode == 1) snapshot.projectTo(restored, context, target);
            else GenerationLightRestore.reconcileEdgesOnLightThread(restored, target);
            drain(restored);
            assertAll("restored obsolete neighbor mode=" + mode,
                    () -> assertArrayEquals(expected, blockLightValues(restored, target), "obsolete incoming light must not reseed the complete correct dark target"),
                    () -> assertEquals(15, restored.get(LightType.BLOCK).getLightLevel(emitter), "the real enclosed source remains active"),
                    () -> { for (BlockPos wall : cage) assertEquals(0, restored.get(LightType.BLOCK).getLightLevel(wall), "the closed source wall must lose obsolete light at " + wall); },
                    () -> geometry.forEach((key, source) -> assertArrayEquals(blockLightValues(closed, source), blockLightValues(restored, source),
                            "the entire existing neighbor field, including real LIGHT_ONLY air, matches the native oracle in " + source.getPos())),
                    () -> geometry.forEach((key, source) -> assertArrayEquals(unchanged.get(key), blockStates(source), "reconciliation changed geometry in " + source.getPos())));
        };
        assertAll("both native entry paths reconcile the same queued obsolete neighbor fields",
                () -> exercise.accept(0), () -> exercise.accept(1), () -> exercise.accept(2));
    }

    @Test void newlyProjectedBlockEmissionReachesAnAlreadyLitNeighbor() {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var eastPos = new ChunkPos(1, 0);
        Map<Long, ProtoChunk> geometry = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = 0; x <= 2; x++) {
            var source = chunk(biomes, x, z, 0, 256);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++)
                source.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            geometry.put(source.getPos().toLong(), source);
        }
        ProtoChunk west = geometry.get(ChunkPos.toLong(0, 0)), east = geometry.get(eastPos.toLong());
        var emitter = new BlockPos(17, 50, 8);
        east.setBlockState(emitter, Blocks.GLOWSTONE.getDefaultState(), false);
        Map<Long, BlockState[]> unchanged = new HashMap<>();
        geometry.forEach((key, source) -> unchanged.put(key, blockStates(source)));

        // The independent oracle performs an ordinary complete native solve over the same real geometry.
        var oracle = new LightingProvider(new View(geometry), true, false);
        for (var source : geometry.values()) for (int section = 0; section < source.countVerticalSections(); section++)
            if (!source.getSectionArray()[section].isEmpty())
                oracle.setSectionStatus(ChunkSectionPos.from(source.getPos(), source.sectionIndexToCoord(section)), false);
        drain(oracle);
        for (var source : geometry.values()) oracle.propagateLight(source.getPos());
        drain(oracle);
        assertEquals(15, oracle.get(LightType.BLOCK).getLightLevel(emitter));
        assertEquals(13, oracle.get(LightType.BLOCK).getLightLevel(emitter.west(2)), "the real east emitter illuminates the west boundary");

        var projected = new LightingProvider(new View(geometry), true, false);
        // A restored west column can legitimately be dark until the newly generated east neighbor lights.
        // Native INITIALIZE_LIGHT marks geometry ready, enabling saved FULL columns but not fresh columns.
        for (int section = 0; section < west.countVerticalSections(); section++)
            projected.setSectionStatus(ChunkSectionPos.from(west.getPos(), west.sectionIndexToCoord(section)), false);
        for (int section = 0; section < east.countVerticalSections(); section++)
            if (!east.getSectionArray()[section].isEmpty())
                projected.setSectionStatus(ChunkSectionPos.from(eastPos, east.sectionIndexToCoord(section)), false);
        projected.setColumnEnabled(west.getPos(), true);
        projected.setColumnEnabled(eastPos, false);
        drain(projected);
        assertTrue(projected.isLightingEnabled(ChunkSectionPos.from(west.getPos(), 3)), "the already-lit west column is enabled");
        assertFalse(projected.isLightingEnabled(ChunkSectionPos.from(eastPos, 3)), "fresh east emission is not enabled at INITIALIZE_LIGHT");
        assertEquals(15, east.getBlockState(emitter).getLuminance(), "the fresh emitter geometry is already installed");
        assertEquals(0, projected.get(LightType.BLOCK).getLightLevel(emitter));

        for (int section = projected.getBottomY(); section < projected.getTopY(); section++) {
            var pos = ChunkSectionPos.from(eastPos, section);
            var saved = oracle.get(LightType.BLOCK).getLightSection(pos);
            projected.enqueueSectionData(LightType.BLOCK, pos, saved == null ? new ChunkNibbleArray() : saved.copy());
        }
        drain(projected);
        assertEquals(15, projected.get(LightType.BLOCK).getLightLevel(emitter), "the incoming fresh column already has its correct interior field");
        assertEquals(0, projected.get(LightType.BLOCK).getLightLevel(emitter.west(2)), "its restored neighbor is still genuinely dark");
        assertEquals(0, projected.get(LightType.BLOCK).getLightLevel(emitter.west(2)));

        var snapshot = CanonicalLighting.solve(eastPos, geometry, false);
        var context = generator.context(FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId("unbound:the_nether")));
        snapshot.projectTo(projected, context, east);
        drain(projected);
        assertTrue(projected.isLightingEnabled(ChunkSectionPos.from(eastPos, 3)), "production projection enables its fresh native column");
        assertEquals(15, projected.get(LightType.BLOCK).getLightLevel(emitter), "the projected emitter's own native light is correct");
        assertFalse(projected.hasUpdates(), "all native propagation and publication work has completed");
        geometry.forEach((key, source) -> assertArrayEquals(unchanged.get(key), blockStates(source), "lighting changed geometry in " + source.getPos()));

        int[] expected = new int[west.getHeight() * 256], actual = new int[expected.length];
        var at = new BlockPos.Mutable();
        int index = 0, illuminated = 0;
        for (int y = west.getBottomY(); y < west.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            at.set(west.getPos().getStartX() + x, y, west.getPos().getStartZ() + z);
            expected[index] = oracle.get(LightType.BLOCK).getLightLevel(at);
            actual[index] = projected.get(LightType.BLOCK).getLightLevel(at);
            if (expected[index] > 0) illuminated++;
            index++;
        }
        assertTrue(illuminated > 1000, "the native oracle must illuminate a complete incoming west field, actual=" + illuminated);
        assertArrayEquals(expected, actual, "a newly projected east emitter must propagate its complete native BLOCK field into the already-lit west column");
    }

    @Test void netherProjectionQueuesNoSkyDataAndKeepsCanonicalSkyCompact() throws Exception {
        var generator = DimensionGenerationProfileTest.generator("nether");
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> sources = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var source = chunk(biomes, x, z, 0, 256);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++)
                source.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            sources.put(source.getPos().toLong(), source);
        }
        sources.get(0L).setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var snapshot = CanonicalLighting.solve(new ChunkPos(0, 0), sources, generator.hasSkyLight());
        var skyField = CanonicalLighting.Snapshot.class.getDeclaredField("sky");
        skyField.setAccessible(true);
        @SuppressWarnings("unchecked") var sky = (Map<Integer, ChunkNibbleArray>) skyField.get(snapshot);
        assertFalse(sky.isEmpty(), "the complete canonical band still has defined zero SKY values");
        assertTrue(sky.values().stream().allMatch(ChunkNibbleArray::isArrayUninitialized), "absent native SKY never acquires backing byte arrays");
        ProtoChunk target = chunk(biomes, 0, 0, -2032, 4064);
        // Production projects actual geometry before light. A blank target would
        // deliberately ask reconciliation to preserve a source that does not exist.
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            target.setBlockState(new BlockPos(x, 0, z), Blocks.STONE.getDefaultState(), false);
        target.setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        class CountingLighting extends LightingProvider {
            int skyTasks, compactBlockTasks;
            CountingLighting() { super(new View(target), true, false); }
            @Override public void enqueueSectionData(LightType type, ChunkSectionPos section, ChunkNibbleArray data) {
                if (type == LightType.SKY) skyTasks++;
                else if (data != null && data.isArrayUninitialized()) compactBlockTasks++;
                super.enqueueSectionData(type, section, data);
            }
        }
        var lighting = new CountingLighting();
        var context = generator.context(FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId("unbound:the_nether")));
        snapshot.projectTo(lighting, context, target);
        drain(lighting);
        assertEquals(0, lighting.skyTasks, "a dimension without native SKY queues no discarded SKY work");
        assertTrue(lighting.compactBlockTasks > 0, "unlit extension BLOCK data remains compact");
        assertEquals(14, lighting.get(LightType.BLOCK).getLightLevel(new BlockPos(9, 8, 8)), "real canonical emitted light is preserved");
        for (int y : new int[]{-2031, 8, 2030}) {
            assertEquals(0, lighting.get(LightType.SKY).getLightLevel(new BlockPos(8, y, 8)));
            if (y != 8) assertEquals(0, lighting.get(LightType.BLOCK).getLightLevel(new BlockPos(8, y, 8)));
        }
    }

    @Test void uniformSnapshotsProjectIndependentInitializedLight() throws ReflectiveOperationException {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++)
            chunks.put(ChunkPos.toLong(x, z), chunk(biomes, x, z, -64, 384));
        var snapshot = CanonicalLighting.solve(new ChunkPos(0, 0), chunks);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        class Projection extends LightingProvider {
            final Map<Integer, ChunkNibbleArray> sky = new HashMap<>(), block = new HashMap<>();
            Projection(ProtoChunk target) {
                super(new View(target), true, true);
                target.refreshSurfaceY();
                var pending = snapshot.projectionTask(this, context, target);
                assertTrue(sky.isEmpty() && block.isEmpty() && !hasUpdates(),
                        "neither light engine may receive writes before the projection task");
                pending.run();
            }
            @Override public void enqueueSectionData(LightType type, ChunkSectionPos section, ChunkNibbleArray data) {
                (type == LightType.SKY ? sky : block).put(section.getSectionY(), data);
                super.enqueueSectionData(type, section, data);
            }
        }
        var first = new Projection(chunk(biomes, 0, 0, -64, 384));
        var second = new Projection(chunk(biomes, 0, 0, -64, 384));
        for (var type : new LightType[]{LightType.SKY, LightType.BLOCK}) {
            int expected = type == LightType.SKY ? 15 : 0;
            var field = CanonicalLighting.Snapshot.class.getDeclaredField(type == LightType.SKY ? "sky" : "block");
            field.setAccessible(true);
            @SuppressWarnings("unchecked") var rows = (Map<Integer, ChunkNibbleArray>) field.get(snapshot);
            assertEquals(26, rows.size());
            for (int section = -5; section <= 20; section++) {
                var a = (type == LightType.SKY ? first.sky : first.block).get(section);
                var b = (type == LightType.SKY ? second.sky : second.block).get(section);
                assertFalse(a.isArrayUninitialized());
                assertFalse(b.isArrayUninitialized());
                assertEquals(expected, a.get(3, 5, 7));
                a.set(3, 5, 7, 7);
                assertEquals(expected, b.get(3, 5, 7));
                assertEquals(expected, snapshot.light(type, 3, section * 16 + 5, 7));
            }
            assertEquals(26, rows.values().stream().filter(row -> row.isUninitialized(expected)).count(),
                    type + " private rows should remain compact after both projections");
        }
    }

    @Test void deepExtensionQueuesIndependentCompactInitializedSkyIncludingBothHalos() {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var target = chunk(biomes, -1, 2, -2032, 4064);
        target.refreshSurfaceY();
        var context = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.TEN.pow(30).negate()));
        assertTrue(CanonicalLighting.extensionOnly(context, target));
        class CapturingLighting extends LightingProvider {
            final java.util.List<ChunkNibbleArray> rows = new java.util.ArrayList<>();
            CapturingLighting() { super(new View(target), true, true); }
            @Override public void enqueueSectionData(LightType type, ChunkSectionPos section, ChunkNibbleArray data) {
                if (type == LightType.SKY) {
                    assertEquals(ChunkSectionPos.from(target.getPos(), getBottomY() + rows.size()), section);
                    rows.add(data);
                }
                super.enqueueSectionData(type, section, data);
            }
        }
        var lighting = new CapturingLighting();
        CanonicalLighting.prepareExtensions(lighting, context, target);
        assertEquals(256, lighting.rows.size());
        drain(lighting);
        var zero = new byte[ChunkNibbleArray.BYTES_LENGTH];
        for (var row : lighting.rows) {
            assertFalse(row.isUninitialized());
            assertFalse(row.isUninitialized(0));
            assertFalse(row.isArrayUninitialized());
            var packet = row.copy().asByteArray();
            assertArrayEquals(zero, packet);
            packet[0] = 1;
            assertEquals(0, row.get(0, 0, 0));
            assertTrue(assertInstanceOf(InitializedDarkSky.class, row).isCompactDark());
        }
        var payload = new LightData(target.getPos(), lighting, null, null);
        assertEquals(256, payload.getInitedSky().cardinality());
        assertTrue(payload.getUninitedSky().isEmpty());
        assertEquals(256, payload.getSkyNibbles().size());
        for (var bytes : payload.getSkyNibbles()) assertArrayEquals(zero, bytes);
        payload.getSkyNibbles().get(1)[0] = 1;
        assertEquals(0, lighting.get(LightType.SKY).getLightLevel(new BlockPos(-16, -2032, 32)));
        var edited = lighting.rows.get(1).copy();
        edited.set(15, 15, 15, 11);
        assertEquals(11, edited.get(15, 15, 15));
        assertEquals(0, lighting.rows.get(1).get(15, 15, 15));
        assertEquals(0, lighting.get(LightType.SKY).getLightLevel(new BlockPos(-1, -2017, 47)));
    }

    @Test void configuredDeepSkyStaysCompactThroughCanonicalSave() {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var target = chunk(biomes, -1, 2, -2032, 4064);
        var lighting = new LightingProvider(new View(target), true, true);
        var context = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.TEN.pow(30).negate()));
        var terrain = context.terrainWindow(target.getBottomY(), target.getTopY());
        assertTrue(CanonicalLighting.extensionOnly(context, target));
        assertFalse(terrain.skyIslands(target.getTopY() - 1));
        // Match the deep Overworld branch of CanonicalSkyDomain.configure before INITIALIZE_LIGHT.
        CanonicalSkyDomain.install(lighting, target, CanonicalSkyDomain.Domain.overworld(terrain.nativeBottom()));
        target.refreshSurfaceY();
        CanonicalLighting.prepareExtensions(lighting, context, target);
        drain(lighting);
        target.setLightOn(true);
        var saved = new NbtCompound();
        saved.putBoolean("isLightOn", true);
        GenerationLightSerialization.canonicalize(true, true, lighting, target, saved);
        var sections = saved.getList("sections", NbtElement.COMPOUND_TYPE);
        assertEquals(256, sections.size());
        var zero = new byte[ChunkNibbleArray.BYTES_LENGTH];
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.getCompound(i);
            int y = lighting.getBottomY() + i;
            assertEquals(y, section.getByte("Y"));
            assertTrue(GenerationLightSerialization.isUniformLightTag(section.get("SkyLight")));
            assertArrayEquals(zero, section.getByteArray("SkyLight"));
            var live = lighting.get(LightType.SKY).getLightSection(ChunkSectionPos.from(target.getPos(), y));
            assertTrue(assertInstanceOf(InitializedDarkSky.class, live).isCompactDark());
        }
    }

    @Test void extensionSkyRemainsDarkAcrossNativeLightTaskBatchBoundary() {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        ProtoChunk chunk = chunk(biomes, 0, 0, -64, 128);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            chunk.setBlockState(new BlockPos(x, 0, z), Blocks.STONE.getDefaultState(), false);
        chunk.refreshSurfaceY();
        var context = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.TEN.pow(30).negate()));
        // ServerLightingProvider.runTasks caps each PRE_UPDATE batch at 1000 tasks. Place the final
        // native column enable in its next batch, after the authoritative queued arrays publish.
        class NativeBatchBoundary extends LightingProvider {
            private ChunkPos enabledColumn;
            NativeBatchBoundary() { super(new View(chunk), true, true); }
            @Override public void setColumnEnabled(ChunkPos pos, boolean enabled) {
                assertTrue(enabled);
                enabledColumn = pos;
            }
            void nextBatch() {
                assertNotNull(enabledColumn, "the production path must queue the native enable");
                super.setColumnEnabled(enabledColumn, true);
            }
        }
        var lighting = new NativeBatchBoundary();
        CanonicalLighting.prepareExtensions(lighting, context, chunk);
        drain(lighting);
        assertEquals(0, lighting.get(LightType.SKY).getLightLevel(new BlockPos(8, 62, 8)));
        lighting.nextBatch();
        drain(lighting);
        for (int y : new int[]{-63, 8, 62}) for (int z : new int[]{1, 8, 14}) for (int x : new int[]{1, 8, 14}) {
            var pos = new BlockPos(x, y, z);
            assertEquals(0, lighting.get(LightType.SKY).getLightLevel(pos), "infinite extension SKY survives native column enabling at " + pos);
            assertEquals(0, lighting.get(LightType.BLOCK).getLightLevel(pos));
        }
    }

    @Test void completedNativePropagationMustPublishTheFinalNibbleArrays() throws Exception {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        ProtoChunk chunk = chunk(biomes, 0, 0, -64, 384);
        chunk.setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        // No sky provider can incidentally cause a second native pass that publishes block light.
        LightingProvider lighting = new LightingProvider(new View(chunk), true, false);
        lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), 0), false);
        while (lighting.hasUpdates()) lighting.doLightUpdates();
        lighting.propagateLight(chunk.getPos());
        assertTrue(lighting.hasUpdates(), "fixture must enqueue real native luminance propagation");
        var complete = CanonicalLighting.class.getDeclaredMethod("drain", LightingProvider.class);
        complete.setAccessible(true); complete.invoke(null, lighting);
        assertFalse(lighting.hasUpdates(), "native propagation queues must actually be empty");
        assertEquals(14, lighting.get(LightType.BLOCK).getLightLevel(new BlockPos(9, 8, 8)),
                "completed propagation must publish its final public light data before a snapshot reads it");
        assertEquals(14, lighting.get(LightType.BLOCK).getLightSection(ChunkSectionPos.from(chunk.getPos(), 0)).get(9, 8, 8));
    }

    @Test void realVanillaLightSolveSurvivesBothClipsIncludingLightSourcesOutsideTheVisibleWindow() {
        var sampling = new WorldgenSampling(0x71ca1);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            ProtoChunk chunk = chunk(biomes, x, z, -64, 384); chunks.put(chunk.getPos().toLong(), chunk);
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                chunk.setBlockState(new BlockPos(x * 16 + dx, -64, z * 16 + dz), Blocks.BEDROCK.getDefaultState(), false);
                chunk.setBlockState(new BlockPos(x * 16 + dx, 0, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
                chunk.setBlockState(new BlockPos(x * 16 + dx, 80, z * 16 + dz), Blocks.STONE.getDefaultState(), false);
            }
        }
        chunks.get(ChunkPos.toLong(-1, 0)).setBlockState(new BlockPos(-1, 0, 8), Blocks.AIR.getDefaultState(), false);
        chunks.get(ChunkPos.toLong(-1, 0)).setBlockState(new BlockPos(-1, 80, 8), Blocks.AIR.getDefaultState(), false);
        ProtoChunk center = chunks.get(0L);
        // Both excluded sources lie on an XZ face, so restored positive-edge reconciliation must select their visible light.
        center.setBlockState(new BlockPos(0, 15, 7), Blocks.GLOWSTONE.getDefaultState(), false);
        center.setBlockState(new BlockPos(15, -16, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var source = CanonicalLighting.solve(center.getPos(), chunks);
        var sourceProvider = CanonicalLighting.solveProvider(center.getPos(), chunks);
        assertEquals(14, source.light(LightType.SKY, 0, -17, 8), "lateral skylight from a real adjacent-chunk opening");
        assertEquals(14, source.light(LightType.BLOCK, 0, 16, 7), "light crosses the lower clip from its excluded source");
        assertEquals(14, source.light(LightType.BLOCK, 15, -17, 8), "light crosses the upper clip from its excluded source");
        for (int sector : new int[]{-1, 1}) for (boolean neighborFirst : new boolean[]{false, true}) for (boolean batch : new boolean[]{false, true}) {
            var context = sampling.logical.context(new FrameState(FrameState.zero(WorldgenSampling.SPACE).origin(), BigInteger.valueOf(sector)));
            ProtoChunk target = chunk(biomes, 0, 0, -2032, 4064);
            ProtoChunk west = chunk(biomes, -1, 0, -2032, 4064);
            Map<Long, ProtoChunk> visible = Map.of(target.getPos().toLong(), target, west.getPos().toLong(), west);
            int offset = sector * 2048, lo = Math.max(-64, target.getBottomY() + offset), hi = Math.min(320, target.getTopY() + offset);
            for (ProtoChunk physical : visible.values()) {
                ProtoChunk original = chunks.get(physical.getPos().toLong());
                for (int y = lo; y < hi; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int bx = physical.getPos().getStartX() + x;
                    physical.setBlockState(new BlockPos(bx, y - offset, z), original.getBlockState(new BlockPos(bx, y, z)), false);
                }
                physical.refreshSurfaceY();
            }
            LightingProvider projected = new LightingProvider(new View(visible), true, true);
            // Same native initialization as ServerLightingProvider:118-133, before the projection is applied.
            for (ProtoChunk physical : visible.values()) for (int i = 0; i < physical.getSectionArray().length; i++)
                if (!physical.getSectionArray()[i].isEmpty())
                    projected.setSectionStatus(ChunkSectionPos.from(physical.getPos(), physical.sectionIndexToCoord(i)), false);
            drain(projected);
            Runnable imports = () -> {
                if (neighborFirst) projectNeighbor(sourceProvider, projected, west, offset, context.frame());
                source.projectTo(projected, context, target);
                if (!neighborFirst) projectNeighbor(sourceProvider, projected, west, offset, context.frame());
                if (batch) GenerationLightBatch.flush(projected);
            };
            if (batch) GenerationLightBatch.scoped(projected, imports); else imports.run();
            drain(projected);
            var pos = new BlockPos.Mutable();
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1) {
                    int sourceY = sector < 0 ? -17 : 63;
                    BlockPos stale = new BlockPos(0, sourceY - offset, 8);
                    assertEquals(14, projected.get(LightType.SKY).getLightLevel(stale), "fixture requires actual incoming west skylight");
                    assertEquals(15, projected.get(LightType.SKY).getLightLevel(stale.west()), "ready neighbor supplies the actual source");
                    var section = ChunkSectionPos.from(stale);
                    var cached = projected.get(LightType.SKY).getLightSection(section).copy();
                    cached.set(0, Math.floorMod(stale.getY(), 16), 8, 2);
                    projected.enqueueSectionData(LightType.SKY, section, cached); drain(projected);
                    assertEquals(2, projected.get(LightType.SKY).getLightLevel(stale), "native cached data must really replace the old target level");
                    int selected = GenerationLightRestore.load(context, () -> GenerationLightRestore.reconcileEdgesOnLightThread(projected, target));
                    assertTrue(selected > 0, "the new native SKY brightening path must actually enqueue a boundary source");
                    drain(projected);
                }
                // Include both completed neighbors and the projected one-section halos, including
                // the excluded roof and both outside-cut glowstones, in either completion order.
                for (ProtoChunk physical : visible.values()) for (LightType type : LightType.values())
                    for (int y = lo - 16; y < hi + 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        int bx = physical.getPos().getStartX() + x;
                        pos.set(bx, y, z); int expected = sourceProvider.get(type).getLightLevel(pos);
                        pos.setY(y - offset);
                        assertEquals(expected, projected.get(type).getLightLevel(pos),
                                type + " source=" + bx + "," + y + "," + z + " frame=" + sector + " restored=" + (pass == 1) + " neighborFirst=" + neighborFirst);
                    }
                }
        }
    }

    @Test void freshBatchScopesRestoreNestingAbortFailuresAndKeepFullImportsImmediate() {
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var visits = new java.util.concurrent.atomic.AtomicInteger();
        var target = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 32), biomes, null) {
            @Override public void forEachBlockMatchingPredicate(java.util.function.Predicate<BlockState> predicate,
                    java.util.function.BiConsumer<BlockPos, BlockState> consumer) {
                visits.incrementAndGet(); super.forEachBlockMatchingPredicate(predicate, consumer);
            }
        };
        target.setBlockState(new BlockPos(8, 8, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        target.setStatus(ChunkStatus.INITIALIZE_LIGHT);
        var provider = new LightingProvider(new View(target), true, false);
        provider.setSectionStatus(ChunkSectionPos.from(target.getPos(), 0), false); drain(provider);
        var setup = new java.util.ArrayList<Integer>();
        GenerationLightBatch.scoped(provider, () -> {
            GenerationLightRestore.reconcileProjectedBlockLight(provider, target, () -> setup.add(1));
            assertEquals(java.util.List.of(1), setup, "source setup executes at its original PRE position");
            assertEquals(0, visits.get(), "the fresh scan waits for the native update barrier");
            GenerationLightBatch.scoped(provider, () -> {
                GenerationLightRestore.reconcileProjectedBlockLight(provider, target, () -> setup.add(2));
                GenerationLightBatch.flush(provider);
            });
            assertEquals(1, visits.get());
            GenerationLightBatch.flush(provider);
            assertEquals(2, visits.get(), "the nested invocation restores its caller's independent pending group");
            assertThrows(IllegalStateException.class, () -> GenerationLightBatch.scoped(provider, () -> {
                GenerationLightRestore.reconcileProjectedBlockLight(provider, target, () -> { });
                throw new IllegalStateException("native PRE failure");
            }));
            GenerationLightBatch.flush(provider);
            assertEquals(2, visits.get(), "failed PRE bounds cannot leak into the restored caller");
            GenerationLightRestore.reconcileProjectedBlockLight(provider, target, () -> { });
            target.setStatus(ChunkStatus.FULL);
            GenerationLightRestore.reconcileProjectedBlockLight(provider, target, () -> setup.add(3));
            assertEquals(4, visits.get(), "a mutable FULL import flushes the fresh group and repairs immediately");
        });
        GenerationLightBatch.flush(provider); assertEquals(4, visits.get(), "completed scopes retain no provider or pending work");
        drain(provider); assertEquals(15, provider.get(LightType.BLOCK).getLightLevel(new BlockPos(8, 8, 8)));
    }

    private static void projectNeighbor(LightingProvider source, LightingProvider target, ProtoChunk chunk, int offset, FrameState frame) {
        // The production cached-source import now binds its completed cutoff before native
        // checks. This independent oracle neighbor supplies the same native prerequisite.
        if (source.get(LightType.SKY) instanceof ChunkLightProvider<?, ?> engine) {
            var geometry = engine.getChunk(chunk.getPos().x, chunk.getPos().z);
            if (geometry != null) {
                if (geometry instanceof Chunk actual) dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.attach(chunk,
                        dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.fromPalettes(frame, chunk.getPos(), chunk.getBottomSectionCoord() - 1,
                                projectedGeometry(actual, chunk.getBottomSectionCoord() - 1 + offset / 16), chunk.getTopSectionCoord(),
                                projectedGeometry(actual, chunk.getTopSectionCoord() + offset / 16)));
                int[] floors = new int[256]; java.util.Arrays.fill(floors, Integer.MIN_VALUE);
                for (int cell = 0; cell < 256; cell++) {
                    int cutoff = geometry.getChunkSkyLight().get(cell & 15, cell >> 4);
                    if (cutoff != Integer.MIN_VALUE && Math.subtractExact(cutoff, offset) > chunk.getTopY())
                        floors[cell] = Math.min(Math.subtractExact(cutoff, offset), chunk.getTopY() + 33);
                }
                dev.kyoki.unbound.pager.mc.NativeSkyCutoff.replace(chunk, floors);
            }
        }
        int shift = offset / 16;
        for (int section = -4; section < 20; section++) {
            int physical = section - shift;
            if (physical >= chunk.getBottomSectionCoord() && physical < chunk.getTopSectionCoord())
                target.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), physical), false);
        }
        target.setColumnEnabled(chunk.getPos(), true);
        var pos = new BlockPos.Mutable();
        for (int section = source.getBottomY(); section < source.getTopY(); section++) {
            int physical = section - shift;
            if (physical < target.getBottomY() || physical >= target.getTopY()) continue;
            for (LightType type : LightType.values()) {
                var data = new ChunkNibbleArray();
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    pos.set(chunk.getPos().getStartX() + x, section * 16 + y, chunk.getPos().getStartZ() + z);
                    data.set(x, y, z, source.get(type).getLightLevel(pos));
                }
                target.enqueueSectionData(type, ChunkSectionPos.from(chunk.getPos(), physical), data);
            }
        }
        // A real neighboring Snapshot.projectTo always queues its own PRE_UPDATE repair after
        // importing its completed field. The standalone provider runs that callback immediately;
        // omitting it would leave the earlier target repair with no completed neighbor to refill it.
        GenerationLightRestore.reconcileProjectedBlockLight(target, chunk);
    }

    private static PalettedContainer<BlockState> projectedGeometry(Chunk source, int section) {
        if (section >= source.getBottomSectionCoord() && section < source.getTopSectionCoord())
            return source.getSection(source.sectionCoordToIndex(section)).getBlockStateContainer();
        return new PalettedContainer<BlockState>(net.minecraft.block.Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
    }

    private static ProtoChunk chunk(Registry<Biome> biomes, int x, int z, int bottom, int height) {
        var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height), biomes, null);
        chunk.setStatus(ChunkStatus.FEATURES); return chunk;
    }
    private static BlockState[] blockStates(ProtoChunk chunk) {
        var result = new BlockState[chunk.getHeight() * 256];
        var at = new BlockPos.Mutable(); int index = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            at.set(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z);
            result[index++] = chunk.getBlockState(at);
        }
        return result;
    }
    private static int[] blockLightValues(LightingProvider lighting, ProtoChunk chunk) {
        var result = new int[chunk.getHeight() * 256];
        var at = new BlockPos.Mutable(); int index = 0;
        for (int y = chunk.getBottomY(); y < chunk.getTopY(); y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            at.set(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z);
            result[index++] = lighting.get(LightType.BLOCK).getLightLevel(at);
        }
        return result;
    }
    private static void drain(LightingProvider provider) { while (provider.hasUpdates()) provider.doLightUpdates(); }

    private record View(Map<Long, ProtoChunk> chunks) implements ChunkProvider, BlockView {
        View(ProtoChunk chunk) { this(Map.of(chunk.getPos().toLong(), chunk)); }
        private ProtoChunk first() { return chunks.values().iterator().next(); }
        private ProtoChunk at(BlockPos pos) { return chunks.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4)); }
        @Override public LightSourceView getChunk(int x, int z) { return chunks.get(ChunkPos.toLong(x, z)); }
        @Override public BlockView getWorld() { return this; }
        @Override public int getBottomY() { return first().getBottomY(); }
        @Override public int getHeight() { return first().getHeight(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { var chunk = at(pos); return chunk == null ? null : chunk.getBlockEntity(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { var chunk = at(pos); return chunk == null ? Blocks.BEDROCK.getDefaultState() : chunk.getBlockState(pos); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }
}
