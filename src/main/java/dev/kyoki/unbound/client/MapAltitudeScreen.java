package dev.kyoki.unbound.client;

import dev.kyoki.unbound.gameplay.AltitudeHold;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import dev.kyoki.unbound.gameplay.MapAltitude;
import dev.kyoki.unbound.network.MapAltitudeNetworking;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** One native slider. All heights are offsets in the chart's original vertical slice. */
final class MapAltitudeScreen extends Screen {
    private static KeyBinding key;
    private final int id, min, max, holder;
    private final AltitudeHold hold = new AltitudeHold();
    private int heldKey = -1;
    private boolean tracking;
    private HeightSlider slider;
    private ButtonWidget follow;
    private int heightY, start;

    private MapAltitudeScreen(int id, int selected, boolean tracking, int holder, int min, int max) {
        super(Text.translatable("unbound.map.title"));
        this.id = id;
        this.min = min;
        this.max = max;
        this.holder = holder;
        this.tracking = tracking;
        heightY = tracking ? holder : selected;
        start = MapAltitude.first(heightY, min, max);
    }

    static void register() {
        key = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.unbound.map_altitude",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, "category.unbound"));
        ClientPlayNetworking.registerGlobalReceiver(MapAltitudeNetworking.CHANNEL, (client, handler, buffer, response) -> {
            if (buffer.readableBytes() != 21) return;
            int id = buffer.readInt(), selected = buffer.readInt();
            boolean tracking = buffer.readBoolean();
            int holder = buffer.readInt(), min = buffer.readInt(), max = buffer.readInt();
            if (min < MapAltitude.MIN || max > MapAltitude.MAX || min > MapAltitude.BASE || max < MapAltitude.DEFAULT
                    || selected < min || selected > max || holder < min || holder > max) return;
            client.execute(() -> {
                if (client.getNetworkHandler() == handler && client.currentScreen == null && client.player != null
                        && Integer.valueOf(id).equals(LogicalMaps.heldId(client.player)))
                    client.setScreen(new MapAltitudeScreen(id, selected, tracking, holder, min, max));
            });
        });
    }

    static void poll(MinecraftClient client) {
        while (key.wasPressed()) {
            if (client.currentScreen != null || client.player == null || client.world == null
                    || !"unbound".equals(client.world.getRegistryKey().getValue().getNamespace())) continue;
            Integer map = LogicalMaps.heldId(client.player);
            if (map != null && ClientPlayNetworking.canSend(MapAltitudeNetworking.CHANNEL))
                send(map, MapAltitudeNetworking.OPEN);
        }
    }

    private static void send(int id, int value) {
        var request = PacketByteBufs.create();
        request.writeInt(id);
        request.writeInt(value);
        ClientPlayNetworking.send(MapAltitudeNetworking.CHANNEL, request);
    }

    // An ordinary pausing screen makes the integrated server save every dimension on open.
    @Override public boolean shouldPause() { return false; }

    @Override public void tick() {
        if (client.player == null || !Integer.valueOf(id).equals(LogicalMaps.heldId(client.player))) {
            close();
            return;
        }
        if (!client.isWindowFocused()) stopRepeat();
        int change = hold.tick();
        if (change != 0) select(heightY + change, false);
    }

    private int end() {
        return Math.min(start < MapAltitude.BASE ? MapAltitude.BASE : max, start + MapAltitude.STEP);
    }

    private Text followLabel() {
        return Text.translatable(tracking ? "unbound.map.tracking" : "unbound.map.track");
    }

    private void select(int height, boolean track) {
        tracking = track;
        heightY = Math.max(min, Math.min(max, height));
        if (heightY < start || heightY > end() || heightY == MapAltitude.DEFAULT)
            start = MapAltitude.first(heightY, min, max);
        slider.refresh();
        follow.setMessage(followLabel());
    }

    private void stopRepeat() {
        heldKey = -1;
        hold.release();
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key != GLFW.GLFW_KEY_UP && key != GLFW.GLFW_KEY_DOWN) return super.keyPressed(key, scanCode, modifiers);
        if (heldKey != key) {
            heldKey = key;
            int direction = key == GLFW.GLFW_KEY_UP ? 1 : -1;
            select(heightY + direction, false);
            hold.begin(direction);
        }
        return true;
    }

    @Override public boolean keyReleased(int key, int scanCode, int modifiers) {
        if (key != heldKey) return super.keyReleased(key, scanCode, modifiers);
        stopRepeat();
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 0) stopRepeat();
        return super.mouseReleased(x, y, button);
    }

    private final class HeightSlider extends SliderWidget {
        HeightSlider(int x, int y) {
            super(x, y, 152, 20, Text.empty(), 0);
            refresh();
        }
        void refresh() {
            value = (heightY - start) / (double)Math.max(1, end() - start);
            updateMessage();
        }
        @Override protected void updateMessage() { setMessage(Text.translatable("unbound.map.height", heightY)); }
        @Override protected void applyValue() {
            heightY = start + (int)Math.round(value * (end() - start));
            tracking = false;
            follow.setMessage(followLabel());
        }
        private void repeatAtEdge() {
            hold.begin(value <= 0 ? -1 : value >= 1 ? 1 : 0);
        }
        @Override public void onClick(double x, double y) {
            super.onClick(x, y);
            repeatAtEdge();
        }
        @Override protected void onDrag(double x, double y, double dx, double dy) {
            super.onDrag(x, y, dx, dy);
            repeatAtEdge();
        }
        @Override public void onRelease(double x, double y) {
            stopRepeat();
            super.onRelease(x, y);
        }
    }

    @Override protected void init() {
        stopRepeat();
        int x = width / 2 - 124, y = height / 2 - 26;
        slider = addDrawableChild(new HeightSlider(x, y));
        follow = addDrawableChild(ButtonWidget.builder(followLabel(),
                b -> select(tracking ? heightY : holder, !tracking)).dimensions(x + 158, y, 90, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("unbound.map.lower"),
                b -> select(start - 1, false)).dimensions(x, y + 36, 78, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("unbound.map.ground"),
                b -> select(MapAltitude.DEFAULT, false)).dimensions(x + 85, y + 36, 78, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("unbound.map.higher"),
                b -> select(end() + 1, false)).dimensions(x + 170, y + 36, 78, 20).build());
        addDrawableChild(ButtonWidget.builder(ScreenTexts.CANCEL, b -> close()).dimensions(x, y + 64, 120, 20).build());
        addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, b -> {
            send(id, tracking ? MapAltitude.TRACK : heightY);
            close();
        }).dimensions(x + 128, y + 64, 120, 20).build());
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        int y = height / 2 - 26;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, y - 38, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("unbound.map.band", MapAltitude.lower(heightY, min), heightY),
                width / 2, y - 19, 0xC0C0C0);
        String last = Integer.toString(end());
        context.drawTextWithShadow(textRenderer, Integer.toString(start), width / 2 - 124, y + 22, 0xDDDDDD);
        context.drawTextWithShadow(textRenderer, last, width / 2 + 28 - textRenderer.getWidth(last), y + 22, 0xDDDDDD);
        super.render(context, mouseX, mouseY, delta);
    }
}
