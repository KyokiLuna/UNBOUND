package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

/** Candidate heights near a player in the skylands. Native biome, opacity, density and distance rules still apply. */
public final class SkyIslandSpawning {
    private SkyIslandSpawning() { }

    public static BlockPos pick(World world, WorldChunk chunk) {
        if (!(world instanceof ServerWorld server)
                || !(server.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator)
                || generator.verticalProfile() != VerticalTerrain.Profile.AMPLIFIED) return null;
        var context = generator.context();
        var column = chunk.getPos();
        double closest = (double)SpawnHelper.field_30973 * SpawnHelper.field_30973;
        int anchorY = 0;
        boolean found = false;
        for (var player : server.getPlayers()) {
            if (player.isSpectator() || !player.isAlive()) continue;
            double dx = player.getX() - column.getCenterX(), dz = player.getZ() - column.getCenterZ();
            double distance = dx * dx + dz * dz;
            if (distance < closest) {
                closest = distance;
                anchorY = player.getBlockY();
                found = true;
            }
        }
        if (!found || !context.inSkyIslands(anchorY)) return null;

        int x = column.getStartX() + world.random.nextInt(16);
        int z = column.getStartZ() + world.random.nextInt(16);
        // The native sampler starts at the physical floor even when the selected
        // player explores a different stack of islands. Retain the same sampling
        // distribution inside the bounded altitude neighborhood around that player.
        int bottom = Math.max(world.getBottomY() + 1, anchorY - SpawnHelper.field_30973);
        int surface = chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z) + 1;
        int top = Math.min(Math.min(world.getTopY() - 1, anchorY + SpawnHelper.field_30973), surface);
        if (bottom > top) return new BlockPos(x, world.getBottomY(), z);
        return new BlockPos(x, MathHelper.nextBetween(world.random, bottom, top), z);
    }
}
