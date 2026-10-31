package dev.kyoki.unbound.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

/** {@code /unbound frame} shows the live frame; {@code /unbound rebase <sectorsX> <sectorsZ> [slabs]} moves it (operators). */
public final class FrameCommand {
    private FrameCommand() { }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
    }

    static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("unbound")
                .then(CommandManager.literal("frame").executes(ctx -> show(ctx.getSource())))
                .then(CommandManager.literal("rebase").requires(s -> s.hasPermissionLevel(2))
                        .then(CommandManager.argument("sectorsX", IntegerArgumentType.integer())
                                .then(CommandManager.argument("sectorsZ", IntegerArgumentType.integer())
                                        .executes(ctx -> rebase(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "sectorsX"), IntegerArgumentType.getInteger(ctx, "sectorsZ"), 0))
                                        .then(CommandManager.argument("slabs", IntegerArgumentType.integer())
                                                .executes(ctx -> rebase(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "sectorsX"),
                                                        IntegerArgumentType.getInteger(ctx, "sectorsZ"), IntegerArgumentType.getInteger(ctx, "slabs"))))))));
    }

    private static int show(ServerCommandSource source) {
        ServerWorld world = source.getWorld();
        var frame = RebaseEngine.of(source.getServer()).frameOf(world);
        if (frame == null) { source.sendError(Text.literal("This dimension is not an UNBOUND dimension.")); return 0; }
        FrameState s = frame.state();
        source.sendFeedback(() -> Text.literal("Frame of " + world.getRegistryKey().getValue() + ": sector (" + s.origin().sectorX() + ", " + s.origin().sectorZ()
                + "), Y origin " + s.originYBlocks() + (s.isZero() ? " (origin)" : "")), false);
        return 1;
    }

    private static int rebase(ServerCommandSource source, int sx, int sz, int slabs) {
        ServerWorld world = source.getWorld();
        var future = RebaseEngine.of(source.getServer()).request(world, sx, sz, slabs);
        source.sendFeedback(() -> Text.literal("Rebasing: sectors (" + sx + ", " + sz + "), slabs " + slabs + ". You will be parked briefly."), true);
        future.thenAccept(r -> source.getServer().execute(() -> {
            if (r.ok()) source.sendFeedback(() -> Text.literal("Rebase complete."), true);
            else source.sendError(Text.literal("Rebase did not happen: " + r.message()));
        }));
        return 1;
    }
}
