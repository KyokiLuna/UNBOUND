package dev.kyoki.unbound.review;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.client.CoordinateInspectorScreen;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFWNativeX11;

/** Opt-in only on a verified disposable X server. Drive native keys, rendered controls and integrated travel. */
final class ClipboardReplay {
    private final GameplayPosition initial, target, adjusted;
    private final BlockPos floor;
    private int stage, logged = -1;
    private long since;
    private Process keys;
    private boolean stopped;
    private volatile boolean exactOnServer;
    private String copy;

    ClipboardReplay(GameplayPosition initial, BlockPos floor) {
        this.initial = initial;
        this.floor = floor;
        target = new GameplayPosition(initial.space(), initial.x(), initial.y(),
                LogicalAxis.ofBlock(initial.z().absoluteBlock(), ExactDecimal.parse("0." + "12".repeat(2200))));
        adjusted = new GameplayPosition(target.space(),
                LogicalAxis.ofBlock(target.x().absoluteBlock(), ExactDecimal.parse("0.625")), target.y(), target.z());
        require(!adjusted.equals(target), "Single-axis replay needs a distinct X");
    }

    private static void require(boolean check, String message) {
        if (!check) throw new IllegalStateException(message);
    }

    private void press(MinecraftClient game, String shortcut) throws IOException {
        String display = System.getenv("UNBOUND_XVFB_DISPLAY");
        require(display != null && display.matches(":[0-9]+") && display.equals(System.getenv("DISPLAY"))
                && System.getenv("WAYLAND_DISPLAY") == null, "Private display required");
        long pid = Long.parseLong(System.getenv("UNBOUND_XVFB_PID"));
        require(ProcessHandle.of(pid).orElseThrow().info().command().orElseThrow().endsWith("/Xvfb"),
                "Display server exited");
        long window = GLFWNativeX11.glfwGetX11Window(game.getWindow().getHandle());
        keys = new ProcessBuilder("xdotool", "windowfocus", Long.toString(window),
                "key", "--delay", "80", shortcut).inheritIO().start();
    }

    private static void click(Screen screen, String label) {
        var button = screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                .filter(b -> b.active && b.getMessage().getString().equals(label)).findFirst().orElseThrow();
        int x = button.getX() + button.getWidth() / 2;
        int y = button.getY() + button.getHeight() / 2;
        require(screen.mouseClicked(x, y, 0), "Click failed for " + label);
        screen.mouseReleased(x, y, 0);
    }

    void advance(MinecraftClient game) {
        if (stopped) return;
        try {
            if (stage != logged) {
                logged = stage;
                since = System.nanoTime();
                Unbound.LOGGER.info("UNBOUND_CLIPBOARD step={} screen={}", stage, game.currentScreen);
            }
            require(System.nanoTime() - since < TimeUnit.SECONDS.toNanos(45), "Timeout at step " + stage);
            if (keys != null) {
                if (keys.isAlive()) return;
                require(keys.exitValue() == 0, "Native key input failed");
                keys = null;
            }
            var screen = game.currentScreen;
            switch (stage) {
                case 0 -> press(game, "F3+c");
                case 1 -> {
                    String value = game.keyboard.getClipboard();
                    if (value.isEmpty()) return;
                    require(CoordinateText.command(initial).equals(value), "F3+C lost the logical position");
                    game.player.setPitch(90);
                }
                case 2 -> {
                    if (!(game.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                            || !floor.equals(hit.getBlockPos())) return;
                    press(game, "F3+i");
                }
                case 3 -> {
                    String value = game.keyboard.getClipboard();
                    if (value.equals(CoordinateText.command(initial))) return;
                    var point = UnboundClient.debugOrigin(game).offset(new PhysicalPosition(floor.getX(), floor.getY(), floor.getZ()));
                    require(value.equals(CoordinateText.inspect(point, "setblock ~ ~ ~ minecraft:stone_bricks"))
                            && CoordinateText.paste(value, initial, 0).equals(point), "F3+I lost the floor position or state");
                    press(game, "i");
                }
                case 4 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    click(screen, "Paste");
                }
                case 5 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(screen.getTitle().getString().contains("position only"), "Inspection action was not isolated");
                    click(screen, "Cancel");
                }
                case 6 -> {
                    require(screen instanceof CoordinateInspectorScreen, "Cancellation lost inspector");
                    click(screen, "Z");
                    click(screen, "Copy axis");
                }
                case 7 -> {
                    if (!game.keyboard.getClipboard().equals(CoordinateText.quotedAxis(initial, 2))) return;
                    click(screen, "Copy XYZ");
                }
                case 8 -> {
                    if (!game.keyboard.getClipboard().equals(CoordinateText.command(initial))) return;
                    copy = CoordinateText.command(target);
                    require(copy.length() > 65536, "Missing long argument");
                    game.keyboard.setClipboard(copy);
                    require(copy.equals(game.keyboard.getClipboard()), "Clipboard truncated paste");
                    click(screen, "Paste");
                }
                case 9 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(UnboundClient.logicalPosition().position().equals(initial), "Movement before confirmation");
                    click(screen, "Teleport");
                }
                case 10, 15 -> {
                    var expected = stage == 10 ? target : adjusted;
                    if (screen != null || UnboundClient.logicalPosition() == null
                            || !expected.equals(UnboundClient.logicalPosition().position())) return;
                    exactOnServer = false;
                    var server = game.getServer();
                    server.execute(() -> {
                        var player = server.getPlayerManager().getPlayerList().get(0);
                        exactOnServer = expected.equals(TeleportService.position(player)) && !TeleportService.hasPending(player);
                    });
                }
                case 11, 16 -> {
                    if (!exactOnServer) return;
                    press(game, "i");
                }
                case 12 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    game.keyboard.setClipboard("awaiting exact copy");
                    click(screen, "Copy XYZ");
                }
                case 13 -> {
                    String value = game.keyboard.getClipboard();
                    if ("awaiting exact copy".equals(value)) return;
                    require(copy.equals(value) && target.equals(CoordinateText.paste(value, initial, 0)),
                            "Exact post-travel copy failed");
                    String axis = CoordinateText.quotedAxis(adjusted, 0);
                    game.keyboard.setClipboard(axis);
                    require(axis.equals(game.keyboard.getClipboard()), "X argument changed before paste");
                    click(screen, "X");
                    click(screen, "Paste");
                    // Parsing runs on a worker. Selection must be fixed at click time.
                    if (game.currentScreen == screen) click(screen, "Y");
                }
                case 14 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(screen.getTitle().getString().contains("Replace X"), "Paste followed a later selection");
                    require(UnboundClient.logicalPosition().position().equals(target), "Axis changed before confirmation");
                    click(screen, "Teleport");
                }
                case 17 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    game.keyboard.setClipboard("awaiting exact axis");
                    click(screen, "Z");
                    click(screen, "Copy axis");
                    click(screen, "X");
                }
                case 18 -> {
                    String value = game.keyboard.getClipboard();
                    if ("awaiting exact axis".equals(value)) return;
                    require(value.length() > 65536 && CoordinateText.quotedAxis(adjusted, 2).equals(value)
                            && target.equals(CoordinateText.paste(value, initial, 2)),
                            "X-only travel or later selection changed the long Z");
                    finish(game, "PASS F3+C, F3+I, inspector cancellation, axis, XYZ, confirmed travel, server and HUD, "
                            + copy.length() + " characters copied back, X replacement preserved " + value.length() + "-character Z");
                }
                default -> throw new IllegalStateException("Unexpected clipboard stage");
            }
            stage++;
        } catch (Exception failure) {
            Unbound.LOGGER.error("Clipboard replay failed", failure);
            finish(game, "FAIL step=" + stage + " " + failure);
        }
    }

    private void finish(MinecraftClient game, String result) {
        stopped = true;
        Unbound.LOGGER.info("UNBOUND_CLIPBOARD {}", result);
        try { AtomicFiles.write(game.runDirectory.toPath().resolve("clipboard-result.txt"), result + "\n"); }
        catch (IOException error) { Unbound.LOGGER.error("Cannot write clipboard result", error); }
        game.scheduleStop();
    }
}
