package dev.kyoki.unbound.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** P0.4: /unbound unstick kills the caller, works with no operator permission, and has a per-player cooldown. */
public class UnstickGameTest implements FabricGameTest {
    private static final String COMMAND = "unbound unstick";

    private static int run(MinecraftServer server, ServerPlayerEntity player) {
        return server.getCommandManager().executeWithPrefix(player.getCommandSource(), COMMAND);
    }

    private static void cleanup(MinecraftServer server, ServerPlayerEntity... players) {
        for (ServerPlayerEntity p : players) {
            server.getPlayerManager().remove(p);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void unstickKillsCaller(TestContext context) {
        if (RebaseHarness.skip(context, "unstickKillsCaller")) return;
        MinecraftServer server = context.getWorld().getServer();
        ServerPlayerEntity caller = context.createMockCreativeServerPlayerInWorld();
        ServerPlayerEntity bystander = context.createMockCreativeServerPlayerInWorld();
        context.assertTrue(caller.isAlive() && bystander.isAlive(), "both players start alive");

        int result = run(server, caller);

        context.assertTrue(result == 1, "command should succeed, returned " + result);
        context.assertTrue(caller.isDead(), "caller must be dead (creative mode must not protect them)");
        context.assertTrue(bystander.isAlive(), "unstick must never affect anyone else");
        cleanup(server, caller, bystander);
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void unstickWorksWithoutCheats(TestContext context) {
        if (RebaseHarness.skip(context, "unstickWorksWithoutCheats")) return;
        MinecraftServer server = context.getWorld().getServer();
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        ServerCommandSource source = player.getCommandSource();

        context.assertFalse(server.getPlayerManager().isOperator(player.getGameProfile()), "mock player must not be an operator");
        context.assertFalse(source.hasPermissionLevel(1), "mock player must have permission level 0");

        int result = server.getCommandManager().executeWithPrefix(source, COMMAND);

        context.assertTrue(result == 1, "level-0 player must be able to unstick, returned " + result);
        context.assertTrue(player.isDead(), "player must be dead");
        cleanup(server, player);
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void unstickCooldown(TestContext context) {
        if (RebaseHarness.skip(context, "unstickCooldown")) return;
        MinecraftServer server = context.getWorld().getServer();
        ServerPlayerEntity first = context.createMockCreativeServerPlayerInWorld();
        ServerPlayerEntity other = context.createMockCreativeServerPlayerInWorld();

        int firstUse = run(server, first);
        int secondUse = run(server, first);
        int otherUse = run(server, other);

        context.assertTrue(firstUse == 1, "first use should succeed, returned " + firstUse);
        context.assertTrue(secondUse == 0, "second use inside the cooldown must be refused, returned " + secondUse);
        context.assertTrue(otherUse == 1, "cooldown is per player; other player should succeed, returned " + otherUse);
        cleanup(server, first, other);
        context.complete();
    }
}
