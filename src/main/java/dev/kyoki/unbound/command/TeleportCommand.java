package dev.kyoki.unbound.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

/** Logical arguments never pass through Brigadier's bounded vanilla coordinate parser. */
public final class TeleportCommand {
    private TeleportCommand() { }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                CommandManager.literal("unbound")
                        .then(CommandManager.literal("tp").requires(TeleportCommand::allowed)
                                .then(CommandManager.argument("x", StringArgumentType.string())
                                        .then(CommandManager.argument("y", StringArgumentType.string())
                                                .then(CommandManager.argument("z", StringArgumentType.string())
                                                        .executes(TeleportCommand::execute)))))));
    }

    public static boolean allowed(ServerCommandSource source) {
        return source.hasPermissionLevel(2);
    }

    private static int execute(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        var source = context.getSource();
        source.getPlayerOrThrow();
        try {
            var space = new SpaceId(source.getWorld().getRegistryKey().getValue().toString());
            return travel(source, CoordinateText.parse(space, StringArgumentType.getString(context, "x"),
                    StringArgumentType.getString(context, "y"), StringArgumentType.getString(context, "z")));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            source.sendError(Text.literal("Use three exact coordinates. Quote fractions and symbolic expressions. " + invalid.getMessage()));
            return 0;
        }
    }

    /** Both chat and the completed paste use the player's current permission and durable travel path. */
    public static int travel(ServerCommandSource source, GameplayPosition target) {
        var player = source.getPlayer();
        if (player == null || !allowed(source)) return 0;
        var travel = TeleportService.teleport(player, target);
        travel.thenAccept(result -> {
            if (result.ok()) source.sendFeedback(() -> Text.literal("Logical position: " + target.displayX()
                    + " " + target.displayY() + " " + target.displayZ()), false);
            else source.sendError(Text.literal(result.message()));
        });
        // A remote transition is accepted for later completion. A synchronous
        // refusal must already be a failure for /execute and command blocks.
        var immediate = travel.getNow(null);
        return immediate == null || immediate.ok() ? 1 : 0;
    }
}
