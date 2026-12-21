package dev.kyoki.unbound.review;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.gameplay.LogicalMaps;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.FilledMapItem;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Opt-in after the measured flight has finished. Exercise the key, slider, both packet directions and reopening. */
final class MapAltitudeReplay {
    private final long start = System.nanoTime();
    private final boolean previousPause;
    private int step;
    private int lastStep = -1;

    MapAltitudeReplay(MinecraftClient client, boolean previousPause) {
        this.previousPause = previousPause;
        var server = client.getServer();
        server.execute(() -> {
            var player = server.getPlayerManager().getPlayerList().get(0);
            var map = FilledMapItem.createMap(player.getServerWorld(), player.getBlockX(), player.getBlockZ(), (byte)0, true, false);
            player.getInventory().setStack(player.getInventory().selectedSlot, map);
        });
    }

    void advance(MinecraftClient client) {
        if (step != lastStep) {
            lastStep = step;
            dev.kyoki.unbound.Unbound.LOGGER.info("UNBOUND_MAP_REPLAY step={} focused={} screen={}",
                    step, client.isWindowFocused(), client.currentScreen);
        }
        if (System.nanoTime() - start > TimeUnit.MINUTES.toNanos(3)) throw new IllegalStateException("Map replay timed out at " + step);
        if (client.player == null || LogicalMaps.heldId(client.player) == null) return;
        Screen screen = client.currentScreen;
        if (step % 2 == 0) {
            if (screen != null) return;
            KeyBinding.onKeyPressed(InputUtil.fromKeyCode(GLFW.GLFW_KEY_M, 0));
            step++;
            return;
        }
        if (screen == null || !screen.getTitle().getString().equals(Text.translatable("unbound.map.title").getString())) return;
        if (screen.shouldPause()) throw new IllegalStateException("Map controls pause the game");
        if (step == 1) {
            checkHeight(screen, 200);
            holdEdge(screen, true, 206);
            click(screen, Text.translatable("unbound.map.ground"));
            holdEdge(screen, false, 54);
            click(screen, Text.translatable("unbound.map.ground"));
            click(screen, Text.translatable("unbound.map.higher"));
            var slider = slider(screen);
            double x = slider.getX() + slider.getWidth() / 2.0, y = slider.getY() + 10;
            if (!slider.mouseClicked(x, y, 0)) throw new IllegalStateException("Map slider rejected input");
            slider.mouseReleased(x, y, 0);
            checkHeight(screen, 270);
        } else if (step == 3) {
            checkHeight(screen, 270);
            click(screen, Text.translatable("unbound.map.track"));
        } else if (step == 5) {
            checkHeight(screen, client.player.getBlockY());
            screen.keyPressed(GLFW.GLFW_KEY_UP, 0, 0);
            for (int i = 0; i < 12; i++) screen.tick();
            screen.keyReleased(GLFW.GLFW_KEY_UP, 0, 0);
            checkHeight(screen, client.player.getBlockY() + 7);
            click(screen, Text.translatable("unbound.map.ground"));
            checkHeight(screen, 200);
        } else {
            checkHeight(screen, 200);
            click(screen, ScreenTexts.CANCEL);
            try {
                AtomicFiles.write(client.runDirectory.toPath().resolve("map-result.txt"),
                        "PASS held map, M, default 200, higher slider 270, reopen 270, tracking, held up, ground, reopen 200\n");
            } catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
            client.options.pauseOnLostFocus = previousPause;
            client.scheduleStop();
            return;
        }
        click(screen, ScreenTexts.DONE);
        step++;
    }

    private static void holdEdge(Screen screen, boolean right, int expected) {
        var slider = slider(screen);
        double x = slider.getX() + (right ? slider.getWidth() - 2 : 2), y = slider.getY() + 10;
        if (!screen.mouseClicked(x, y, 0)) throw new IllegalStateException("Map slider edge rejected input");
        for (int i = 0; i < 12; i++) screen.tick();
        screen.mouseReleased(x, y, 0);
        checkHeight(screen, expected);
        for (int i = 0; i < 12; i++) screen.tick();
        checkHeight(screen, expected);
    }

    private static SliderWidget slider(Screen screen) {
        return screen.children().stream().filter(SliderWidget.class::isInstance).map(SliderWidget.class::cast).findFirst().orElseThrow();
    }

    private static void checkHeight(Screen screen, int value) {
        var text = slider(screen).getMessage().getString();
        if (!text.equals(Text.translatable("unbound.map.height", value).getString()))
            throw new IllegalStateException("Expected Y " + value + ", got " + text);
    }

    private static void click(Screen screen, Text text) {
        screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                .filter(button -> button.active && button.getMessage().getString().equals(text.getString()))
                .findFirst().orElseThrow().onPress();
    }
}
