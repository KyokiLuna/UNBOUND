package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.pager.mc.CanonicalWindowLighting;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import dev.kyoki.unbound.spatial.Stratum;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.NativeSkyCutoff;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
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
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.world.chunk.light.LightingProvider;
import org.junit.jupiter.api.Test;

class CanonicalWindowLightingTest {
    @Test void completeNativeSkyAndExcludedEmittersMatchIndependentVanillaAtBothCuts() {
        var biomes = biomes();
        var work = chunks(biomes, -96, 448);
        for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int bx = chunk.getPos().getStartX() + x, bz = chunk.getPos().getStartZ() + z;
            for (int y : new int[]{-64, 0, 80}) chunk.setBlockState(new BlockPos(bx, y, bz), Blocks.STONE.getDefaultState(), false);
        }
        var west = work.get(ChunkPos.toLong(-1, 0));
        for (int y : new int[]{0, 80}) west.setBlockState(new BlockPos(-1, y, 8), Blocks.AIR.getDefaultState(), false);
        var center = work.get(0L);
        center.setBlockState(new BlockPos(0, 15, 7), Blocks.GLOWSTONE.getDefaultState(), false);
        center.setBlockState(new BlockPos(15, -16, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var complete = cropByBlocks(work, biomes, -64, 384);
        var oracle = nativeSolve(complete, true);
        var actual = CanonicalWindowLighting.solve(new ChunkPos(0, 0), work, biomes,
                Optional.of(new Stratum.PhysicalBand(-64, 320)),
                new VerticalTerrain.Window(VerticalTerrain.Profile.OVERWORLD, -64, 320), true);
        assertEquals(14, oracle.get(LightType.BLOCK).getLightLevel(new BlockPos(0, 16, 7)));
        assertEquals(14, oracle.get(LightType.BLOCK).getLightLevel(new BlockPos(15, -17, 8)));
        assertTrue(oracle.get(LightType.SKY).getLightLevel(new BlockPos(8, 16, 8)) < 15, "real roof above the upper clip must matter");
        var clipped = nativeSolve(cropByBlocks(work, biomes, 16, 16), true);
        assertEquals(15, clipped.get(LightType.SKY).getLightLevel(new BlockPos(8, 16, 8)), "naive clipped native SKY would incorrectly publish open sky");
        // Each visible sixteen-block window includes both of its serialized native light halos.
        var pos = new BlockPos.Mutable();
        for (int bottom : new int[]{-32, 16}) for (LightType type : LightType.values())
            for (int y = bottom - 16; y < bottom + 32; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(x, y, z);
                assertEquals(oracle.get(type).getLightLevel(pos), actual.light(type, pos), type + " cut=" + bottom + " at=" + pos);
            }
        assertPackedSections(oracle, actual, -3, 5);
    }

    @Test void excludedEditedEmitterStillReachesTheVisibleDarkLowerExtension() {
        var biomes = biomes(); var work = chunks(biomes, -32, 128);
        work.get(0L).setBlockState(new BlockPos(8, 32, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var oracle = nativeSolve(work, false);
        var actual = CanonicalWindowLighting.solve(new ChunkPos(0, 0), work, biomes, Optional.empty(),
                new VerticalTerrain.Window(VerticalTerrain.Profile.AMPLIFIED, 320, 704), true);
        var at = new BlockPos(8, 31, 8);
        assertEquals(14, oracle.get(LightType.BLOCK).getLightLevel(at));
        assertEquals(14, actual.light(LightType.BLOCK, at), "saved emitter outside the visible0..32 body influences its boundary");
        assertEquals(0, actual.light(LightType.SKY, at), "lower extension has no skylight");
        assertPackedSections(oracle, actual, -2, 6);
    }

    private static void assertPackedSections(LightingProvider oracle, CanonicalWindowLighting.Field actual, int bottom, int top) {
        var at = new BlockPos.Mutable();
        for (LightType type : LightType.values()) for (int section = bottom; section < top; section++) {
            var pos = ChunkSectionPos.from(0, section, 0);
            var values = new net.minecraft.world.chunk.ChunkNibbleArray(actual.section(type, pos));
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                assertEquals(oracle.get(type).getLightLevel(at.set(x, section * 16 + y, z)), values.get(x, y, z),
                        "packed native " + type + " section=" + section + " at=" + at);
            values.clear(7);
            assertEquals(oracle.get(type).getLightLevel(at.set(0, section * 16, 0)), actual.light(type, at), "serialized arrays have independent ownership");
        }
    }

    @Test void symbolicGlobalRoofMatchesNativeRoofOracleAndDeletionReopensSkyWithoutStaleFloors() {
        var biomes = biomes(); var work = chunks(biomes, -32, 128);
        var complete = chunks(biomes, -32, 176);
        for (var chunk : complete.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, 112, chunk.getPos().getStartZ() + z), Blocks.STONE.getDefaultState(), false);
        var oracle = nativeSolve(complete, true);
        var roofs = new LinkedHashMap<Long, ExactInteger[]>();
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        for (long key : work.keySet()) { var cells = new ExactInteger[256]; java.util.Arrays.fill(cells, huge); roofs.put(key, cells); }
        var profile = new VerticalTerrain.Window(VerticalTerrain.Profile.OVERWORLD, -128, -64);
        var frame = FrameState.zero(new SpaceId("unbound:overworld"));
        var shaded = CanonicalWindowLighting.solve(new ChunkPos(0, 0), work, biomes, Optional.empty(), profile, true, frame, roofs);
        var at = new BlockPos.Mutable();
        for (int y = -16; y < 80; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            at.set(x, y, z);
            assertEquals(oracle.get(LightType.SKY).getLightLevel(at), shaded.light(LightType.SKY, at), "global roof must match native closed-roof field at=" + at);
        }
        for (int floor : shaded.externalFloors(new ChunkPos(0, 0), 64)) assertTrue(floor > 64);
        assertEquals(0, shaded.upperGuard(new ChunkPos(0, 0), 64).get(8, 0, 8), "backed guard retains darkness above the serialized top halo");
        work.get(0L).refreshSurfaceY();
        assertTrue(work.get(0L).getChunkSkyLight().get(8, 8) > 96, "native refresh cannot erase an excluded roof floor");
        assertFalse(work.get(0L).getChunkSkyLight().isSkyLightAccessible(work.get(0L), 8, 32, 8));
        var reopened = CanonicalWindowLighting.solve(new ChunkPos(0, 0), work, biomes, Optional.empty(), profile, true, frame, Map.of());
        assertEquals(15, reopened.light(LightType.SKY, new BlockPos(8, 32, 8)), "deleting the global roof clears old supplied floors before a fresh solve");
        for (int floor : reopened.externalFloors(new ChunkPos(0, 0), 64)) assertEquals(Integer.MIN_VALUE, floor);
    }

    @Test void untouchedAmplifiedExtensionSaveCannotDarkenTheExistingNativeBubble() {
        assertNativeBubbleAndSkyGroup(VerticalTerrain.Profile.AMPLIFIED);
    }

    @Test void normalSkyGroupShadowsItsOwnTerrainWithoutDarkeningTheNativeBubble() {
        assertNativeBubbleAndSkyGroup(VerticalTerrain.Profile.NORMAL);
    }

    private static void assertNativeBubbleAndSkyGroup(VerticalTerrain.Profile profile) {
        var biomes = biomes(); var work = chunks(biomes, -96, 672);
        for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int bx = chunk.getPos().getStartX() + x, bz = chunk.getPos().getStartZ() + z;
            chunk.setBlockState(new BlockPos(bx, -64, bz), Blocks.STONE.getDefaultState(), false);
            chunk.setBlockState(new BlockPos(bx, 335, bz), Blocks.STONE.getDefaultState(), false);
        }
        var nativeSource = nativeSolve(cropByBlocks(work, biomes, -64, 384), true);
        var roofs = new LinkedHashMap<Long, ExactInteger[]>();
        for (long key : work.keySet()) { var cells = new ExactInteger[256]; java.util.Arrays.fill(cells, ExactInteger.of(336)); roofs.put(key, cells); }
        var field = CanonicalWindowLighting.solve(new ChunkPos(0, 0), work, biomes,
                Optional.of(new Stratum.PhysicalBand(-64, 320)), new VerticalTerrain.Window(profile, -64, 320), true,
                FrameState.zero(new SpaceId("unbound:overworld")), roofs);
        var at = new BlockPos.Mutable();
        for (int y = 0; y < 320; y += 7) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            at.set(x, y, z); assertEquals(nativeSource.get(LightType.SKY).getLightLevel(at), field.light(LightType.SKY, at));
        }
        assertEquals(15, field.light(LightType.SKY, new BlockPos(8, 340, 8)), "open atmosphere above the roof");
        assertEquals(0, field.light(LightType.SKY, new BlockPos(8, 330, 8)), "saved roof shades its own group");
        for (int floor : field.externalFloors(new ChunkPos(0, 0), 320)) assertEquals(Integer.MIN_VALUE, floor);
        for (int floor : field.externalFloors(new ChunkPos(0, 0), 336)) assertEquals(Integer.MIN_VALUE, floor);
    }

    @Test void amplifiedLiveOpacityEditsUseNativeSkyInsideTheBubbleAndKeepBothExtensionSeamsDark() {
        var biomes = biomes(); var work = chunks(biomes, -48, 144);
        for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, -16, chunk.getPos().getStartZ() + z), Blocks.STONE.getDefaultState(), false);
            chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, 64, chunk.getPos().getStartZ() + z), Blocks.STONE.getDefaultState(), false);
        }
        work.get(0L).setBlockState(new BlockPos(8, 80, 8), Blocks.GLOWSTONE.getDefaultState(), false);
        var nativeBand = cropByBlocks(work, biomes, -16, 48);
        var oracle = nativeSolve(nativeBand, true);
        readySource(nativeBand, oracle);
        var actual = domainSolve(work, CanonicalSkyDomain.Domain.amplified(-16, 32));
        assertEquals(-15, work.get(0L).getChunkSkyLight().get(8, 8), "the procedural upper roof is outside native source geometry");
        assertSourceSky(oracle, actual, -32, 48);
        var edit = new BlockPos(8, 16, 8);
        nativeEdit(work, actual, edit, Blocks.STONE.getDefaultState()); nativeEdit(nativeBand, oracle, edit, Blocks.STONE.getDefaultState());
        assertEquals(14, oracle.get(LightType.SKY).getLightLevel(edit.down()), "independent native opacity change casts a shadow");
        assertSourceSky(oracle, actual, -32, 48);
        nativeEdit(work, actual, edit, Blocks.AIR.getDefaultState()); nativeEdit(nativeBand, oracle, edit, Blocks.AIR.getDefaultState());
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(edit.down()), "native deletion restores direct SKY without a full solve");
        assertSourceSky(oracle, actual, -32, 48);
        var floor = new BlockPos(8, -16, 8);
        nativeEdit(work, actual, floor, Blocks.AIR.getDefaultState()); nativeEdit(nativeBand, oracle, floor, Blocks.AIR.getDefaultState());
        assertEquals(Integer.MIN_VALUE, work.get(0L).getChunkSkyLight().get(8, 8), "removing the last source blocker uses native's no-cutoff sentinel");
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(floor.down()), "the upward source sweep must enter the active halo from below its lower boundary");
        assertSourceSky(oracle, actual, -32, 48);
        nativeEdit(work, actual, floor, Blocks.STONE.getDefaultState()); nativeEdit(nativeBand, oracle, floor, Blocks.STONE.getDefaultState());
        assertSourceSky(oracle, actual, -32, 48);
        // D26 source halos use AIR geometry, even where physical extension terrain can be edited.
        nativeEdit(work, actual, new BlockPos(8, 47, 8), Blocks.STONE.getDefaultState());
        nativeEdit(work, actual, new BlockPos(8, 48, 8), Blocks.STONE.getDefaultState());
        actual.propagateLight(new ChunkPos(0, 0)); actual.setColumnEnabled(new ChunkPos(0, 0), true); publish(actual);
        assertSourceSky(oracle, actual, -32, 48);
        for (int y : new int[]{-48, -33, 48, 63, 79, 95, 112}) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            assertEquals(0, actual.get(LightType.SKY).getLightLevel(new BlockPos(x, y, z)), "dark extension and sparse fallback at=" + x + "," + y + "," + z);
        var raw = actual.get(LightType.SKY).getLightSection(ChunkSectionPos.from(0, 3, 0));
        assertNotNull(raw);
        for (int y = 0; y < 16; y++) assertEquals(0, raw.get(8, y, 8), "native direct-source writes and propagation cannot seed the dark side of the seam");
        assertEquals(14, actual.get(LightType.BLOCK).getLightLevel(new BlockPos(8, 79, 8)), "SKY policy leaves extension BLOCK emitters native");
    }

    @Test void defaultUpperVoidRoofAndDeletionKeepNativeOpacityBehaviorAboveTheOriginalBand() {
        var biomes = biomes(); var work = chunks(biomes, -48, 144);
        for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int bx = chunk.getPos().getStartX() + x, bz = chunk.getPos().getStartZ() + z;
            chunk.setBlockState(new BlockPos(bx, -16, bz), Blocks.STONE.getDefaultState(), false);
            chunk.setBlockState(new BlockPos(bx, 64, bz), Blocks.STONE.getDefaultState(), false);
        }
        var ordinary = cropByBlocks(work, biomes, -16, 112);
        var oracle = nativeSolve(ordinary, true);
        var actual = domainSolve(work, CanonicalSkyDomain.Domain.overworld(-16));
        assertEquals(65, work.get(0L).getChunkSkyLight().get(8, 8), "default upper-void player roofs remain source geometry");
        assertSourceSky(oracle, actual, -16, 96);
        var roof = new BlockPos(8, 64, 8);
        nativeEdit(work, actual, roof, Blocks.AIR.getDefaultState()); nativeEdit(ordinary, oracle, roof, Blocks.AIR.getDefaultState());
        assertEquals(15, oracle.get(LightType.SKY).getLightLevel(new BlockPos(8, 32, 8)));
        assertSourceSky(oracle, actual, -16, 96);
        nativeEdit(work, actual, roof, Blocks.STONE.getDefaultState()); nativeEdit(ordinary, oracle, roof, Blocks.STONE.getDefaultState());
        assertSourceSky(oracle, actual, -16, 96);
        assertEquals(0, actual.get(LightType.SKY).getLightLevel(new BlockPos(8, -40, 8)), "default underground extension still has no sky source");
    }

    @Test void importedSkyReconcilesBothUnsavedNeighborClosureAndOpeningThroughNativeQueues() {
        var biomes = biomes(); var closed = chunks(biomes, -16, 112);
        for (var chunk : closed.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            for (int y : new int[]{0, 32}) chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z), Blocks.STONE.getDefaultState(), false);
        var opened = cropByBlocks(closed, biomes, -16, 112);
        opened.get(ChunkPos.toLong(-1, 0)).setBlockState(new BlockPos(-1, 32, 8), Blocks.AIR.getDefaultState(), false);
        var oldClosed = nativeSolve(cropByBlocks(closed, biomes, 0, 64), true);
        var oldOpened = nativeSolve(cropByBlocks(opened, biomes, 0, 64), true);
        var at = new BlockPos(0, 16, 8);
        assertEquals(0, oldClosed.get(LightType.SKY).getLightLevel(at));
        assertEquals(14, oldOpened.get(LightType.SKY).getLightLevel(at));
        for (boolean opening : new boolean[]{false, true}) for (boolean fresh : new boolean[]{false, true}) {
            var actualGeometry = cropByBlocks(opening ? opened : closed, biomes, -16, 112);
            var actual = domainSolve(actualGeometry, CanonicalSkyDomain.Domain.amplified(0, 64));
            LightingProvider stale = opening ? oldClosed : oldOpened, expected = opening ? oldOpened : oldClosed;
            for (int y = -1; y <= 4; y++) {
                var section = ChunkSectionPos.from(0, y, 0); var data = stale.get(LightType.SKY).getLightSection(section);
                if (data == null) {
                    data = new net.minecraft.world.chunk.ChunkNibbleArray(); var position = new BlockPos.Mutable();
                    for (int dy = 0; dy < 16; dy++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                        data.set(x, dy, z, stale.get(LightType.SKY).getLightLevel(position.set(x, y * 16 + dy, z)));
                }
                actual.enqueueSectionData(LightType.SKY, section, data.copy());
            }
            // A fresh target imports its old private chart while its real neighbor is already edited.
            // These imports intentionally remain queued until the production reconciliation callback.
            if (fresh) GenerationLightRestore.reconcileProjectedBlockLight(actual, actualGeometry.get(0L));
            else GenerationLightRestore.reconcileEdgesOnLightThread(actual, actualGeometry.get(0L));
            publish(actual);
            assertSourceSky(expected, actual, -16, 80);
            assertEquals(opening ? 14 : 0, actual.get(LightType.SKY).getLightLevel(at), "native SKY must repair both directions beside an unsaved neighbor");
        }
    }

    @Test void extensionOnlyZeroImportsRetainNativeBlockLightFromAnAlreadyLoadedEmitter() {
        var biomes = biomes(); var geometry = chunks(biomes, 0, 32);
        geometry.get(ChunkPos.toLong(-1, 0)).setBlockState(new BlockPos(-1, 16, 8), Blocks.SHROOMLIGHT.getDefaultState(), false);
        var lighting = nativeSolve(geometry, false); var target = geometry.get(0L); var edge = new BlockPos(0, 16, 8);
        assertEquals(14, lighting.get(LightType.BLOCK).getLightLevel(edge));
        var sampling = new WorldgenSampling(1234);
        var frame = FrameState.zero(WorldgenSampling.SPACE).movedPages(-8);
        var context = sampling.logical.context(frame);
        assertTrue(CanonicalLighting.extensionOnly(context, target));
        CanonicalLighting.prepareExtensions(lighting, context, target); publish(lighting);
        assertEquals(0, lighting.get(LightType.BLOCK).getLightLevel(edge), "the fresh extension import really overwrites the old boundary field");
        GenerationLightRestore.reconcileProjectedBlockLight(lighting, target); publish(lighting);
        assertEquals(14, lighting.get(LightType.BLOCK).getLightLevel(edge), "the extension-only caller must run the existing generic native repair");
        assertEquals(15, lighting.get(LightType.BLOCK).getLightLevel(edge.west()));
    }

    @Test void independentAtmospheresStayDarkAboveALitGroupAfterSkyChecks() {
        for (int floor : new int[] {320, -192}) {
            var work = chunks(biomes(), floor - 256, 512);
            for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, floor + 32,
                        chunk.getPos().getStartZ() + z), Blocks.STONE.getDefaultState(), false);
            var actual = domainSolve(work, CanonicalSkyDomain.Domain.skyIslands(floor - 256, floor - 256));
            var sky = actual.get(LightType.SKY);
            var edge = new BlockPos(0, floor, 8);
            assertEquals(15, sky.getLightLevel(edge.down()));
            assertEquals(0, sky.getLightLevel(edge));
            // A native decrease can ask the direct source below to refill this row.
            actual.checkBlock(edge);
            publish(actual);
            assertEquals(0, sky.getLightLevel(edge), "a sky check crossed the group floor at " + floor);
            assertEquals(15, sky.getLightLevel(edge.down()));
            var roof = edge.up(32);
            nativeEdit(work, actual, roof, Blocks.AIR.getDefaultState());
            assertEquals(15, sky.getLightLevel(edge));
            nativeEdit(work, actual, roof, Blocks.STONE.getDefaultState());
            for (int y = 0; y < 16; y++) assertEquals(0, sky.getLightLevel(edge.up(y)));
            assertEquals(15, sky.getLightLevel(edge.down()));
        }
    }

    @Test void logicalIslandGroupsHaveDaylightAndRespectNativeRoofEdits() {
        var work = chunks(biomes(), 64, 512);
        for (var chunk : work.values()) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            chunk.setBlockState(new BlockPos(chunk.getPos().getStartX() + x, 463, chunk.getPos().getStartZ() + z),
                    Blocks.STONE.getDefaultState(), false);
        }
        var actual = domainSolve(work, CanonicalSkyDomain.Domain.skyIslands(64, 64));
        var roof = new BlockPos(8, 463, 8);
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(roof.up()));
        assertEquals(0, actual.get(LightType.SKY).getLightLevel(roof.down()));
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(new BlockPos(8, 245, 8)));
        nativeEdit(work, actual, roof, Blocks.AIR.getDefaultState());
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(roof.down()));
        nativeEdit(work, actual, roof, Blocks.STONE.getDefaultState());
        assertEquals(0, actual.get(LightType.SKY).getLightLevel(roof.down()));
    }

    @Test void aRoofBeyondTheWindowShadesItsOwnLogicalGroup() {
        var work = chunks(biomes(), 64, 384);
        for (var chunk : work.values()) {
            int[] roof = new int[256];
            java.util.Arrays.fill(roof, 464);
            ((dev.kyoki.unbound.pager.mc.SkyIslandLight.Tracked)chunk.getChunkSkyLight()).unbound$excludedIslandRoof(roof);
        }
        var actual = domainSolve(work, CanonicalSkyDomain.Domain.skyIslands(64, 64));
        assertEquals(0, actual.get(LightType.SKY).getLightLevel(new BlockPos(8, 430, 8)));
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(new BlockPos(8, 285, 8)));
    }

    @Test void emptyIslandSkyGroupsReadEachSectionOnceAndKeepExcludedRoofs() {
        var chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA,
                HeightLimitView.create(64, 384), biomes(), null) {
            int sectionReads;
            @Override public net.minecraft.world.chunk.ChunkSection getSection(int yIndex) {
                sectionReads++;
                return super.getSection(yIndex);
            }
        };
        var sky = chunk.getChunkSkyLight();
        var domain = CanonicalSkyDomain.Domain.skyIslands(64, 64);
        CanonicalSkyDomain.install(new LightingProvider(new View(Map.of(0L, chunk)), true, true), chunk, domain);
        int[] outside = new int[256];
        java.util.Arrays.fill(outside, Integer.MIN_VALUE);
        outside[8 + 8 * 16] = 464;
        ((SkyIslandLight.Tracked)sky).unbound$excludedIslandRoof(outside);
        chunk.sectionReads = 0;
        chunk.refreshSurfaceY();
        assertEquals(chunk.countVerticalSections(), chunk.sectionReads, "empty section checks are shared by the whole group");
        assertEquals(64, SkyIslandLight.floor(sky, domain, 8, 64, 8, Integer.MIN_VALUE));
        assertEquals(320, SkyIslandLight.floor(sky, domain, 7, 430, 7, Integer.MIN_VALUE));
        assertEquals(464, SkyIslandLight.floor(sky, domain, 8, 430, 8, Integer.MIN_VALUE));

        var edit = new BlockPos(7, 400, 7);
        chunk.setBlockState(edit, Blocks.STONE.getDefaultState(), false);
        assertTrue(sky.isSkyLightAccessible(chunk, 7, 400, 7), "edited geometry invalidates that column's floor");
        assertEquals(401, SkyIslandLight.floor(sky, domain, 7, 430, 7, Integer.MIN_VALUE));
        assertEquals(464, SkyIslandLight.floor(sky, domain, 8, 430, 8, Integer.MIN_VALUE));
    }

    private static LightingProvider domainSolve(Map<Long, ProtoChunk> chunks, CanonicalSkyDomain.Domain domain) {
        var lighting = new LightingProvider(new View(chunks), true, true);
        for (var chunk : chunks.values()) {
            CanonicalSkyDomain.install(lighting, chunk, domain); chunk.refreshSurfaceY();
            for (int y = chunk.getBottomSectionCoord(); y < chunk.getTopSectionCoord(); y++)
                lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), y), false);
        }
        publish(lighting);
        for (var chunk : chunks.values()) lighting.propagateLight(chunk.getPos());
        publish(lighting); return lighting;
    }
    /** Public projection retains every source body row, including AIR with incoming boundary light. */
    private static void readySource(Map<Long, ProtoChunk> chunks, LightingProvider lighting) {
        for (var chunk : chunks.values()) for (int y = chunk.getBottomSectionCoord(); y < chunk.getTopSectionCoord(); y++)
            lighting.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), y), false);
        publish(lighting);
    }
    private static void nativeEdit(Map<Long, ProtoChunk> chunks, LightingProvider lighting, BlockPos position, BlockState state) {
        var chunk = chunks.get(ChunkPos.toLong(position.getX() >> 4, position.getZ() >> 4));
        var section = chunk.getSection(chunk.getSectionIndex(position.getY())); boolean empty = section.isEmpty();
        chunk.setBlockState(position, state, false);
        if (empty != section.isEmpty()) lighting.setSectionStatus(ChunkSectionPos.from(position), section.isEmpty());
        // The actual WorldChunk.setBlockState path calls these two native operations in this order.
        chunk.getChunkSkyLight().isSkyLightAccessible(chunk, position.getX() & 15, position.getY(), position.getZ() & 15);
        lighting.checkBlock(position); publish(lighting);
    }
    private static void publish(LightingProvider lighting) { lighting.doLightUpdates(); while (lighting.hasUpdates()) lighting.doLightUpdates(); }
    private static void assertSourceSky(LightingProvider expected, LightingProvider actual, int bottom, int top) {
        var position = new BlockPos.Mutable();
        for (int y = bottom; y < top; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            position.set(x, y, z);
            assertEquals(expected.get(LightType.SKY).getLightLevel(position), actual.get(LightType.SKY).getLightLevel(position), "native source SKY at=" + position);
        }
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return biomes;
    }
    private static Map<Long, ProtoChunk> chunks(Registry<Biome> biomes, int bottom, int height) {
        var result = new LinkedHashMap<Long, ProtoChunk>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var chunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(bottom, height), biomes, null);
            chunk.setStatus(ChunkStatus.FEATURES);
            result.put(chunk.getPos().toLong(), chunk);
        }
        return result;
    }
    private static Map<Long, ProtoChunk> cropByBlocks(Map<Long, ProtoChunk> source, Registry<Biome> biomes, int bottom, int height) {
        var result = chunks(biomes, bottom, height); var pos = new BlockPos.Mutable();
        for (var chunk : result.values()) for (int y = bottom; y < bottom + height; y++)
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                pos.set(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z);
                chunk.setBlockState(pos, source.get(chunk.getPos().toLong()).getBlockState(pos), false);
            }
        return result;
    }
    private static LightingProvider nativeSolve(Map<Long, ProtoChunk> chunks, boolean sky) {
        var provider = new LightingProvider(new View(chunks), true, sky);
        for (var chunk : chunks.values()) {
            chunk.refreshSurfaceY();
            for (int index = 0; index < chunk.countVerticalSections(); index++) if (!chunk.getSection(index).isEmpty())
                provider.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(index)), false);
        }
        while (provider.hasUpdates()) provider.doLightUpdates();
        for (var chunk : chunks.values()) provider.propagateLight(chunk.getPos());
        while (provider.hasUpdates()) provider.doLightUpdates();
        return provider;
    }
    private static final class View implements ChunkProvider {
        private final Map<Long, ProtoChunk> chunks;
        private final BlockView world;
        View(Map<Long, ProtoChunk> chunks) {
            this.chunks = chunks; var middle = chunks.get(0L);
            world = new BlockView() {
                @Override public int getBottomY() { return middle.getBottomY(); }
                @Override public int getHeight() { return middle.getHeight(); }
                @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
                @Override public BlockState getBlockState(BlockPos pos) {
                    var chunk = chunks.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4));
                    return chunk == null ? Blocks.BEDROCK.getDefaultState() : chunk.getBlockState(pos);
                }
                @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            };
        }
        @Override public LightSourceView getChunk(int x, int z) { return chunks.get(ChunkPos.toLong(x, z)); }
        @Override public BlockView getWorld() { return world; }
    }
}
