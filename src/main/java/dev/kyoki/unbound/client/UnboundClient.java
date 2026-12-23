package dev.kyoki.unbound.client;

import dev.kyoki.unbound.network.LogicalHudNetworking;
import dev.kyoki.unbound.network.LogicalHudPacket;
import dev.kyoki.unbound.gameplay.LogicalCompasses;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.network.HudPageTransport;
import dev.kyoki.unbound.network.HudPageReceiverWorker;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.item.CompassAnglePredicateProvider;
import net.minecraft.client.item.ModelPredicateProviderRegistry;
import net.minecraft.item.CompassItem;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.HeightLimitView;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Client-only exact logical HUD and the permission-free hold-to-confirm escape key. */
public final class UnboundClient implements ClientModInitializer {
    private static final int UNSTICK_HOLD_TICKS = 40;
    private static LogicalHudPacket logicalPosition;
    private static LogicalHudPacket originPosition;
    private static GameplayPosition frameOrigin;
    private static UUID originId;
    private static HudPageTransport.Local localPosition;
    private static HudPageReceiverWorker pages;
    private static UnboundClientSettings settings;
    private static KeyBinding unstick;
    private static KeyBinding inspect;
    private static LogicalHudPacket horizonOwner;
    private static int skyHorizon;
    private static int heldTicks;
    private static boolean sentUnstick;

    public static LogicalHudPacket logicalPosition() { return logicalPosition; }

    /** Handles F3+C independently of whether logical debug rows are displayed. */
    public static boolean copyLogicalPosition(MinecraftClient client) {
        var player = client.player;
        var world = client.world;
        if (player == null || world == null) return false;
        if (!hasCurrentOrigin(client)) {
            if (!"unbound".equals(world.getRegistryKey().getValue().getNamespace())) return false;
            player.sendMessage(Text.literal("Waiting for exact coordinates. Nothing copied."), true);
            return true;
        }
        var pos = player.getPos();
        var target = originPosition.position().offset(
                new dev.kyoki.unbound.spatial.PhysicalPosition(pos.x, pos.y, pos.z));
        CoordinateClipboard.SHARED.copy(target, CoordinateClipboard.XYZ, Util.getIoWorkerExecutor(), client,
                () -> client.player == player && client.world == world, client.keyboard::setClipboard,
                client.keyboard::getClipboard).whenCompleteAsync((length, failure) -> {
                    if (client.player == player && client.world == world)
                        player.sendMessage(Text.literal(failure != null ? "Could not verify coordinate copy. Do not paste."
                                : length > 256 ? "Exact command copied. Use I → Paste for long commands."
                                : "Exact teleport command copied."), true);
                }, client);
        return true;
    }

    public static boolean showLogicalF3(MinecraftClient client) {
        return settings != null && settings.logicalF3() && client.world != null && !client.hasReducedDebugInfo()
                && "unbound".equals(client.world.getRegistryKey().getValue().getNamespace());
    }

    public static GameplayPosition debugOrigin(MinecraftClient client) {
        return hasCurrentOrigin(client) ? frameOrigin : null;
    }

    public static GameplayPosition debugCameraOrigin(MinecraftClient client) {
        if (!hasCurrentOrigin(client)) return null;
        return client.getCameraEntity() == client.player ? originPosition.position() : frameOrigin;
    }

    private static boolean hasCurrentOrigin(MinecraftClient client) {
        if (originPosition == null || localPosition == null || !localPosition.origin().equals(originId) || client.world == null)
            return false;
        return originPosition.position().space().value().equals(client.world.getRegistryKey().getValue().toString());
    }

    /** Vanilla draws a black lower sky below sea level. The horizon follows the same logical Y in every frame. */
    public static double skyHorizon(HeightLimitView world, double vanilla) {
        var client = MinecraftClient.getInstance();
        var origin = debugOrigin(client);
        if (world != client.world || origin == null || vanilla == world.getBottomY()) return vanilla;
        if (horizonOwner != originPosition) {
            skyHorizon = ExactInteger.of((int)vanilla).subtract(origin.y().absoluteBlock())
                    .max(ExactInteger.of(world.getBottomY() - 1)).min(ExactInteger.of(world.getTopY() + 1)).intValueExact();
            horizonOwner = originPosition;
        }
        return skyHorizon;
    }

    @Override public void onInitializeClient() {
        settings = new UnboundClientSettings(FabricLoader.getInstance().getConfigDir().resolve("unbound-client.properties"));
        UnboundSettingsScreen.register(settings);
        MapAltitudeScreen.register();
        CoordinatePasteClient.register();
        pages=new HudPageReceiverWorker(new HudPageTransport.Receiver(new PagedValueStore(MinecraftClient.getInstance().runDirectory.toPath().resolve("unbound-hud-pages"))), net.minecraft.util.Util.getIoWorkerExecutor());
        ClientPlayNetworking.registerGlobalReceiver(LogicalHudNetworking.CHANNEL, (client, handler, buffer, response) -> {
            var received=HudPageTransport.Local.read(buffer);
            client.execute(()->{if(client.getNetworkHandler()!=handler)return;localPosition=received;if(!received.origin().equals(originId))logicalPosition=null;updatePosition();});
        });
        ClientPlayNetworking.registerGlobalReceiver(LogicalHudNetworking.PAGE,(client,handler,buffer,response)->{
            var received=HudPageTransport.Page.read(buffer);
            client.execute(()->{
                if(localPosition==null||!received.transfer().equals(localPosition.origin()))return;
                pages.accept(received).whenComplete((value,failure)->client.execute(()->{
                    if(client.getNetworkHandler()!=handler||localPosition==null||!received.transfer().equals(localPosition.origin()))return;
                    if(failure!=null){dev.kyoki.unbound.Unbound.LOGGER.error("Logical HUD continuation failed",failure);return;}
                    if (value.isPresent()) {
                        originPosition = value.get();
                        frameOrigin = originPosition.frameOrigin();
                        originId = received.transfer();
                        updatePosition();
                    }
                    var credit=PacketByteBufs.create();credit.writeLong(received.transfer().getMostSignificantBits());credit.writeLong(received.transfer().getLeastSignificantBits());credit.writeLong(received.cursor().getMostSignificantBits());credit.writeLong(received.cursor().getLeastSignificantBits());ClientPlayNetworking.send(LogicalHudNetworking.ACK,credit);
                }));
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            logicalPosition = null;
            originPosition=null;originId=null;localPosition=null;horizonOwner=null;frameOrigin=null;
            pages.reset().exceptionally(failure->{dev.kyoki.unbound.Unbound.LOGGER.warn("Could not remove temporary logical HUD pages",failure);return null;});
            resetHold();
        });
        unstick = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.unbound.unstick", InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_U, "category.unbound"));
        inspect=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.unbound.coordinates",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_I,"category.unbound"));
        ClientTickEvents.END_CLIENT_TICK.register(UnboundClient::tick);
        HudRenderCallback.EVENT.register(UnboundClient::render);
        ModelPredicateProviderRegistry.register(Items.COMPASS, new Identifier("angle"), new CompassAnglePredicateProvider((world, stack, entity) -> {
            if (LogicalCompasses.hasDirection(stack)) return LogicalCompasses.directionalTarget(world, stack, entity);
            return CompassItem.hasLodestone(stack) ? CompassItem.createLodestonePos(stack.getOrCreateNbt()) : CompassItem.createSpawnPos(world);
        }));
        ModelPredicateProviderRegistry.register(Items.RECOVERY_COMPASS, new Identifier("angle"), new CompassAnglePredicateProvider((world, stack, entity) -> {
            if (!(entity instanceof net.minecraft.entity.player.PlayerEntity player)) return null;
            if (LogicalCompasses.hasDirection(stack)) return LogicalCompasses.directionalTarget(world, stack, entity);
            return player.getLastDeathPos().orElse(null);
        }));
    }

    private static void updatePosition(){
        if(localPosition==null||originPosition==null||!localPosition.origin().equals(originId))return;
        var origin=originPosition.position();
        logicalPosition=new LogicalHudPacket(origin.offset(new dev.kyoki.unbound.spatial.PhysicalPosition(localPosition.x(),localPosition.y(),localPosition.z())));
    }

    private static void tick(MinecraftClient client) {
        MapAltitudeScreen.poll(client);
        while(inspect.wasPressed())if(client.player!=null&&client.currentScreen==null&&logicalPosition!=null
                && hasCurrentOrigin(client))client.setScreen(new CoordinateInspectorScreen(logicalPosition.position()));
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
        if (settings.coordinateOverlay() && logicalPosition != null
                && logicalPosition.position().space().value().equals(client.world.getRegistryKey().getValue().toString())) {
            int characters=Math.max(12,(context.getScaledWindowWidth()-12)/Math.max(1,client.textRenderer.getWidth("0")));
            for(String line:logicalPosition.displayLines(characters))lines.add(client.textRenderer.trimToWidth(line,context.getScaledWindowWidth()-12));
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
