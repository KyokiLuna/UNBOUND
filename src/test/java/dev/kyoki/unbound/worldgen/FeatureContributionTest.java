package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.LinkedHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.TickPriority;
import org.junit.jupiter.api.Test;

class FeatureContributionTest {
    @Test void recordedOwnerWritesNeedNoFullBeforeOrAfterBlockWalk() {
        var before = chunk(); var after = chunk();
        var restored = new BlockPos(1, 4, 1); var ore = new BlockPos(2, 4, 1);
        before.setBlockState(restored, Blocks.STONE.getDefaultState(), false);
        after.setBlockState(restored, Blocks.STONE.getDefaultState(), false);
        after.setBlockState(ore, Blocks.IRON_ORE.getDefaultState(), false);
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        intent.put(restored, Blocks.STONE.getDefaultState()); intent.put(ore, Blocks.IRON_ORE.getDefaultState());
        var first = (CountingSection)before.getSection(0); var second = (CountingSection)after.getSection(0);
        first.reads = 0; second.reads = 0;
        var contribution = FeatureIsolation.Contribution.between(before, after, intent);
        assertEquals(2, contribution.blocks().size());
        assertEquals(restored, contribution.blocks().get(0).pos());
        assertEquals(ore, contribution.blocks().get(1).pos());
        assertEquals(0, first.reads + second.reads, "recorded writes already contain the ordered final block intent");
    }

    @Test void completedEntityChangesOwnTheirNbtAfterTheMutableFeatureRegionIsReleased() {
        var before = chunk(); var after = chunk();
        var entity = new NbtCompound(); entity.putString("id", "minecraft:pig"); entity.putString("fixture", "captured");
        after.addEntity(entity);
        var contribution = FeatureIsolation.Contribution.between(before, after, java.util.Map.of());
        entity.putString("fixture", "changed after capture");
        var target = chunk(); contribution.apply(null, target);
        assertEquals("captured", target.getEntities().get(0).getString("fixture"));
    }

    @Test void metadataBaselineAndCompletedChangesOwnBlockEntitiesQueuesAndEntityNbt() {
        var before = chunk(); var after = chunk();
        var unchanged = new BlockPos(3, 4, 1); var removed = new BlockPos(4, 4, 1); var added = new BlockPos(5, 4, 1);
        before.setBlockState(unchanged, Blocks.CHEST.getDefaultState(), false);
        before.setBlockState(removed, Blocks.FURNACE.getDefaultState(), false);
        after.setBlockState(unchanged, Blocks.CHEST.getDefaultState(), false);
        after.setBlockState(added, Blocks.CHEST.getDefaultState(), false);
        var originalNbt = blockEntity(unchanged, "old");
        before.addPendingBlockEntityNbt(originalNbt);
        before.addPendingBlockEntityNbt(blockEntity(removed, "remove"));
        after.addPendingBlockEntityNbt(originalNbt.copy());
        var newNbt = blockEntity(added, "new"); after.addPendingBlockEntityNbt(newNbt);
        var originalEntity = new NbtCompound(); originalEntity.putString("id", "minecraft:pig"); originalEntity.putString("fixture", "old");
        before.addEntity(originalEntity); after.addEntity(originalEntity.copy());
        var newEntity = originalEntity.copy(); newEntity.putString("fixture", "new"); after.addEntity(newEntity);
        before.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, unchanged, 23, TickPriority.HIGH, 0));
        after.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, unchanged, 23, TickPriority.HIGH, 0));
        after.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, added, 31, TickPriority.LOW, 1));
        before.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, unchanged, 23, TickPriority.HIGH, 0));
        after.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, unchanged, 23, TickPriority.HIGH, 0));
        after.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.LAVA, added, 31, TickPriority.LOW, 1));
        net.minecraft.world.chunk.Chunk.getList(before.getPostProcessingLists(), 0).add((short)7);
        net.minecraft.world.chunk.Chunk.getList(after.getPostProcessingLists(), 0).add((short)7);
        net.minecraft.world.chunk.Chunk.getList(after.getPostProcessingLists(), 0).add((short)9);
        var baseline = FeatureIsolation.Contribution.Before.capture(before);
        originalNbt.putString("fixture", "mutated baseline input");
        originalEntity.putString("fixture", "mutated baseline input");
        before.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.FURNACE, removed, 1, TickPriority.HIGH, 2));
        before.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.LAVA, removed, 1, TickPriority.HIGH, 2));
        before.getPostProcessingLists()[0].clear();
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        intent.put(removed, Blocks.AIR.getDefaultState()); intent.put(added, Blocks.CHEST.getDefaultState());
        var contribution = FeatureIsolation.Contribution.between(baseline, after, intent);
        assertEquals(java.util.Set.of(added), contribution.blockEntities().keySet());
        assertEquals(java.util.List.of(removed), contribution.removedBlockEntities());
        assertEquals(1, contribution.entities().size());
        assertEquals(1, contribution.blockTicks().size()); assertEquals(1, contribution.fluidTicks().size());
        newNbt.putString("fixture", "mutated completed input"); newEntity.putString("fixture", "mutated completed input");
        var target = chunk(); target.addPendingBlockEntityNbt(blockEntity(removed, "remove"));
        net.minecraft.world.chunk.Chunk.getList(target.getPostProcessingLists(), 0).add((short)7);
        contribution.apply(null, target);
        assertNull(target.getPackedBlockEntityNbt(removed));
        assertEquals("new", target.getPackedBlockEntityNbt(added).getString("fixture"));
        assertEquals("new", target.getEntities().get(0).getString("fixture"));
        assertArrayEquals(new short[]{7, 9}, target.getPostProcessingLists()[0].toShortArray());
        assertEquals(1, target.getBlockTickScheduler().getTickCount()); assertEquals(1, target.getFluidTickScheduler().getTickCount());
    }

    @Test void liveBlockEntityChangesAreComparedAndCapturedByValue() {
        var before = chunk(); var after = chunk(); var pos = new BlockPos(3, 4, 1);
        var state = Blocks.CHEST.getDefaultState();
        before.setBlockState(pos, state, false); after.setBlockState(pos, state, false);
        var original = new net.minecraft.block.entity.ChestBlockEntity(pos, state);
        original.setCustomName(net.minecraft.text.Text.literal("old")); before.setBlockEntity(original);
        var changed = new net.minecraft.block.entity.ChestBlockEntity(pos, state);
        changed.setCustomName(net.minecraft.text.Text.literal("old")); after.setBlockEntity(changed);
        var baseline = FeatureIsolation.Contribution.Before.capture(before);
        original.setCustomName(net.minecraft.text.Text.literal("mutated baseline input"));
        changed.setCustomName(net.minecraft.text.Text.literal("new"));
        var expected = changed.createNbtWithIdentifyingData();
        var contribution = FeatureIsolation.Contribution.between(baseline, after, java.util.Map.of());
        changed.setCustomName(net.minecraft.text.Text.literal("mutated completed input"));
        var target = chunk(); contribution.apply(null, target);
        assertEquals(expected, target.getPackedBlockEntityNbt(pos));
    }

    private static NbtCompound blockEntity(BlockPos pos, String value) {
        var result = new NbtCompound(); result.putString("id", "DUMMY"); result.putInt("x", pos.getX()); result.putInt("y", pos.getY()); result.putInt("z", pos.getZ());
        result.putString("fixture", value); return result;
    }

    private static ProtoChunk chunk() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var section = new CountingSection(biomes);
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(0, 16), biomes, null);
    }

    private static final class CountingSection extends ChunkSection {
        int reads;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        @Override public BlockState getBlockState(int x, int y, int z) { reads++; return super.getBlockState(x, y, z); }
    }
}
