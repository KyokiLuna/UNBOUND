package dev.kyoki.unbound.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.CoordinateText;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Resolve an F3+I copy against the live frame. Never move the frame or round a target to make it fit. */
public final class InspectCommand {
    private InspectCommand() { }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                CommandManager.literal("unbound")
                        .then(CommandManager.literal("inspect").requires(source -> source.hasPermissionLevel(2))
                                .then(CommandManager.argument("x", StringArgumentType.string())
                                        .then(CommandManager.argument("y", StringArgumentType.string())
                                                .then(CommandManager.argument("z", StringArgumentType.string())
                                                        .then(CommandManager.argument("action", StringArgumentType.string())
                                                                .executes(InspectCommand::execute))))))));
    }

    private static int execute(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        var source = context.getSource();
        var world = source.getWorld();
        var engine = RebaseEngine.of(source.getServer());
        var frame = engine.frameOf(world);
        if (!source.hasPermissionLevel(2)
                || !RebaseEngine.isUnbound(world) || frame == null || engine.anyBusy()) {
            source.sendError(Text.literal("Requires a stable UNBOUND frame and a block or entity inspection."));
            return 0;
        }
        var state = frame.state();
        String action;
        try {
            action = CoordinateText.parseInspectionAction(StringArgumentType.getString(context, "action"));
        } catch (IllegalArgumentException invalid) {
            source.sendError(Text.literal("Invalid or incomplete inspection action."));
            return 0;
        }
        Vec3d position;
        try {
            var target = CoordinateText.parse(state.space(), StringArgumentType.getString(context, "x"),
                    StringArgumentType.getString(context, "y"), StringArgumentType.getString(context, "z"));
            var local = state.project(target);
            position = new Vec3d(local.x(), local.y(), local.z());
            var block = BlockPos.ofFloored(position);
            if (!state.capture(local.x(), local.y(), local.z()).equals(target)
                    || action.startsWith("setblock ") && (block.getX() != local.x() || block.getY() != local.y()
                    || block.getZ() != local.z()) || world.isOutOfHeightLimit(block) || !world.isChunkLoaded(block)) {
                throw new IllegalArgumentException("Unrepresentable or unloaded inspection");
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            source.sendError(Text.literal("The exact inspection target must be loaded in the current frame."));
            return 0;
        }
        // Vanilla retains authority over the block state, entity type, NBT and command permissions.
        return source.getServer().getCommandManager().getDispatcher().execute(action, source.withPosition(position));
    }
}
