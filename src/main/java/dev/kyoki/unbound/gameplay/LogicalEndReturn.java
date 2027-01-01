package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.world.World;

/** Native credits own the waiting player; their real client acknowledgement begins exact logical respawn. */
public final class LogicalEndReturn {
    private static final class Pending {
        final ServerPlayerEntity player;
        boolean started;
        CompletableFuture<ServerPlayerEntity> respawn;
        Pending(ServerPlayerEntity player) { this.player = player; }
    }
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final ThreadLocal<ServerPlayerEntity> NATIVE_BEGIN = new ThreadLocal<>();
    private LogicalEndReturn() { }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Pending pending = PENDING.get(handler.player.getUuid());
            if (pending != null && pending.player == handler.player) {
                finish(handler.player);
                if (pending.respawn != null) pending.respawn.cancel(false);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { PENDING.clear(); NATIVE_BEGIN.remove(); });
    }

    public static boolean nativeBeginning(Entity entity) { return NATIVE_BEGIN.get() == entity; }

    /** Only this invocation's native early-return branch sees semantic End/Overworld identities. */
    public static RegistryKey<World> nativeKey(ServerWorld world) {
        var key = world.getRegistryKey();
        if (NATIVE_BEGIN.get() == null) return key;
        if (LogicalDimensionPredicates.matches(World.END, key)) return World.END;
        return LogicalDimensionPredicates.nativeView(World.OVERWORLD, key);
    }

    public static void begin(ServerPlayerEntity player) {
        if (PENDING.containsKey(player.getUuid())) return;
        var overworld = player.getServer().getWorld(player.getServerWorld().getRegistryKey() == World.END
                ? World.OVERWORLD : PortalTravel.OVERWORLD);
        if (overworld == null) throw new IllegalStateException("Logical End return has no Overworld");
        PENDING.put(player.getUuid(), new Pending(player));
        ServerPlayerEntity previous = NATIVE_BEGIN.get();
        NATIVE_BEGIN.set(player);
        try {
            // Vanilla detaches/removes the player, sets notInAnyWorld, sends GAME_WON and
            // advances seenCredits. No destination is entered before PERFORM_RESPAWN.
            player.moveToWorld(overworld);
            if (!player.notInAnyWorld) throw new IllegalStateException("Native End credits did not retain the player");
        } catch (RuntimeException | Error failure) {
            finish(player); throw failure;
        } finally { if (previous == null) NATIVE_BEGIN.remove(); else NATIVE_BEGIN.set(previous); }
    }

    /** Called after native main-thread admission, only for an actual PERFORM_RESPAWN packet. */
    public static boolean acknowledge(ServerPlayerEntity player) {
        Pending pending = PENDING.get(player.getUuid());
        if (pending == null || pending.player != player) return false;
        if (pending.started) return true;
        if (!player.notInAnyWorld) throw new IllegalStateException("Logical credits lost native waiting state");
        pending.started = true;
        player.notInAnyWorld = false;
        pending.respawn = GameplayAnchors.respawn(player, true);
        pending.respawn.whenComplete((replacement, failure) -> player.getServer().execute(() -> {
            if (!finish(player)) return;
            if (failure != null) {
                Unbound.LOGGER.error("Logical End return could not prepare the native respawn", failure);
                // Native player data and any durable travel record remain authoritative on login;
                // a removed credits player must never remain trapped in a live connection.
                player.networkHandler.disconnect(Text.literal("End return could not prepare its destination. Reconnect to resume."));
            }
        }));
        return true;
    }

    private static boolean finish(ServerPlayerEntity player) {
        Pending pending = PENDING.get(player.getUuid());
        if (pending == null || pending.player != player || !PENDING.remove(player.getUuid(), pending)) return false;
        PortalTravel.endReturnFinished(player);
        return true;
    }
}
