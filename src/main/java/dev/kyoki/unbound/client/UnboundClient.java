package dev.kyoki.unbound.client;

import dev.kyoki.unbound.network.LogicalHudNetworking;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalCompasses;
import dev.kyoki.unbound.spatial.LogicalDirection;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.item.CompassAnglePredicateProvider;
import net.minecraft.client.item.ModelPredicateProviderRegistry;
import net.minecraft.item.CompassItem;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Client-only exact logical HUD and the permission-free hold-to-confirm escape key. */
public final class UnboundClient implements ClientModInitializer {
    private static final int UNSTICK_HOLD_TICKS = 40;
    private static LogicalHudPacket logicalPosition;
    private static KeyBinding unstick;
    private static int heldTicks;
    private static boolean sentUnstick;

    public static LogicalHudPacket logicalPosition() { return logicalPosition; }

    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(LogicalHudNetworking.CHANNEL, (client, handler, buffer, response) -> {
            var received = LogicalHudPacket.read(buffer);
            client.execute(() -> logicalPosition = received);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            logicalPosition = null;
            resetHold();
        });
        unstick = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.unbound.unstick", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_U, "category.unbound"));
        ClientTickEvents.END_CLIENT_TICK.register(UnboundClient::tick);
        HudRenderCallback.EVENT.register(UnboundClient::render);
        ModelPredicateProviderRegistry.register(Items.COMPASS, new Identifier("angle"), new CompassAnglePredicateProvider((world, stack, entity) -> {
            if (logicalPosition != null && stack.hasNbt() && stack.getNbt().contains(LogicalCompasses.TARGET, NbtElement.BYTE_ARRAY_TYPE)
                    && logicalPosition.position().space().value().equals(world.getRegistryKey().getValue().toString())) {
                var target = GameplayAnchors.decode(stack.getNbt().getByteArray(LogicalCompasses.TARGET));
                if (!target.space().equals(logicalPosition.position().space())) return null;
                var direction = LogicalDirection.toBlockCenter(logicalPosition.position(), target);
                // Native compass interpolation consumes this bounded directional surrogate, never a logical radius.
                return GlobalPos.create(world.getRegistryKey(), BlockPos.ofFloored(entity.getX() + direction.x() * 4096,
                        entity.getY(), entity.getZ() + direction.z() * 4096));
            }
            return CompassItem.hasLodestone(stack) ? CompassItem.createLodestonePos(stack.getOrCreateNbt()) : CompassItem.createSpawnPos(world);
        }));
    }

    private static void tick(MinecraftClient client) {
        if (client.player == null || client.currentScreen != null || !unstick.isPressed()) { resetHold(); return; }
        if (!sentUnstick && ++heldTicks >= UNSTICK_HOLD_TICKS) {
            client.player.networkHandler.sendChatCommand("unbound unstick");
            sentUnstick = true;
        }
    }

    private static void resetHold() { heldTicks = 0; sentUnstick = false; }

    private static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null || client.options.hudHidden) return;
        List<String> lines = new ArrayList<>();
        if (logicalPosition != null && logicalPosition.position().space().value().equals(client.world.getRegistryKey().getValue().toString())) {
            for (String line : logicalPosition.displayLines()) {
                String remainder = line;
                while (!remainder.isEmpty()) {
                    String visible = client.textRenderer.trimToWidth(remainder, context.getScaledWindowWidth() - 12);
                    if (visible.isEmpty()) break;
                    lines.add(visible);
                    remainder = remainder.substring(visible.length());
                }
            }
        }
        if (heldTicks > 0 && !sentUnstick) lines.add("Hold " + unstick.getBoundKeyLocalizedText().getString() + " to unstick: " + heldTicks * 100 / UNSTICK_HOLD_TICKS + "%");
        int y = Math.max(4, context.getScaledWindowHeight() - 68 - lines.size() * 10);
        for (String line : lines) {
            context.fill(2, y - 1, 7 + client.textRenderer.getWidth(line), y + 9, 0x88000000);
            context.drawTextWithShadow(client.textRenderer, line, 4, y, 0xE9E2FF);
            y += 10;
        }
    }
}
