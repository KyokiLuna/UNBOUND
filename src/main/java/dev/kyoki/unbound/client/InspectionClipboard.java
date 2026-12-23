package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;

/** Capture the selected native position before a server data query can observe a later tick. */
public final class InspectionClipboard {
    private InspectionClipboard() { }

    public static boolean copy(MinecraftClient client, boolean allowed, boolean queryServer) {
        var world = client.world;
        var player = client.player;
        if (world == null || player == null) return false;
        var origin = UnboundClient.debugOrigin(client);
        if (origin == null) {
            if (!"unbound".equals(world.getRegistryKey().getValue().getNamespace())) return false;
            player.sendMessage(Text.literal("Waiting for exact coordinates. Nothing copied."), true);
            return true;
        }
        var hit = client.crosshairTarget;
        if (hit == null || hit.getType() == HitResult.Type.MISS || player.hasReducedDebugInfo()) return true;
        var connection = player.networkHandler;
        var ticket = CoordinateClipboard.SHARED.query();
        BooleanSupplier current = () -> client.world == world && client.player == player
                && client.getNetworkHandler() == connection && UnboundClient.debugOrigin(client) == origin
                && !player.hasReducedDebugInfo() && (!allowed || player.hasPermissionLevel(2));
        if (hit instanceof BlockHitResult block) {
            var pos = block.getBlockPos().toImmutable();
            var state = world.getBlockState(pos);
            var point = origin.offset(new PhysicalPosition(pos.getX(), pos.getY(), pos.getZ()));
            String action = "setblock ~ ~ ~ " + BlockArgumentParser.stringifyBlockState(state);
            Consumer<NbtCompound> ready = nbt -> {
                if (!ticket.getAsBoolean() || !current.getAsBoolean() || world.getBlockState(pos) != state) return;
                publish(client, point, action + (nbt == null ? "" : nbt.toString()), current);
            };
            if (!allowed) ready.accept(null);
            else if (queryServer) connection.getDataQueryHandler().queryBlockNbt(pos, ready);
            else {
                var blockEntity = world.getBlockEntity(pos);
                ready.accept(blockEntity == null ? null : blockEntity.createNbt());
            }
        } else if (hit instanceof EntityHitResult selected) {
            var entity = selected.getEntity();
            int id = entity.getId();
            var pos = entity.getPos();
            var point = origin.offset(new PhysicalPosition(pos.x, pos.y, pos.z));
            var type = Registries.ENTITY_TYPE.getId(entity.getType()).toString();
            Consumer<NbtCompound> ready = nbt -> {
                if (!ticket.getAsBoolean() || !current.getAsBoolean() || world.getEntityById(id) != entity) return;
                publish(client, point, entityAction(type, nbt), current);
            };
            if (!allowed) ready.accept(null);
            else if (queryServer) connection.getDataQueryHandler().queryEntityNbt(id, ready);
            else ready.accept(entity.writeNbt(new NbtCompound()));
        }
        return true;
    }

    static String entityAction(String type, NbtCompound nbt) {
        String action = "summon " + type + " ~ ~ ~";
        if (nbt == null) return action;
        var data = nbt.copy();
        data.remove("UUID");
        data.remove("Pos");
        data.remove("Dimension");
        return action + " " + data;
    }

    private static void publish(MinecraftClient client, GameplayPosition point, String action, BooleanSupplier current) {
        CoordinateClipboard.SHARED.publish(() -> CoordinateText.inspect(point, action), Util.getIoWorkerExecutor(),
                client, current, client.keyboard::setClipboard, client.keyboard::getClipboard)
                .whenCompleteAsync((length, failure) -> {
                    if (!current.getAsBoolean()) return;
                    String message = failure != null ? "Could not verify inspection copy. Do not paste."
                            : length > 256 ? "Inspection exceeds chat length. I → Paste reads the position only."
                            : "Copied exact inspection command.";
                    client.player.sendMessage(Text.literal(message), true);
                }, client);
    }
}
