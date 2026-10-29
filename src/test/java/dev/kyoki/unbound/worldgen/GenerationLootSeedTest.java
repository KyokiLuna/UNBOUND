package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.Optional;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BrushableBlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.loot.LootTables;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.structure.DesertPyramidStructure;
import org.junit.jupiter.api.Test;

/** Exercises the actual native archaeology call site and the resulting persisted block entity, not a seed surrogate. */
class GenerationLootSeedTest {
    private static NbtCompound nativeArchaeology(BlockPos pos) {
        var blockEntity = new BrushableBlockEntity(pos, Blocks.SUSPICIOUS_SAND.getDefaultState());
        var world = (StructureWorldAccess)Proxy.newProxyInstance(StructureWorldAccess.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setBlockState")) return true;
                    if (method.getName().equals("getBlockEntity")) return args.length == 2 ? Optional.of(blockEntity) : blockEntity;
                    throw new AssertionError("Unexpected native archaeology world access: " + method);
                });
        assertDoesNotThrow(() -> {
            var method = DesertPyramidStructure.class.getDeclaredMethod("placeSuspiciousSand", BlockBox.class, StructureWorldAccess.class, BlockPos.class);
            method.setAccessible(true);
            method.invoke(null, new BlockBox(pos), world, pos);
        });
        return blockEntity.createNbtWithIdentifyingData();
    }

    @Test void realArchaeologyNbtMatchesAcrossThreeFramesAtAnUnboundedLogicalOrigin() {
        var sampling = new WorldgenSampling(41);
        var frame = WorldgenSampling.tileFrame(BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var position = new BlockPos(123, 67, -456);
        NbtCompound reference = null;
        for (int translation : new int[]{0, 1, -2}) {
            var moved = frame.moved(BigInteger.valueOf(translation), BigInteger.valueOf(-translation), BigInteger.ZERO);
            int offset = Math.multiplyExact(translation, dev.kyoki.unbound.spatial.FrameConstants.SECTOR_BLOCKS);
            var physical = position.add(-offset, 0, offset);
            var context = sampling.logical.context(moved);
            NbtCompound nbt = EntityGeneration.call(context, EntityGeneration.Stage.FEATURES,
                    physical.getX() >> 4, physical.getZ() >> 4, () -> nativeArchaeology(physical));
            assertEquals(LootTables.DESERT_PYRAMID_ARCHAEOLOGY.toString(), nbt.getString("LootTable"));
            assertTrue(nbt.contains("LootTableSeed"));
            nbt.putInt("x", position.getX()); nbt.putInt("z", position.getZ());
            if (reference == null) reference = nbt;
            else assertEquals(reference, nbt, "Only the physical chart changed; real persisted archaeology state must agree");
        }
        assertFalse(EntityGeneration.active());
        assertEquals(position.asLong(), nativeArchaeology(position).getLong("LootTableSeed"));
        var context = sampling.logical.context(frame);
        assertEquals(position.asLong(), context.call(() -> nativeArchaeology(position)).getLong("LootTableSeed"),
                "A captured frame alone does not authorize changing ordinary gameplay loot");
    }

    @Test void directBrushableAndChestLootSeedsRemainVanillaInsideGeneration() {
        var sampling = new WorldgenSampling(41);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var pos = new BlockPos(7, 70, 9);
        EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, 0, 0, () -> {
            var brushable = new BrushableBlockEntity(pos, Blocks.SUSPICIOUS_SAND.getDefaultState());
            brushable.setLootTable(LootTables.DESERT_PYRAMID_ARCHAEOLOGY, 17);
            assertEquals(17, brushable.createNbtWithIdentifyingData().getLong("LootTableSeed"));
            var chest = new ChestBlockEntity(pos, Blocks.CHEST.getDefaultState());
            chest.setLootTable(LootTables.DESERT_PYRAMID_CHEST, 222);
            assertEquals(222, chest.createNbtWithIdentifyingData().getLong("LootTableSeed"));
        });
    }
}
