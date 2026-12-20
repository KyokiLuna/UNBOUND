package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.Collection;
import java.util.OptionalInt;
import net.minecraft.command.argument.PosArgument;
import net.minecraft.entity.Entity;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/** Vanilla validates against absolute world limits, which exceed the active UNBOUND height.
 * Resolve its native coordinates in the destination frame before a player or ticket is moved. */
public final class VerticalCommandTravel {
    private VerticalCommandTravel() { }

    public static OptionalInt dispatch(ServerCommandSource source, Collection<? extends Entity> targets,
            ServerWorld world, PosArgument position, PosArgument rotation, boolean facing) {
        if (!RebaseEngine.isUnbound(world.getRegistryKey())) return OptionalInt.empty();
        var pos = position.toAbsolutePos(source);
        var block = BlockPos.ofFloored(pos);
        if (!world.isOutOfHeightLimit(block) || !World.isValid(block)) return OptionalInt.empty();
        if (targets.size() != 1 || !(targets.iterator().next() instanceof ServerPlayerEntity player) || facing) {
            source.sendError(Text.literal("Travel outside this vertical window requires one player without a facing target."));
            return OptionalInt.of(0);
        }
        var live = RebaseEngine.of(world.getServer()).frameOf(world);
        if (live == null || Math.abs(pos.x) >= PhysicalPosition.HORIZONTAL_LIMIT
                || Math.abs(pos.z) >= PhysicalPosition.HORIZONTAL_LIMIT) {
            source.sendError(Text.literal("Unavailable destination frame. Use /unbound tp for exact logical coordinates."));
            return OptionalInt.of(0);
        }
        var target = live.state().capture(0, 0, 0).offset(new PhysicalPosition(pos.x, pos.y, pos.z));
        var angles = rotation == null ? null : rotation.toAbsoluteRotation(source);
        float yaw = MathHelper.wrapDegrees(angles == null ? player.getYaw() : angles.y);
        float pitch = MathHelper.wrapDegrees(angles == null ? player.getPitch() : angles.x);
        var travel = TeleportService.teleport(player, target, LogicalTravel.position(player),
                GameplayAnchors.travel(player).netherEntry(), yaw, pitch);
        travel.thenAccept(result -> {
            if (result.ok()) source.sendFeedback(() -> Text.translatable("commands.teleport.success.location.single",
                    player.getDisplayName(), target.displayX(), target.displayY(), target.displayZ()), true);
            else source.sendError(Text.literal(result.message()));
        });
        var immediate = travel.getNow(null);
        return OptionalInt.of(immediate == null || immediate.ok() ? 1 : 0);
    }
}
