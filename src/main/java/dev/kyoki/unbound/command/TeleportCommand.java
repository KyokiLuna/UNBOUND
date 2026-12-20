package dev.kyoki.unbound.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.ExactInteger;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;

/** Integer logical arguments never pass through Brigadier's bounded vanilla coordinate parser. */
public final class TeleportCommand {
    private TeleportCommand() { }
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment) -> dispatcher.register(CommandManager.literal("unbound")
                .then(CommandManager.literal("tp").requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.argument("x",StringArgumentType.string())
                                .then(CommandManager.argument("y",StringArgumentType.string())
                                        .then(CommandManager.argument("z",StringArgumentType.string()).executes(context -> {
                                            var source = context.getSource();
                                            var player = source.getPlayerOrThrow();
                                            try {
                                                GameplayPosition target = GameplayPosition.blocks(new SpaceId(source.getWorld().getRegistryKey().getValue().toString()),
                                                        ExactInteger.parse(StringArgumentType.getString(context,"x")),ExactInteger.parse(StringArgumentType.getString(context,"y")),
                                                        ExactInteger.parse(StringArgumentType.getString(context,"z")));
                                                var travel = TeleportService.teleport(player, target);
                                                travel.thenAccept(result -> {
                                                    if (result.ok()) source.sendFeedback(() -> Text.literal("Logical position: " + target.displayX()+" "+target.displayY()+" "+target.displayZ()),false);
                                                    else source.sendError(Text.literal(result.message()));
                                                });
                                                // A remote transition is accepted for later completion. A synchronous
                                                // refusal must already be a failure for /execute and command blocks.
                                                var immediate = travel.getNow(null);
                                                return immediate == null || immediate.ok() ? 1 : 0;
                                            } catch (IllegalArgumentException | ArithmeticException invalid) {
                                                source.sendError(Text.literal("Use three integer logical coordinates (quote symbolic expressions): " + invalid.getMessage()));
                                                return 0;
                                            }
                                        })))))));
    }
}
