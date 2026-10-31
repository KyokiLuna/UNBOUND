package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class CanonicalSkyBoundaryTest {
    @Test void preparedPaletteTravelsWithItsChunkAndIsImmutableAfterNativePaletteMutation() {
        var source = chunk(); var target = chunk();
        source.setBlockState(new BlockPos(35, 0, -44), Blocks.STONE.getDefaultState(), false);
        var proof = CanonicalSkyBoundary.fromSection(FrameState.zero(new SpaceId("unbound:overworld")), source.getPos(), 16, source.getSection(0));
        CanonicalSkyBoundary.attach(source, proof); CanonicalSkyBoundary.transfer(source, target);
        var before = proof.blocks();
        source.setBlockState(new BlockPos(35, 0, -44), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
        assertEquals(before, CanonicalSkyBoundary.attached(target).blocks());
        var changed = proof.blocks(); changed.getList("palette", NbtElement.COMPOUND_TYPE).getCompound(0).putString("Name", "minecraft:changed");
        assertEquals(before, proof.blocks(), "callers cannot mutate the cached serialized proof");
        var encoded = CanonicalSkyBoundary.encode(16, before); encoded.getCompound("block_states").putString("changed", "yes");
        assertEquals(before, proof.blocks());
    }

    @Test void symbolicOwnerAcceptsExactHorizontalTranslationAndRejectsAStaleVerticalPage() {
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100)); var pos = new ChunkPos(2, -3);
        var frame = new FrameState(new SimulationOrigin(new SpaceId("unbound:overworld"), huge, huge.negate()), huge, 7);
        var proof = CanonicalSkyBoundary.fromSection(frame, pos, 48, chunk().getSection(0));
        assertTrue(proof.matches(frame, pos, 48));
        assertFalse(proof.matches(frame.movedPages(1), pos, 48));
        var shifted = frame.moved(ExactInteger.ONE, ExactInteger.ZERO, ExactInteger.ZERO);
        assertTrue(proof.matches(shifted, new ChunkPos(pos.x - FrameConstants.SECTOR_CHUNKS, pos.z), 48));
        assertFalse(proof.matches(shifted, pos, 48));
    }

    private static ProtoChunk chunk() {
        var lookup = WorldgenSampling.registries();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return new ProtoChunk(new ChunkPos(2, -3), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), biomes, null);
    }
}
