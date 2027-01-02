package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
    @Test void freezingDiverseWriteBatchesAllocatesLessThanTheOldPositionArraysAlone() {
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        var states = Blocks.REDSTONE_WIRE.getStateManager().getStates();
        var writes = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < 1024; i++) {
            var pos = new BlockPos(16 + (i & 15), -64 + i / 256, -16 + (i >> 4 & 15));
            writes.put(pos, states.get(i / 7 % 55));
        }
        var frozen = new PackedFeatureChanges[64];
        for (int i = 0; i < frozen.length; i++) frozen[i] = PackedFeatureChanges.copyOf(writes);
        long start = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < frozen.length; i++) frozen[i] = PackedFeatureChanges.copyOf(writes);
        long allocated = bean.getThreadAllocatedBytes(thread) - start;
        assertTrue(allocated >= 0 && allocated < (long) Long.BYTES * writes.size() * frozen.length,
                "bytes allocated freezing 65,536 writes with 55 distinct states: " + allocated);
        writes.clear();
        for (int i = 0; i < frozen.length; i++) {
            assertEquals(1024, frozen[i].size());
            assertSame(states.get(i * 16 / 7 % 55), frozen[i].get(i * 16).state());
        }
    }

    @Test void largeSingleChunkIntentSharesItsOwnerAndExactStatesAcrossTheWholePhysicalHeight() {
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        var rules = new LinkedHashMap<BlockPos, net.minecraft.structure.rule.RuleTest>();
        var expected = new ArrayList<FeatureIsolation.Change>();
        var rule = new net.minecraft.structure.rule.BlockMatchRuleTest(Blocks.STONE);
        for (int i = 0; i < 4096; i++) {
            var pos = new BlockPos(-33554432 + (i & 15), i - 2048, 33554416 + (i >> 4 & 15));
            var state = (i % 3 == 0 ? Blocks.AIR : Blocks.IRON_ORE).getDefaultState();
            intent.put(pos, state);
            if (i % 17 == 0) rules.put(pos, rule);
            expected.add(new FeatureIsolation.Change(pos, state, rules.get(pos)));
        }
        var packed = PackedFeatureChanges.copyOf(intent, rules);
        var plain = PackedFeatureChanges.copyOf(intent);
        intent.clear();
        rules.clear();
        assertEquals(expected, packed);
        for (int i = 4095; i >= 0; i--) {
            assertSame(expected.get(i).state(), plain.get(i).state());
            assertEquals(expected.get(i).pos(), plain.get(i).pos());
            assertSame(expected.get(i).host(), packed.get(i).host());
        }
        assertTrue(plain.retainedBytes() <= 4096 * 4 + 512,
                "a common single-chunk write needs one word and a bounded shared table");
        assertEquals(24L + 4096 * 8, packed.retainedBytes() - plain.retainedBytes());
    }

    @Test void lateOwnerOrStateChangesCannotAliasEarlierEntries() {
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < 256; i++)
            intent.put(new BlockPos(-16 + i % 16, -100, i / 16), Blocks.STONE.getDefaultState());
        var wide = new LinkedHashMap<>(intent);
        wide.put(new BlockPos(0, -100, 0), Blocks.AIR.getDefaultState());
        var many = new LinkedHashMap<>(intent);
        var distinct = Blocks.REDSTONE_WIRE.getStateManager().getStates();
        for (int i = 0; i < 64; i++) many.put(new BlockPos(-16, i, 0), distinct.get(i));
        for (var source : List.of(wide, many)) {
            var expected = new ArrayList<FeatureIsolation.Change>();
            source.forEach((pos, state) -> expected.add(new FeatureIsolation.Change(pos, state)));
            var result = PackedFeatureChanges.copyOf(source);
            source.clear();
            assertEquals(expected, result);
        }
        for (var bad : List.of(new BlockPos(-33554433, 0, 0), new BlockPos(0, 0, 33554432),
                new BlockPos(-16, -2049, 0), new BlockPos(-16, 2048, 0))) {
            intent.put(bad, Blocks.STONE.getDefaultState());
            assertThrows(IllegalArgumentException.class, () -> PackedFeatureChanges.copyOf(intent));
            intent.remove(bad);
        }
    }

    @Test void diverseOwnersKeepExactStateObjectsAndHostRulesOnBothSidesOfOverflow() {
        var states = Blocks.REDSTONE_WIRE.getStateManager().getStates();
        var rule = new net.minecraft.structure.rule.BlockMatchRuleTest(Blocks.STONE);
        for (int count : new int[]{16, 17, 32, 33, 55, 64, 65}) {
            var intent = new LinkedHashMap<BlockPos, BlockState>();
            var hosts = new LinkedHashMap<BlockPos, net.minecraft.structure.rule.RuleTest>();
            for (int i = 0; i < 1024; i++) {
                var pos = new BlockPos(-320 + (i & 15), -2048 + i, -1);
                intent.put(pos, states.get(i == 1023 ? count - 1 : (i / 7) % (count - 1)));
                if (i % 3 == 0) hosts.put(pos, rule);
            }
            var frozen = PackedFeatureChanges.copyOf(intent, hosts);
            int index = 0;
            for (var entry : intent.entrySet()) {
                var write = frozen.get(index++);
                assertEquals(entry.getKey(), write.pos());
                assertSame(entry.getValue(), write.state());
                assertSame(hosts.get(entry.getKey()), write.host());
            }
            assertEquals(intent.size(), frozen.size());
            if (count <= 64) assertTrue(frozen.retainedBytes() <= 1024 * 12 + 768, "state count " + count);
        }
    }

    @Test void packedWritesOwnPhysicalCoordinatesAndPreserveFinalNativeOrderWithinTheSameBudget() {
        var before = chunk(-64); var after = chunk(-64);
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        var first = new BlockPos(15, -64, 15);
        intent.put(first, Blocks.STONE.getDefaultState());
        for (int i = 0; i < 128; i++) {
            var pos = new BlockPos(i & 15, -63 + i % 14, i >> 4);
            intent.put(pos, (i & 1) == 0 ? Blocks.IRON_ORE.getDefaultState() : Blocks.GOLD_BLOCK.getDefaultState());
        }
        intent.put(first, Blocks.DIAMOND_BLOCK.getDefaultState());
        var expected = new ArrayList<FeatureIsolation.Change>();
        intent.forEach((pos, state) -> expected.add(new FeatureIsolation.Change(pos, state)));
        var contribution = FeatureIsolation.Contribution.between(before, after, intent);
        intent.clear(); intent.put(new BlockPos(0, -50, 0), Blocks.AIR.getDefaultState());
        assertInstanceOf(PackedFeatureChanges.class, contribution.blocks());
        assertEquals(expected, contribution.blocks()); assertEquals(contribution.blocks(), expected);
        assertEquals(expected.hashCode(), contribution.blocks().hashCode());
        assertEquals(new FeatureIsolation.Change(first, Blocks.DIAMOND_BLOCK.getDefaultState()), contribution.blocks().get(0),
                "repeated writes retain first-write order and the final intended state");
        assertFalse(contribution.blocks().get(0).pos() instanceof BlockPos.Mutable);
        assertThrows(UnsupportedOperationException.class, () -> contribution.blocks().set(0, expected.get(0)));
        assertThrows(UnsupportedOperationException.class, () -> contribution.blocks().remove(0));
        assertThrows(IndexOutOfBoundsException.class, () -> contribution.blocks().get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> contribution.blocks().get(expected.size()));
        var ordinary = new FeatureIsolation.Contribution(List.copyOf(expected), contribution.blockEntities(),
                contribution.removedBlockEntities(), contribution.entities(), contribution.blockTicks(), contribution.fluidTicks(), contribution.post());
        assertTrue(contribution.retainedBytes() < ordinary.retainedBytes() / 2,
                "owned packed arrays replace retained Change and BlockPos objects without increasing the byte budget");
        var target = chunk(-64); contribution.apply(null, target);
        for (var change : expected) assertSame(change.state(), target.getBlockState(change.pos()));
        var outsideNativePacking = new LinkedHashMap<BlockPos, BlockState>();
        outsideNativePacking.put(new BlockPos(0, 4096, 0), Blocks.STONE.getDefaultState());
        assertThrows(IllegalArgumentException.class, () -> PackedFeatureChanges.copyOf(outsideNativePacking));
    }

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

    @Test void rejectedHostCannotOverwriteExistingMetadataOrScheduleItsOwnUpdates() {
        var after = chunk(-64);
        var target = chunk(-64);
        var before = FeatureIsolation.Contribution.Before.capture(after);
        var denied = new BlockPos(3, -61, 2);
        var allowed = new BlockPos(3, -61, 3);
        target.setBlockState(denied, Blocks.FURNACE.getDefaultState(), false);
        target.addPendingBlockEntityNbt(blockEntity(denied, "prior"));
        target.setBlockState(allowed, Blocks.STONE.getDefaultState(), false);
        var intent = new LinkedHashMap<BlockPos, BlockState>();
        for (var pos : List.of(denied, allowed)) {
            var state = Blocks.CHEST.getDefaultState();
            intent.put(pos, state);
            after.setBlockState(pos, state, false);
            after.addPendingBlockEntityNbt(blockEntity(pos, "new"));
            after.getBlockTickScheduler().scheduleTick(new OrderedTick<>(Blocks.CHEST, pos, 10, TickPriority.HIGH, 0));
            after.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.WATER, pos, 30, TickPriority.LOW, 1));
            after.markBlockForPostProcessing(pos);
        }
        var rule = new net.minecraft.structure.rule.BlockMatchRuleTest(Blocks.STONE);
        var blocks = PackedFeatureChanges.copyOf(intent, java.util.Map.of(denied, rule, allowed, rule));
        FeatureIsolation.Contribution.between(before, after, blocks).apply(null, target);
        assertTrue(target.getBlockState(denied).isOf(Blocks.FURNACE));
        assertEquals("prior", target.getPackedBlockEntityNbt(denied).getString("fixture"));
        assertEquals("new", target.getPackedBlockEntityNbt(allowed).getString("fixture"));
        assertEquals(1, target.getBlockTickScheduler().getTickCount());
        assertEquals(1, target.getFluidTickScheduler().getTickCount());
        assertArrayEquals(new short[]{ProtoChunk.getPackedSectionRelative(allowed)}, target.getPostProcessingLists()[0].toShortArray());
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

    @Test void appendedPostProcessingPreservesDuplicateOrderAndCapturedBaseline() {
        var before = chunk(); var after = chunk();
        short[] original = new short[2048];
        for (int i = 0; i < original.length; i++) original[i] = (short)(256 + i % 257);
        short[] added = {500, 500, 256, 4095};
        for (short value : original) {
            before.markBlockForPostProcessing(value, 0);
            after.markBlockForPostProcessing(value, 0);
        }
        var baseline = FeatureIsolation.Contribution.Before.capture(before);
        before.getPostProcessingLists()[0].clear();
        for (short value : added) after.markBlockForPostProcessing(value, 0);
        var contribution = FeatureIsolation.Contribution.between(baseline, after, java.util.Map.of());
        after.getPostProcessingLists()[0].clear();
        var target = chunk();
        for (short value : original) target.markBlockForPostProcessing(value, 0);
        contribution.apply(null, target);
        short[] expected = java.util.Arrays.copyOf(original, original.length + added.length);
        System.arraycopy(added, 0, expected, original.length, added.length);
        assertArrayEquals(expected, target.getPostProcessingLists()[0].toShortArray(),
                "source duplicates remain once and appended duplicates retain native order");
    }

    @Test void reorderedPostProcessingKeepsMultisetSemanticsAndRejectsRemovedSourceEntries() {
        var before = chunk(); var after = chunk();
        for (short value : new short[]{400, 500, 400}) before.markBlockForPostProcessing(value, 0);
        for (short value : new short[]{700, 400, 800, 500, 400, 700}) after.markBlockForPostProcessing(value, 0);
        var contribution = FeatureIsolation.Contribution.between(before, after, java.util.Map.of());
        var target = chunk(); contribution.apply(null, target);
        assertArrayEquals(new short[]{700, 800, 700}, target.getPostProcessingLists()[0].toShortArray(),
                "callbacks may reorder old entries; only unmatched occurrences are contributions");
        var removed = chunk();
        for (short value : new short[]{400, 500}) removed.markBlockForPostProcessing(value, 0);
        assertThrows(IllegalStateException.class,
                () -> FeatureIsolation.Contribution.between(before, removed, java.util.Map.of()));
        assertThrows(IllegalStateException.class,
                () -> FeatureIsolation.Contribution.between(before, chunk(), java.util.Map.of()));
    }

    @Test void unknownPostProcessingListKeepsItsIteratorCallbacks() {
        var before = chunk(); var after = chunk();
        for (short value : new short[]{300, 400, 300}) before.markBlockForPostProcessing(value, 0);
        after.getPostProcessingLists()[0] = new it.unimi.dsi.fastutil.shorts.ShortArrayList() {
            @Override public int size() { throw new AssertionError("custom list has iterator-only access"); }
            @Override public short getShort(int index) { throw new AssertionError("custom indexed callback must remain unused"); }
            @Override public it.unimi.dsi.fastutil.shorts.ShortListIterator iterator() {
                return it.unimi.dsi.fastutil.shorts.ShortIterators.wrap(new short[]{300, 400, 300, 700});
            }
        };
        var contribution = FeatureIsolation.Contribution.between(before, after, java.util.Map.of());
        var target = chunk(); contribution.apply(null, target);
        assertArrayEquals(new short[]{700}, target.getPostProcessingLists()[0].toShortArray());
    }

    private static NbtCompound blockEntity(BlockPos pos, String value) {
        var result = new NbtCompound(); result.putString("id", "DUMMY"); result.putInt("x", pos.getX()); result.putInt("y", pos.getY()); result.putInt("z", pos.getZ());
        result.putString("fixture", value); return result;
    }

    private static ProtoChunk chunk() {
        return chunk(0);
    }

    private static ProtoChunk chunk(int bottom) {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var section = new CountingSection(biomes);
        return new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, new ChunkSection[]{section},
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), HeightLimitView.create(bottom, 16), biomes, null);
    }

    private static final class CountingSection extends ChunkSection {
        int reads;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        @Override public BlockState getBlockState(int x, int y, int z) { reads++; return super.getBlockState(x, y, z); }
    }
}
