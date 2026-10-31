package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** One exact anchor shared by every native context-backed container, without replacing its handler. */
public final class LogicalScreenHandlerContext implements ScreenHandlerContext {
    private final World world;
    private final Supplier<FrameState> frame;
    private final IntSupplier bottomY, topY;
    private final GameplayPosition anchor;

    /** Null means the caller should continue through the unchanged vanilla factory. */
    public static ScreenHandlerContext forWorld(World world, BlockPos position) {
        if (!(world instanceof ServerWorld serverWorld) || !RebaseEngine.isUnbound(world.getRegistryKey())) return null;
        var live = RebaseEngine.of(serverWorld.getServer()).frameOf(serverWorld);
        if (live == null) throw new IllegalStateException("Cannot open an UNBOUND container before its authoritative frame is ready");
        return new LogicalScreenHandlerContext(world, position, live::state, world::getBottomY, world::getTopY);
    }

    LogicalScreenHandlerContext(World world, BlockPos position, Supplier<FrameState> frame, IntSupplier bottomY, IntSupplier topY) {
        this.world = world; this.frame = Objects.requireNonNull(frame);
        this.bottomY = Objects.requireNonNull(bottomY); this.topY = Objects.requireNonNull(topY);
        FrameState captured = Objects.requireNonNull(frame.get(), "Container frame is unavailable");
        this.anchor = captured.capture(position.getX(), position.getY(), position.getZ());
    }

    @Override public <T> Optional<T> get(BiFunction<World, BlockPos, T> getter) {
        FrameState current = frame.get();
        if (current == null || !current.space().equals(anchor.space())) return Optional.empty();
        final PhysicalPosition physical;
        try { physical = current.project(anchor); }
        catch (IllegalArgumentException outside) { return Optional.empty(); }
        BlockPos position = BlockPos.ofFloored(physical.x(), physical.y(), physical.z());
        if (position.getY() < bottomY.getAsInt() || position.getY() >= topY.getAsInt()) return Optional.empty();
        // Getter failures and null returns retain vanilla's behavior; only an unavailable logical
        // anchor suppresses the callback. A reused physical slot is never a fallback destination.
        return Optional.of(getter.apply(world, position));
    }
}
