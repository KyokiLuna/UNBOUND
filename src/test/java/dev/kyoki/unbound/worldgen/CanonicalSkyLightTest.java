package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanonicalSkyLightTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void cachedProofReopensWithExactSymbolicOwnerAndImmutableRevisionWitnesses() throws Exception {
        var values = new PagedValueStore(directory); var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var frame = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var position = new ChunkPos(2, -3); int[] floors = floors(); floors[17] = 801;
        byte[] guard = new byte[2048]; guard[123] = 47;
        var witnesses = new NbtCompound(); UUID body = UUID.randomUUID(), sky = UUID.randomUUID(), geometry = UUID.randomUUID();
        witnesses.putUuid("body", body); witnesses.putUuid("sky", sky); witnesses.putUuid("geometry", geometry);
        var proof = CanonicalSkyLight.create(values, frame, position, -48, 48, floors, guard, witnesses);
        floors[17] = 769; guard[123] = 0; witnesses.putUuid("sky", UUID.randomUUID());
        var serialized = proof.nbt(); var restored = CanonicalSkyLight.decode(new PagedValueStore(directory), serialized);
        serialized.getIntArray("floors")[17] = 769; serialized.getCompound("witnesses").putUuid("body", UUID.randomUUID());
        assertEquals(801, restored.floors()[17]); assertEquals(47, restored.guard()[123]);
        assertEquals(body, restored.witnesses().getUuid("body")); assertEquals(sky, restored.witnesses().getUuid("sky"));
        assertEquals(geometry, restored.witnesses().getUuid("geometry"));
        restored.floors()[17] = 769; restored.guard()[123] = 0; restored.witnesses().putUuid("sky", UUID.randomUUID());
        assertEquals(801, restored.floors()[17]); assertEquals(sky, restored.witnesses().getUuid("sky"));
        assertTrue(restored.matches(frame, position, -48, 48));
        assertTrue(restored.matches(frame.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO),
                new ChunkPos(position.x - FrameConstants.SECTOR_CHUNKS, position.z), -48, 48));
        assertFalse(restored.matches(frame.movedPages(1), position, -48, 48));
        assertFalse(restored.matches(frame, position, -47, 49));
        assertFalse(restored.matches(FrameState.zero(new SpaceId("unbound:the_nether")), position, -48, 48));
    }

    @Test void uncertainFloorsTruncatedGuardAndMissingWitnessesCannotBecomeAuthority() throws Exception {
        var values = new PagedValueStore(directory); var frame = FrameState.zero(SPACE); var position = new ChunkPos(0, 0);
        int[] internal = floors(); internal[0] = 64;
        assertThrows(IllegalArgumentException.class, () -> CanonicalSkyLight.create(values, frame, position, 0, 4, internal, new byte[2048], new NbtCompound()));
        internal[0] = 98;
        assertThrows(IllegalArgumentException.class, () -> CanonicalSkyLight.create(values, frame, position, 0, 4, internal, new byte[2048], new NbtCompound()));
        var proof = CanonicalSkyLight.create(values, frame, position, 0, 4, floors(), new byte[2048], new NbtCompound());
        var data = proof.nbt(); data.remove("witnesses");
        assertThrows(java.io.IOException.class, () -> CanonicalSkyLight.decode(values, data));
        var truncated = proof.nbt(); truncated.putByteArray("guard", new byte[2047]);
        assertThrows(java.io.IOException.class, () -> CanonicalSkyLight.decode(values, truncated));
    }

    @Test void existingNativeChunkTransferKeepsTheSameImmutableAuthority() throws Exception {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var source = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 64), biomes, null);
        var retained = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 64), biomes, null);
        int[] floors = floors(); floors[0] = 97;
        var proof = CanonicalSkyLight.create(new PagedValueStore(directory), FrameState.zero(SPACE), source.getPos(), 0, 4, floors, new byte[2048], new NbtCompound());
        CanonicalSkyLight.attach(source, proof); CanonicalSkyLight.transfer(source, retained);
        assertSame(proof, CanonicalSkyLight.attached(retained)); assertSame(proof, CanonicalSkyLight.attached(source));
        assertEquals(97, CanonicalSkyLight.attached(retained).floors()[0]);
    }

    @Test void freshBaselineOwnsOnlyRealSectionsAndUsesPreparedUpperFaceInsteadOfOutOfHeightAir() throws Exception {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var position = new ChunkPos(0, 0); var frame = FrameState.zero(SPACE);
        var chunk = new ProtoChunk(position, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 64), biomes, null);
        var upper = new ProtoChunk(position, UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(64, 16), biomes, null);
        chunk.setBlockState(new BlockPos(0, 48, 0), Blocks.STONE.getDefaultState(), false);
        upper.setBlockState(new BlockPos(3, 64, 4), Blocks.STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM), false);
        CanonicalSkyBoundary.attach(chunk, CanonicalSkyBoundary.fromSection(frame, position, 4, upper.getSection(0)));
        NbtCompound baseline = CanonicalSkyLight.captureFreshBaseline(chunk, frame);
        var sections = baseline.getList("sections", NbtElement.COMPOUND_TYPE);
        assertEquals(4, sections.size(), "own real sections only, without duplicated neighbors or halos");
        assertEquals(3, sections.getCompound(3).getInt("Y"));
        assertEquals(16, sections.getCompound(3).getByteArray("sky_summary")[3 + 4 * 16], "prepared upper slab's actual DOWN face closes the top interface");
        NbtCompound palette = sections.getCompound(3).getCompound("block_states").copy();
        chunk.setBlockState(new BlockPos(0, 48, 0), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertEquals(palette, sections.getCompound(3).getCompound("block_states"), "later gameplay cannot mutate the captured fresh baseline");
        assertThrows(java.io.IOException.class, () -> CanonicalSkyLight.captureFreshBaseline(chunk, frame.movedPages(1)));
    }

    private static int[] floors() { int[] values = new int[256]; Arrays.fill(values, Integer.MIN_VALUE); return values; }
}
