package dev.kyoki.unbound.command;

import com.mojang.brigadier.CommandDispatcher;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.safety.UnstickPolicy;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/**
 * {@code /unbound unstick}: lets a trapped player (for example falling through an unbounded void) kill themselves.
 *
 * <p>Deliberately permission level 0 so it works without cheats, has a 30 s cooldown, and only ever affects the caller.
 * Uses {@code kill()}, which for living entities deals {@code generic_kill} damage and so also works in creative mode.
 */
public final class UnstickCommand {
    private static final UnstickPolicy POLICY = new UnstickPolicy();

    private UnstickCommand() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> POLICY.clear());
    }

    static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("unbound")
                .then(CommandManager.literal("unstick").executes(ctx -> run(ctx.getSource()))));
    }

    private static int run(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("/unbound unstick can only be used by a player."));
            return 0;
        }
        UnstickPolicy.Result result = POLICY.tryUse(player.getUuid(), source.getServer().getTicks());
        if (!result.allowed()) {
            long seconds = UnstickPolicy.secondsCeil(result.remainingTicks());
            source.sendError(Text.literal("Unstick is on cooldown: " + seconds + "s remaining."));
            return 0;
        }
        Unbound.LOGGER.info("{} used /unbound unstick", player.getGameProfile().getName());
        player.kill();
        return 1;
    }
}
