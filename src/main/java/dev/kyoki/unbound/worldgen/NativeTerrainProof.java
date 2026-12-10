package dev.kyoki.unbound.worldgen;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.surfacebuilder.MaterialRules;
import net.minecraft.world.gen.surfacebuilder.VanillaSurfaceRules;

/** Shared evidence for native feature prechecks that need a predicate on one source block. */
public final class NativeTerrainProof {
    public enum Question { ORE_FLOOR, DUNGEON_OPENING }

    private static final class StockRules {
        private static final MaterialRules.MaterialRule OVERWORLD = VanillaSurfaceRules.createOverworldSurfaceRule();
    }

    private NativeTerrainProof() { }

    static boolean supports(ChunkGeneratorSettings settings) {
        return settings.defaultBlock() == Blocks.STONE.getDefaultState() && !settings.usesLegacyRandom()
                && StockRules.OVERWORLD.equals(settings.surfaceRule());
    }

    static boolean survivingOpening(NativeNoiseCursor.Sample sample, RegistryEntry<Biome> topBiome,
                                    BlockState defaultBlock) {
        var state = sample.block();
        if (state.isSolid() || state == defaultBlock) return false;
        if (state.isAir() && topBiome.matchesKey(BiomeKeys.ERODED_BADLANDS)) return false;
        return !(state.isAir() || state.isOf(Blocks.WATER))
                || !topBiome.matchesKey(BiomeKeys.FROZEN_OCEAN) && !topBiome.matchesKey(BiomeKeys.DEEP_FROZEN_OCEAN);
    }

    static boolean survivingSurfacePredicate(Question question, int y, NativeNoiseCursor.Sample sample,
                                              int surfaceLimit, BlockState defaultBlock) {
        var state = sample.block();
        // Native OCEAN_FLOOR_WG uses blocksMovement. Surface rules replace only default
        // stone, and below the native estimate the stock rule can only add bedrock/deepslate.
        if (question == Question.ORE_FLOOR)
            return state.blocksMovement() && (state != defaultBlock || y < surfaceLimit);
        // The stock iceberg stops at the same estimate. Badlands pillars only fill air,
        // and an existing block above this air prevents the fill from reaching it.
        return y < surfaceLimit && !state.isSolid() && state != defaultBlock
                && (!state.isAir() || sample.above() != null && !sample.above().isAir());
    }
}
