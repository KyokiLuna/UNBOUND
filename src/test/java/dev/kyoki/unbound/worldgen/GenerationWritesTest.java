package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.rule.BlockMatchRuleTest;
import net.minecraft.structure.rule.RandomBlockMatchRuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import org.junit.jupiter.api.Test;

class GenerationWritesTest {
    @Test void nativeOreWritesRetainExplicitRestorationIntentAndInsertionOrder() {
        var chunk = chunk(); var section = chunk.getSection(chunk.getSectionIndex(4));
        section.setBlockState(2, 4, 3, Blocks.STONE.getDefaultState());
        var writes = new GenerationWrites(); writes.register(chunk);
        writes.call(() -> {
            section.setBlockState(2, 4, 3, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            section.setBlockState(4, 5, 6, Blocks.IRON_ORE.getDefaultState(), false);
            section.setBlockState(2, 4, 3, Blocks.STONE.getDefaultState(), false);
            section.setBlockState(7, 5, 6, Blocks.GOLD_BLOCK.getDefaultState());
            return null;
        });
        var intent = writes.intents(chunk.getPos().toLong());
        var restored = new BlockPos(34, 4, -45);
        assertTrue(chunk.getBlockState(restored).isOf(Blocks.STONE));
        assertEquals(Blocks.STONE.getDefaultState(), intent.get(restored), "same final state still carries a later owner's explicit write");
        assertEquals(List.of(restored, new BlockPos(36, 5, -42), new BlockPos(39, 5, -42)), List.copyOf(intent.keySet()));
        assertEquals(Blocks.IRON_ORE.getDefaultState(), intent.get(new BlockPos(36, 5, -42)));
        assertThrows(UnsupportedOperationException.class, () -> intent.clear());
    }

    @Test void conditionalChainsKeepTheirFirstInputAndExplicitWritesOverrideIt() {
        var chunk = chunk();
        var section = chunk.getSection(chunk.getSectionIndex(4));
        var stone = Blocks.STONE.getDefaultState();
        var gold = Blocks.GOLD_ORE.getDefaultState();
        var rule = new BlockMatchRuleTest(Blocks.STONE);
        var writes = new GenerationWrites(true);
        writes.register(chunk);
        assertNull(new GenerationWrites().call(GenerationWrites::checkingHosts));
        writes.call(() -> {
            assertSame(writes, GenerationWrites.checkingHosts());
            var outer = writes.enterOre(rule, stone);
            section.setBlockState(1, 4, 1, gold);
            var nested = writes.enterOre(new RandomBlockMatchRuleTest(Blocks.GOLD_ORE, 0.5F), gold);
            section.setBlockState(1, 4, 1, Blocks.IRON_ORE.getDefaultState());
            section.setBlockState(2, 4, 1, Blocks.IRON_ORE.getDefaultState());
            writes.leaveOre(nested);
            section.setBlockState(3, 4, 1, gold);
            section.setBlockState(4, 4, 1, gold);
            writes.leaveOre(outer);
            section.setBlockState(4, 4, 1, gold);
            return null;
        });
        assertNull(GenerationWrites.checkingHosts());
        var saved = writes.freeze(chunk.getPos().toLong());
        assertSame(rule, saved.get(0).host());
        assertTrue(saved.get(0).state().isOf(Blocks.IRON_ORE));
        assertTrue(saved.get(1).host().test(gold, null), "do not reroll a random predicate at merge");
        assertFalse(saved.get(1).host().test(stone, null));
        assertSame(rule, saved.get(2).host());
        assertNull(saved.get(3).host());
    }

    @Test void inactiveScopesAndUnregisteredRawSourceSectionsAreIgnored() {
        var chunk = chunk(); var rawSource = chunk();
        var writes = new GenerationWrites(); writes.register(chunk);
        chunk.getSection(chunk.getSectionIndex(4)).setBlockState(1, 4, 1, Blocks.STONE.getDefaultState(), false);
        writes.call(() -> {
            rawSource.getSection(rawSource.getSectionIndex(4)).setBlockState(1, 4, 1, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            return null;
        });
        assertTrue(writes.intents(chunk.getPos().toLong()).isEmpty());
    }

    @Test void nestedAndExceptionalScopesRestoreThePreviousRecorder() {
        var chunk = chunk(); var section = chunk.getSection(chunk.getSectionIndex(4));
        var outer = new GenerationWrites(); var inner = new GenerationWrites(); outer.register(chunk); inner.register(chunk);
        outer.call(() -> {
            section.setBlockState(1, 4, 1, Blocks.STONE.getDefaultState(), false);
            assertThrows(IllegalStateException.class, () -> inner.call(() -> {
                section.setBlockState(1, 4, 1, Blocks.DIAMOND_BLOCK.getDefaultState(), false);
                throw new IllegalStateException("test scope failure");
            }));
            section.setBlockState(1, 4, 1, Blocks.GOLD_BLOCK.getDefaultState(), false);
            return null;
        });
        section.setBlockState(1, 4, 1, Blocks.AIR.getDefaultState(), false);
        var pos = new BlockPos(33, 4, -47);
        assertEquals(Blocks.GOLD_BLOCK.getDefaultState(), outer.intents(chunk.getPos().toLong()).get(pos));
        assertEquals(Blocks.DIAMOND_BLOCK.getDefaultState(), inner.intents(chunk.getPos().toLong()).get(pos));
    }

    private static ProtoChunk chunk() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(registry, BiomeKeys.PLAINS, lookup.getOrThrow(BiomeKeys.PLAINS).value());
        return new ProtoChunk(new ChunkPos(2, -3), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), registry, null);
    }
}
