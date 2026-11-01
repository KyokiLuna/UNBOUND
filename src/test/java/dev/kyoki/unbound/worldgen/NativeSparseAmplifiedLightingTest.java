package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.HashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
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
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import org.junit.jupiter.api.Test;

/** Actual native sparse storage, source sweeps and serialization; no light arrays are imported. */
class NativeSparseAmplifiedLightingTest {
    @Test void emptyNativeSourceRowsRemainLitWhenDistantExtensionBodyRaisesTheColumnTop() {
        var normal = DimensionGenerationProfileTest.generator("overworld");
        var lookup = WorldgenSampling.registries();
        var generator = new LogicalChunkGenerator(normal.getBiomeSource(), lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.AMPLIFIED), normal.logicalDimension());
        generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), normal.worldSeed());
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var domain = CanonicalSkyDomain.Domain.amplified(-64, 320);
        var oldChunk = geometry(biomes, HeightLimitView.create(-768, 1536), true);
        var target = geometry(biomes, HeightLimitView.create(-768, 1536), true);
        var finite = geometry(biomes, HeightLimitView.create(-64, 384), false);
        var gap = target.getPos().getBlockPos(8, 304, 8);
        assertTrue(target.getSection(target.getSectionIndex(gap.getY())).isEmpty());
        assertTrue(CanonicalLighting.nativeCompleteBand(context, target), "known complete Amplified source with sealed floor is eligible");

        var old = solve(context, oldChunk, domain, false);
        var oracle = solve(context, finite, null, false);
        assertEquals(15, oracle.get(LightType.SKY).getLightLevel(gap), "finite native source has ordinary open sky above its floor");
        assertEquals(0, old.get(LightType.SKY).getLightLevel(gap),
                "native INITIALIZE's nonempty-only rows leave the AIR source gap dark below a high extension BODY");
        var actual = solve(context, target, domain, true);
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(gap), "production initializer exposes the native source AIR rows to its own solve");

        var nbt = new NbtCompound(); nbt.putBoolean("isLightOn", true);
        GenerationLightSerialization.canonicalize(true, true, actual, target, nbt);
        var serialized = new HashMap<Integer, NbtCompound>();
        for (NbtElement element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)element;
            assertNull(serialized.put((int)section.getByte("Y"), section));
        }
        var at = new BlockPos.Mutable();
        for (int sectionY = -5; sectionY < 21; sectionY++) {
            var saved = serialized.get(sectionY); assertNotNull(saved);
            for (LightType type : LightType.values()) {
                byte[] packed = saved.getByteArray(type == LightType.SKY ? "SkyLight" : "BlockLight");
                assertEquals(2048, packed.length);
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    at.set(target.getPos().getStartX() + x, sectionY * 16 + y, target.getPos().getStartZ() + z);
                    int expected = oracle.get(type).getLightLevel(at);
                    int level = actual.get(type).getLightLevel(at);
                    int index = y * 256 + z * 16 + x, stored = packed[index / 2] >> ((index & 1) * 4) & 15;
                    if (level != expected || stored != expected)
                        fail("source AIR/native halo differs at " + at + " " + type + ": expected=" + expected + ", actual=" + level + ", serialized=" + stored);
                }
            }
        }
        for (int y : new int[]{-768, -81, 336, 512, 767}) {
            var atOutside = target.getPos().getBlockPos(8, y, 8);
            assertEquals(0, actual.get(LightType.SKY).getLightLevel(atOutside), "extension SKY remains dark outside its accepted native domain");
            byte[] packed = serialized.get(Math.floorDiv(y, 16)).getByteArray("SkyLight");
            int index = Math.floorMod(y, 16) * 256 + 8 * 16 + 8;
            assertEquals(0, packed[index / 2] >> ((index & 1) * 4) & 15, "effective serialization keeps excluded SKY dark");
        }
        assertEquals(Blocks.STONE.getDefaultState(), target.getBlockState(target.getPos().getBlockPos(8, 512, 8)),
                "initialization never removes the high extension BODY to obtain native sky");
    }

    @Test void normalOpenSourceKeepsImplicitSkyAndOnlyNativeBlockEmissionHalos() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var target = geometry(biomes, HeightLimitView.create(-768, 1536), false);
        var emitter = target.getPos().getBlockPos(8, -33, 8);
        target.setBlockState(emitter, Blocks.GLOWSTONE.getDefaultState(), false);
        var actual = solve(context, target, CanonicalSkyDomain.Domain.overworld(-64), true);
        var gap = target.getPos().getBlockPos(8, 304, 8);
        var section = ChunkSectionPos.from(gap);
        assertNull(actual.get(LightType.SKY).getLightSection(section), "native Normal keeps genuinely sparse upper AIR storage");
        assertNull(actual.get(LightType.BLOCK).getLightSection(section), "unreachable source AIR needs no BLOCK data section");
        assertEquals(15, actual.get(LightType.SKY).getLightLevel(gap), "native implicit SKY remains fully bright");
        assertEquals(0, actual.get(LightType.BLOCK).getLightLevel(gap));
        assertEquals(14, actual.get(LightType.BLOCK).getLightLevel(emitter.east()));
        assertEquals(1, actual.get(LightType.BLOCK).getLightLevel(emitter.up(14)), "original nonempty-section halo carries the last reachable emission");
        assertEquals(0, actual.get(LightType.BLOCK).getLightLevel(emitter.up(15)));
        byte[] sky = GenerationLightSerialization.effectiveSection(actual.get(LightType.SKY), LightType.SKY, target.getPos(), 19);
        byte[] block = GenerationLightSerialization.effectiveSection(actual.get(LightType.BLOCK), LightType.BLOCK, target.getPos(), 19);
        for (byte value : sky) assertEquals((byte)0xff, value, "effective serialization retains implicit SKY15 without allocating live arrays");
        for (byte value : block) assertEquals(0, value, "effective serialization retains absent BLOCK0");
    }

    private static ProtoChunk geometry(Registry<Biome> biomes, HeightLimitView height, boolean upperBody) {
        var result = new ProtoChunk(new ChunkPos(-2, 3), UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            result.setBlockState(result.getPos().getBlockPos(x, -64, z), Blocks.DEEPSLATE.getDefaultState(), false);
        if (upperBody) result.setBlockState(result.getPos().getBlockPos(8, 512, 8), Blocks.STONE.getDefaultState(), false);
        result.setStatus(ChunkStatus.FEATURES);
        return result;
    }

    private static LightingProvider solve(GenerationContext context, ProtoChunk chunk, CanonicalSkyDomain.Domain domain, boolean initializeSource) {
        var provider = new LightingProvider(new Source(chunk), true, true);
        if (domain != null) CanonicalSkyDomain.install(provider, chunk, domain);
        chunk.refreshSurfaceY();
        // Same ordering as initializeLight: production HEAD queues its source rows,
        // original native PRE marks nonempty bodies, solve, then native POST disables.
        if (initializeSource) context.run(() -> CanonicalLighting.initializeCompleteBand(provider, chunk));
        for (int i = 0; i < chunk.countVerticalSections(); i++) if (!chunk.getSection(i).isEmpty())
            provider.setSectionStatus(ChunkSectionPos.from(chunk.getPos(), chunk.sectionIndexToCoord(i)), false);
        drain(provider);
        provider.setColumnEnabled(chunk.getPos(), false);
        // The unchanged native LIGHT PRE enables and propagates; POST marks complete.
        provider.propagateLight(chunk.getPos()); drain(provider);
        chunk.setLightOn(true);
        return provider;
    }

    private static void drain(LightingProvider provider) { while (provider.hasUpdates()) provider.doLightUpdates(); }

    private record Source(ProtoChunk chunk) implements ChunkProvider, BlockView {
        @Override public LightSourceView getChunk(int x, int z) { return chunk.getPos().x == x && chunk.getPos().z == z ? chunk : null; }
        @Override public BlockView getWorld() { return this; }
        @Override public int getBottomY() { return chunk.getBottomY(); }
        @Override public int getHeight() { return chunk.getHeight(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            return getChunk(pos.getX() >> 4, pos.getZ() >> 4) == null ? Blocks.BEDROCK.getDefaultState() : chunk.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }
}
