package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** Retains the part of an exact player placement that the native pose cannot express. */
public final class PlayerPositionAuthority {
    private static final PhysicalPosition ZERO = new PhysicalPosition(0, 0, 0);

    public record Binding(ServerWorld world, FrameState frame, GameplayPosition origin) { }

    public interface Owner {
        Binding unbound$getPositionBinding();
        void unbound$setPositionBinding(Binding binding);
    }

    private PlayerPositionAuthority() { }

    /** Call after the native placement succeeds and before publishing the new logical position. */
    public static void bind(ServerPlayerEntity player, FrameState frame, GameplayPosition target) {
        if (!bindIfProjected(player, frame, target))
            throw new IllegalStateException("Native placement differs from its checked logical projection");
    }

    /** Restore exact authority at the current native pose when it already represents this address. */
    static boolean bindIfProjected(ServerPlayerEntity player, FrameState frame, GameplayPosition target) {
        var nativePosition = nativePosition(player);
        if (!frame.project(target).equals(nativePosition)) return false;
        var represented = frame.capture(nativePosition.x(), nativePosition.y(), nativePosition.z());
        var owner = (Owner)player;
        if (represented.equals(target)) {
            owner.unbound$setPositionBinding(null);
        } else {
            var origin = target.movedByNativeDisplacement(nativePosition, ZERO);
            owner.unbound$setPositionBinding(new Binding(player.getServerWorld(), frame, origin));
        }
        return true;
    }

    /** Player origin with its exact offset. Terrain and other entities use the frame origin. */
    public static GameplayPosition boundOrigin(ServerPlayerEntity player, FrameState frame) {
        var binding = ((Owner)player).unbound$getPositionBinding();
        return binding != null && binding.world() == player.getServerWorld() && binding.frame() == frame
                ? binding.origin() : null;
    }

    public static GameplayPosition capture(ServerPlayerEntity player, FrameState frame) {
        var nativePosition = nativePosition(player);
        var origin = boundOrigin(player, frame);
        return origin == null ? frame.capture(nativePosition.x(), nativePosition.y(), nativePosition.z())
                : origin.offset(nativePosition);
    }

    private static PhysicalPosition nativePosition(ServerPlayerEntity player) {
        return new PhysicalPosition(player.getX(), player.getY(), player.getZ());
    }
}
