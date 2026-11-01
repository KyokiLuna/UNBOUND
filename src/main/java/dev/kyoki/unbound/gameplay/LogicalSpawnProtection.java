package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalProximity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.dedicated.MinecraftDedicatedServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Native dedicated-server policy, with the exact logical spawn rather than its login placeholder. */
public final class LogicalSpawnProtection {
    private LogicalSpawnProtection() { }

    public static boolean isProtected(MinecraftDedicatedServer server, ServerWorld world, BlockPos pos, PlayerEntity player) {
        if (!LogicalDimensionPredicates.matches(World.OVERWORLD, world.getRegistryKey())) return false;
        var players = server.getPlayerManager();
        if (players.getOpList().isEmpty() || players.isOperator(player.getGameProfile())) return false;
        int radius = server.getSpawnProtectionRadius();
        if (radius <= 0) return false;
        var frame = RebaseEngine.of(server).frameOf(world).state();
        return protectedColumn(true, true, false, radius, GameplayAnchors.worldSpawn(world).position(),
                frame.capture(pos.getX(), pos.getY(), pos.getZ()));
    }

    static boolean protectedColumn(boolean overworld, boolean hasOperators, boolean operator, int radius,
            GameplayPosition spawn, GameplayPosition candidate) {
        return overworld && hasOperators && !operator && radius > 0
                && LogicalProximity.withinHorizontalSquare(spawn, candidate, radius);
    }
}
