package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ModifiableWorld;
import net.minecraft.world.ServerWorldAccess;

/** Breakable native material replacements, including the End fountain's crystal-compatible base. */
public final class BedrockPolicy {
    private BedrockPolicy() { }

    public static BlockState featureState(ModifiableWorld world, BlockState state) {
        if (!state.isOf(Blocks.BEDROCK) || !(world instanceof ServerWorldAccess access)) return state;
        if (!(access.toServerWorld().getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)) return state;
        return VerticalTerrainGeneration.bedrockReplacement(generator.verticalProfile());
    }

    public static Block fountainBlock(ServerWorld world, Block ordinary) {
        return ordinary == Blocks.BEDROCK && logicalEnd(world) ? Blocks.OBSIDIAN : ordinary;
    }

    public static boolean fountainMatches(ServerWorld world, BlockState state, Block ordinary) {
        return state.isOf(ordinary) || state.isOf(fountainBlock(world, ordinary));
    }

    private static boolean logicalEnd(ServerWorld world) {
        return world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator
                && generator.verticalProfile() == VerticalTerrain.Profile.END;
    }
}
