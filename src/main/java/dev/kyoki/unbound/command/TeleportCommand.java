package dev.kyoki.unbound.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;

/** Integer logical arguments never pass through Brigadier's bounded vanilla coordinate parser. */
public final class TeleportCommand {
    private TeleportCommand() { }
    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment) -> dispatcher.register(CommandManager.literal("unbound")
                .then(CommandManager.literal("tp").requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.argument("x",StringArgumentType.word())
                                .then(CommandManager.argument("y",StringArgumentType.word())
                                        .then(CommandManager.argument("z",StringArgumentType.word()).executes(context -> {
                                            var source = context.getSource();
                                            var player = source.getPlayerOrThrow();
                                            try {
                                                GameplayPosition target = GameplayPosition.blocks(new SpaceId(source.getWorld().getRegistryKey().getValue().toString()),
                                                        new BigInteger(StringArgumentType.getString(context,"x")),new BigInteger(StringArgumentType.getString(context,"y")),
                                                        new BigInteger(StringArgumentType.getString(context,"z")));
                                                TeleportService.teleport(player,target).thenAccept(result -> {
                                                    if (result.ok()) source.sendFeedback(() -> Text.literal("Logical position: " + target.displayX()+" "+target.displayY()+" "+target.displayZ()),false);
                                                    else source.sendError(Text.literal(result.message()));
                                                });
                                                return 1;
                                            } catch (IllegalArgumentException invalid) {
                                                source.sendError(Text.literal("Use three integer logical coordinates: " + invalid.getMessage()));
                                                return 0;
                                            }
                                        })))))));
    }
}
