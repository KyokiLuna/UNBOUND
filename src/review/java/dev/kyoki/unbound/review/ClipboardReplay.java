package dev.kyoki.unbound.review;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.client.ClipboardViewProbe;
import dev.kyoki.unbound.client.CoordinateInspectorScreen;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.network.ClipboardCorrectionProbe;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.BackupPromptScreen;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import org.lwjgl.glfw.GLFWNativeX11;

/** Opt-in only on a verified disposable X server. Drive native keys, rendered controls and integrated travel. */
final class ClipboardReplay {
    private final GameplayPosition initial, target, adjusted, end;
    private final java.util.Set<UUID> views = new java.util.HashSet<>();
    private ClientPlayNetworkHandler correctionConnection;
    private int endLength, delayed;
    private PasteDelays delay;
    private final BlockPos floor;
    private final String folder;
    private ConfirmScreen stale;
    private boolean backedUp;
    private ClientPlayNetworkHandler oldConnection;
    private int axisLength, restartedLength;
    private CompletableFuture<Void> authority;
    private int stage, logged = -1;
    private long since;
    private Process keys;
    private boolean stopped;
    private volatile boolean exactOnServer;
    private String copy;
    private ClipboardSelections selections;
    private final String run = System.getProperty("unbound.test.clipboardRun");
    private static final String SERVER = "unbound_server_selection\0\n  \u00a7a";
    private static final String LOCAL = "unbound_local_selection\\u0000\t  \ud83e\udd8a";
    private CompletableFuture<UUID> stand;
    private CompletableFuture<Void> removal;
    private GameplayPosition inspected;
    private InspectionDelays inspection;
    private String retained;
    private int entityId;
    private ArmorStandEntity localStand;
    private BarrelBlockEntity barrel;
    private CompletableFuture<Void> floorUpdate;
    private static final String WAITING = "waiting for latest inspection";

    ClipboardReplay(GameplayPosition initial, BlockPos floor, String folder) {
        this.initial = initial;
        this.floor = floor;
        this.folder = folder;
        target = new GameplayPosition(initial.space(), initial.x(), initial.y(),
                LogicalAxis.ofBlock(initial.z().absoluteBlock(), ExactDecimal.parse("0." + "12".repeat(2200))));
        adjusted = new GameplayPosition(target.space(),
                LogicalAxis.ofBlock(target.x().absoluteBlock(), ExactDecimal.parse("0.625")), target.y(), target.z());
        end = new GameplayPosition(new SpaceId(PortalTravel.END.getValue().toString()), adjusted.x(), adjusted.y(), adjusted.z());
        require(!adjusted.equals(target), "Single-axis replay needs a distinct X");
    }

    private static void require(boolean check, String message) {
        if (!check) throw new IllegalStateException(message);
    }

    private static void requirePrivateDisplay() {
        String display = System.getenv("UNBOUND_XVFB_DISPLAY");
        require(display != null && display.matches(":[0-9]+") && display.equals(System.getenv("DISPLAY"))
                && System.getenv("WAYLAND_DISPLAY") == null, "Private display required");
        long pid = Long.parseLong(System.getenv("UNBOUND_XVFB_PID"));
        require(ProcessHandle.of(pid).orElseThrow().info().command().orElseThrow().endsWith("/Xvfb"),
                "Display server exited");
    }

    private void press(MinecraftClient game, String shortcut) throws IOException {
        requirePrivateDisplay();
        long window = GLFWNativeX11.glfwGetX11Window(game.getWindow().getHandle());
        keys = new ProcessBuilder("xdotool", "windowfocus", Long.toString(window),
                "key", "--delay", "80", shortcut).inheritIO().start();
    }

    static void click(Screen screen, String label) {
        var button = screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                .filter(b -> b.active && b.getMessage().getString().equals(label)).findFirst().orElseThrow();
        int x = button.getX() + button.getWidth() / 2;
        int y = button.getY() + button.getHeight() / 2;
        require(screen.mouseClicked(x, y, 0), "Click failed for " + label);
        screen.mouseReleased(x, y, 0);
    }

    private void prepareEntity(MinecraftClient game) {
        require(game.player.hasPermissionLevel(2), "Inspection needs query permission");
        game.player.setYaw(180);
        game.player.setPitch(0);
        // In reach of the actual survival raycast. All three fractions expose two-decimal rounding.
        var pos = new PhysicalPosition(floor.getX() + 0.53125, floor.getY() + 1.0625, floor.getZ() - 1.625);
        inspected = UnboundClient.debugOrigin(game).offset(pos);
        var server = game.getServer();
        stand = server.submit(() -> {
            var world = server.getPlayerManager().getPlayerList().get(0).getServerWorld();
            var entity = new ArmorStandEntity(world, pos.x(), pos.y(), pos.z());
            entity.setNoGravity(true);
            require(entity.addCommandTag(SERVER) && world.spawnEntity(entity), "Cannot spawn inspection fixture");
            return entity.getUuid();
        });
    }

    private static CompletableFuture<Void> verifyServer(MinecraftClient game, GameplayPosition expected) {
        var server = game.getServer();
        var id = game.player.getUuid();
        return server.submit(() -> {
            var player = server.getPlayerManager().getPlayer(id);
            require(player != null && !TeleportService.hasPending(player)
                    && expected.equals(TeleportService.position(player)), "Wrong authoritative position or pending travel");
        });
    }

    static void verifyEntity(String value, GameplayPosition expected, String tag) throws CommandSyntaxException {
        String summon = "summon minecraft:armor_stand ~ ~ ~ ";
        int start = value.indexOf('"' + summon);
        require(start >= 0, "Expected an armor stand inspection");
        var reader = new StringReader(value.substring(start));
        var action = CoordinateText.parseInspectionAction(reader.readQuotedString());
        require(!reader.canRead() && value.equals(CoordinateText.inspect(expected, action))
                && expected.equals(CoordinateText.paste(value, expected, 0)), "Entity inspection changed the position");
        var nbt = StringNbtReader.parse(action.substring(summon.length()));
        var tags = nbt.getList("Tags", NbtElement.STRING_TYPE);
        require(tags.size() == 1 && tags.getString(0).equals(tag), "Wrong inspection data source for " + tag);
        require(!nbt.contains("UUID") && !nbt.contains("Pos") && !nbt.contains("Dimension"),
                "Native identity or coordinates leaked into summon");
    }

    private boolean lookingAtStand(MinecraftClient game) {
        return game.crosshairTarget instanceof EntityHitResult hit && hit.getEntity().getUuid().equals(stand.join());
    }

    private void holdInspection(MinecraftClient game, InspectionDelays.Hold hold) throws IOException {
        require(lookingAtStand(game), "Lost inspection target");
        inspection = new InspectionDelays(hold);
        press(game, "F3+i");
    }

    private void retired(MinecraftClient game, String reason, int selections, int publications, int writes) {
        inspection.finish(selections, publications, writes);
        require(retained.equals(game.keyboard.getClipboard()), "Stale inspection changed clipboard on " + reason);
        Unbound.LOGGER.info("UNBOUND_CLIPBOARD retired inspection {}", reason);
    }

    // Reuse the removed fixture's network ID locally. No second entity is spawned on the server.
    private ArmorStandEntity bindLocalStand(MinecraftClient game) {
        var entity = new ArmorStandEntity(game.world, floor.getX() + 0.53125,
                floor.getY() + 1.0625, floor.getZ() - 1.625);
        entity.setNoGravity(true);
        entity.setId(entityId);
        game.world.addEntity(entityId, entity);
        require(game.world.getEntityById(entityId) == entity, "Client entity binding failed");
        return entity;
    }

    private boolean lookingAtFloor(MinecraftClient game) {
        return game.crosshairTarget instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && floor.equals(hit.getBlockPos());
    }

    private void changeFloor(MinecraftClient game, boolean installBarrel) {
        var server = game.getServer();
        var player = game.player.getUuid();
        floorUpdate = server.submit(() -> {
            var world = server.getPlayerManager().getPlayer(player).getServerWorld();
            var before = installBarrel ? Blocks.STONE_BRICKS : Blocks.BARREL;
            var after = installBarrel ? Blocks.BARREL : Blocks.STONE_BRICKS;
            require(world.getBlockState(floor).isOf(before)
                    && world.setBlockState(floor, after.getDefaultState()), "Test floor changed unexpectedly");
        });
    }

    private void disconnect(MinecraftClient game) {
        oldConnection = game.getNetworkHandler();
        var server = game.getServer();
        require(server != null && oldConnection != null, "No integrated session");
        game.world.disconnect();
        game.disconnect();
        require(!server.getThread().isAlive() && game.getNetworkHandler() == null
                && UnboundClient.logicalPosition() == null, "Original session did not retire");
        backedUp = false;
        game.setScreen(new TitleScreen());
    }

    private void checkCorrection(MinecraftClient game, boolean correct) {
        var server = game.getServer();
        var id = game.player.getUuid();
        var expected = ClipboardViewProbe.current(game);
        require(expected != null && views.add(expected), "Client reused a retired view");
        var position = UnboundClient.logicalPosition();
        require(position != null && target.equals(position.position()), "Correction moved the client");
        int completed = views.size() - 1;
        authority = server.submit(() -> {
            ClipboardCorrectionProbe.check(server.getPlayerManager().getPlayer(id), target, expected, correct);
            if (completed > 0) Unbound.LOGGER.info("UNBOUND_CLIPBOARD same-pose correction {} acknowledged", completed);
        });
    }

    private static boolean arrived(MinecraftClient game, GameplayPosition expected) {
        var pose = UnboundClient.logicalPosition();
        return game.currentScreen == null && game.getOverlay() == null && game.player != null && game.world != null
                && game.world.getRegistryKey().getValue().toString().equals(expected.space().value())
                && pose != null && expected.equals(pose.position())
                && game.worldRenderer.isRenderingReady(game.player.getBlockPos());
    }

    private static void paste(MinecraftClient game, String command) {
        game.keyboard.setClipboard(command);
        require(command.equals(game.keyboard.getClipboard()), "Clipboard changed before paste");
        click(game.currentScreen, "Paste");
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
                    if (!lookingAtFloor(game)) return;
                    press(game, "F3+i");
                }
                case 3 -> {
                    String value = game.keyboard.getClipboard();
                    if (value.equals(CoordinateText.command(initial))) return;
                    var point = UnboundClient.debugOrigin(game).offset(new PhysicalPosition(floor.getX(), floor.getY(), floor.getZ()));
                    require(value.equals(CoordinateText.inspect(point, "setblock ~ ~ ~ minecraft:stone_bricks"))
                            && CoordinateText.paste(value, initial, 0).equals(point), "F3+I lost the floor position or state");
                    prepareEntity(game);
                }
                case 4 -> {
                    if (!stand.isDone()) return;
                    var id = stand.join();
                    if (!(game.crosshairTarget instanceof EntityHitResult hit) || !hit.getEntity().getUuid().equals(id)) return;
                    require(hit.getEntity().getCommandTags().isEmpty() && hit.getEntity().addCommandTag(LOCAL),
                            "Cannot distinguish local entity from server entity");
                    game.keyboard.setClipboard("waiting for server inspection");
                    press(game, "F3+i");
                }
                case 5 -> {
                    var value = game.keyboard.getClipboard();
                    if (value.equals("waiting for server inspection")) return;
                    verifyEntity(value, inspected, SERVER);
                }
                case 6 -> {
                    require(game.crosshairTarget instanceof EntityHitResult hit
                            && hit.getEntity().getUuid().equals(stand.join()), "Lost inspection fixture");
                    game.keyboard.setClipboard("waiting for local inspection");
                    press(game, "Shift_L+F3+i");
                }
                case 7 -> {
                    var value = game.keyboard.getClipboard();
                    if (value.equals("waiting for local inspection")) return;
                    verifyEntity(value, inspected, LOCAL);
                    game.keyboard.setClipboard(WAITING);
                    holdInspection(game, InspectionDelays.Hold.REPLY);
                    stage = 61;
                    return;
                }
                // Keep the same target and pose. Only the newer local request owns the clipboard.
                case 61, 63 -> {
                    if (!inspection.ready()) return;
                    require(lookingAtStand(game) && WAITING.equals(game.keyboard.getClipboard()),
                            "Inspection escaped before release");
                    press(game, "Shift_L+F3+i");
                }
                case 62 -> {
                    if (inspection.writes == 0) return;
                    retained = game.keyboard.getClipboard();
                    verifyEntity(retained, inspected, LOCAL);
                    inspection.release();
                    retired(game, "reply", 2, 1, 1);
                    game.keyboard.setClipboard(WAITING);
                    holdInspection(game, InspectionDelays.Hold.WRITE);
                }
                case 64 -> {
                    if (inspection.publications < 2) return;
                    require(inspection.writes == 0 && WAITING.equals(game.keyboard.getClipboard()),
                            "New write bypassed the occupied formatter");
                    inspection.release();
                }
                case 65 -> {
                    if (inspection.writes == 0) return;
                    retained = game.keyboard.getClipboard();
                    verifyEntity(retained, inspected, LOCAL);
                    retired(game, "write", 2, 2, 1);
                    holdInspection(game, InspectionDelays.Hold.WRITE);
                }
                case 66 -> {
                    if (!inspection.ready()) return;
                    game.player.setPitch(-70);
                }
                case 67 -> {
                    if (game.crosshairTarget == null || game.crosshairTarget.getType() != HitResult.Type.MISS) return;
                    press(game, "F3+i");
                }
                case 68 -> {
                    if (inspection.selections < 2) return;
                    require(game.crosshairTarget != null && game.crosshairTarget.getType() == HitResult.Type.MISS,
                            "Expected to inspect empty space");
                    inspection.release();
                    retired(game, "miss", 2, 1, 0);
                    game.player.setPitch(0);
                }
                case 69 -> {
                    if (!lookingAtStand(game)) return;
                    entityId = ((EntityHitResult)game.crosshairTarget).getEntity().getId();
                    holdInspection(game, InspectionDelays.Hold.REPLY);
                }
                case 70 -> {
                    if (!inspection.ready()) return;
                    var server = game.getServer();
                    removal = server.submit(() -> {
                        var world = server.getPlayerManager().getPlayerList().get(0).getServerWorld();
                        var entity = world.getEntity(stand.join());
                        require(entity instanceof ArmorStandEntity && entity.getCommandTags().contains(SERVER),
                                "Inspection fixture missing on server");
                        entity.discard();
                    });
                }
                case 71 -> {
                    if (!removal.isDone()) return;
                    removal.join();
                    if (game.world.getEntityById(entityId) != null) return;
                    inspection.release();
                    retired(game, "removed", 1, 0, 0);
                    localStand = bindLocalStand(game);
                }
                case 72 -> {
                    if (!(game.crosshairTarget instanceof EntityHitResult hit) || hit.getEntity() != localStand) return;
                    inspection = new InspectionDelays(InspectionDelays.Hold.WRITE);
                    press(game, "Shift_L+F3+i");
                }
                case 73 -> {
                    if (!inspection.ready()) return;
                    var replacement = bindLocalStand(game);
                    require(localStand.isRemoved() && replacement != localStand, "Same-ID replacement failed");
                    inspection.release();
                    retired(game, "reused-id", 1, 1, 0);
                    replacement.discard();
                    game.player.setPitch(90);
                }
                case 74 -> {
                    if (!lookingAtFloor(game)) return;
                    require(game.world.getBlockState(floor).isOf(Blocks.STONE_BRICKS), "Missing stone floor");
                    inspection = new InspectionDelays(InspectionDelays.Hold.WRITE);
                    press(game, "F3+i");
                }
                case 75 -> {
                    if (!inspection.ready()) return;
                    changeFloor(game, true);
                }
                case 76 -> {
                    if (!floorUpdate.isDone()) return;
                    floorUpdate.join();
                    if (!lookingAtFloor(game) || !game.world.getBlockState(floor).isOf(Blocks.BARREL)
                            || !(game.world.getBlockEntity(floor) instanceof BarrelBlockEntity current)) return;
                    inspection.release();
                    retired(game, "block", 1, 1, 0);
                    barrel = current;
                    inspection = new InspectionDelays(InspectionDelays.Hold.REPLY);
                    press(game, "F3+i");
                }
                case 77 -> {
                    if (!inspection.ready()) return;
                    var state = game.world.getBlockState(floor);
                    require(state.isOf(Blocks.BARREL) && game.world.getBlockEntity(floor) == barrel,
                            "Server update replaced the test barrel early");
                    var replacement = new BarrelBlockEntity(floor, state);
                    game.world.addBlockEntity(replacement);
                    require(game.world.getBlockState(floor) == state && game.world.getBlockEntity(floor) == replacement
                            && barrel.isRemoved(), "Same-state replacement failed");
                    inspection.release();
                    retired(game, "block-entity", 1, 0, 0);
                    changeFloor(game, false);
                }
                case 78 -> {
                    if (!floorUpdate.isDone()) return;
                    floorUpdate.join();
                    if (!game.world.getBlockState(floor).isOf(Blocks.STONE_BRICKS)) return;
                    require(game.world.getBlockEntity(floor) == null, "Barrel survived floor restore");
                    game.player.setPitch(0);
                    stage = 8;
                    return;
                }
                case 8 -> press(game, "i");
                case 9 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    click(screen, "Paste");
                }
                case 10 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(screen.getTitle().getString().contains("position only"), "Inspection action was not isolated");
                    click(screen, "Cancel");
                }
                case 11 -> {
                    require(screen instanceof CoordinateInspectorScreen, "Cancellation lost inspector");
                    click(screen, "Z");
                    click(screen, "Copy axis");
                }
                case 12 -> {
                    if (!game.keyboard.getClipboard().equals(CoordinateText.quotedAxis(initial, 2))) return;
                    click(screen, "Copy XYZ");
                }
                case 13 -> {
                    if (!game.keyboard.getClipboard().equals(CoordinateText.command(initial))) return;
                    copy = CoordinateText.command(target);
                    require(copy.length() > 65536, "Missing long argument");
                    game.keyboard.setClipboard(copy);
                    require(copy.equals(game.keyboard.getClipboard()), "Clipboard truncated paste");
                    click(screen, "Paste");
                }
                case 14 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(UnboundClient.logicalPosition().position().equals(initial), "Movement before confirmation");
                    click(screen, "Teleport");
                }
                case 15, 20 -> {
                    var expected = stage == 15 ? target : adjusted;
                    if (screen != null || UnboundClient.logicalPosition() == null
                            || !expected.equals(UnboundClient.logicalPosition().position())) return;
                    exactOnServer = false;
                    var server = game.getServer();
                    server.execute(() -> {
                        var player = server.getPlayerManager().getPlayerList().get(0);
                        exactOnServer = expected.equals(TeleportService.position(player)) && !TeleportService.hasPending(player);
                    });
                }
                case 16, 21 -> {
                    if (!exactOnServer) return;
                    press(game, "i");
                }
                case 17 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    game.keyboard.setClipboard("awaiting exact copy");
                    click(screen, "Copy XYZ");
                }
                case 18 -> {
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
                case 19 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(screen.getTitle().getString().contains("Replace X"), "Paste followed a later selection");
                    require(UnboundClient.logicalPosition().position().equals(target), "Axis changed before confirmation");
                    click(screen, "Teleport");
                }
                case 22 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    game.keyboard.setClipboard("awaiting exact axis");
                    click(screen, "Z");
                    click(screen, "Copy axis");
                    click(screen, "X");
                }
                case 23 -> {
                    String value = game.keyboard.getClipboard();
                    if ("awaiting exact axis".equals(value)) return;
                    require(value.length() > 65536 && CoordinateText.quotedAxis(adjusted, 2).equals(value)
                            && target.equals(CoordinateText.paste(value, initial, 2)),
                            "X-only travel or later selection changed the long Z");
                    axisLength = value.length();
                    // Hold a real confirmation for a third, distinct destination across the restart.
                    game.keyboard.setClipboard(CoordinateText.command(initial));
                    click(screen, "Paste");
                }
                case 24 -> {
                    if (!(screen instanceof ConfirmScreen confirm)) return;
                    require(confirm.getTitle().getString().contains("copied XYZ"), "Wrong pending confirmation");
                    stale = confirm;
                    disconnect(game);
                }
                case 25, 51 -> {
                    if (!(screen instanceof TitleScreen) || game.getOverlay() != null) return;
                    require(game.getLevelStorage().levelExists(folder), "Missing disposable save after disconnect");
                    game.createIntegratedServerLoader().start(screen, folder);
                }
                case 26, 52 -> {
                    if (screen instanceof BackupPromptScreen) {
                        require(!backedUp && screen.getTitle().equals(Text.translatable("selectWorld.backupQuestion.experimental")),
                                "Unexpected save warning during disposable restart");
                        click(screen, Text.translatable("selectWorld.backupJoinConfirmButton").getString());
                        backedUp = true;
                        return;
                    }
                    if (screen != null || game.getOverlay() != null || game.world == null || game.player == null
                            || UnboundClient.logicalPosition() == null
                            || !game.worldRenderer.isRenderingReady(game.player.getBlockPos())) return;
                    require(game.getNetworkHandler() != oldConnection && !oldConnection.getConnection().isOpen(),
                            "Original connection reused");
                    var expected = stage == 26 ? adjusted : end;
                    require(arrived(game, expected), "Restart lost the long position or dimension");
                    authority = verifyServer(game, expected);
                }
                case 27 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    click(stale, "Teleport");
                    stale = null;
                    oldConnection = null;
                    game.keyboard.setClipboard("waiting for restart copy");
                    press(game, "F3+c");
                }
                case 28 -> {
                    String value = game.keyboard.getClipboard();
                    if ("waiting for restart copy".equals(value)) return;
                    require(value.length() > 65536 && value.equals(CoordinateText.command(adjusted))
                            && adjusted.equals(CoordinateText.paste(value, initial, 0)), "Restart copy changed exact position");
                    restartedLength = value.length();
                    authority = verifyServer(game, adjusted);
                }
                case 29 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    press(game, "i");
                }
                case 30 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    game.keyboard.setClipboard(copy);
                    require(copy.equals(game.keyboard.getClipboard()), "Retry paste truncated");
                    click(screen, "Paste");
                }
                case 31 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    require(adjusted.equals(UnboundClient.logicalPosition().position()), "Stale confirmation moved player");
                    click(screen, "Teleport");
                }
                case 32 -> {
                    if (screen != null || UnboundClient.logicalPosition() == null
                            || !target.equals(UnboundClient.logicalPosition().position())) return;
                    authority = verifyServer(game, target);
                }
                case 33 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    press(game, "i");
                }
                case 34 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    paste(game, CoordinateText.command(adjusted));
                }
                case 35 -> {
                    if (!(screen instanceof ConfirmScreen confirm)) return;
                    stale = confirm;
                    game.setScreen(null); // allow integrated ticks while retaining the old confirmation
                    correctionConnection = game.getNetworkHandler();
                    checkCorrection(game, true);
                }
                case 36, 37 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    require(game.getNetworkHandler() == correctionConnection, "Correction replaced the connection");
                    var view = ClipboardViewProbe.current(game);
                    if (view == null || views.contains(view)) return;
                    checkCorrection(game, stage == 36);
                }
                case 38 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    require(views.size() == 3 && game.getNetworkHandler() == correctionConnection,
                            "Corrections need three distinct views on one connection");
                    click(stale, "Teleport");
                    stale = null;
                    game.keyboard.setClipboard("waiting for correction copy");
                    press(game, "F3+c");
                }
                case 39 -> {
                    String value = game.keyboard.getClipboard();
                    if ("waiting for correction copy".equals(value)) return;
                    require(copy.equals(value) && target.equals(CoordinateText.paste(value, adjusted, 0)),
                            "Correction changed the exact copy");
                    authority = verifyServer(game, target);
                }
                case 40 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    require(arrived(game, target), "Stale confirmation survived a correction");
                    press(game, "i");
                }
                case 41 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    paste(game, CoordinateText.command(adjusted));
                }
                case 42 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    var view = ClipboardViewProbe.current(game);
                    require(views.contains(view), "Unexpected view before delayed paste");
                    delay = new PasteDelays(PasteDelays.Step.values()[delayed], view, adjusted);
                    click(screen, "Teleport");
                }
                case 43 -> {
                    if (!delay.ready()) return;
                    require(game.getNetworkHandler() == correctionConnection && arrived(game, target),
                            "Original connection or pose changed before delay");
                    var server = game.getServer();
                    var id = game.player.getUuid();
                    var held = delay;
                    authority = server.submit(() -> {
                        ClipboardCorrectionProbe.check(server.getPlayerManager().getPlayer(id), target, held.view, true);
                        // Release before END_SERVER_TICK can independently cancel the paste.
                        if (held.step != PasteDelays.Step.CREDIT) held.release();
                    });
                }
                case 44 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    require(game.getNetworkHandler() == correctionConnection, "Correction lost play connection");
                    var view = ClipboardViewProbe.current(game);
                    if (view == null || views.contains(view)) return;
                    require(arrived(game, target), "A delayed paste moved the client");
                    views.add(view);
                    if (delay.step == PasteDelays.Step.CREDIT) delay.release();
                    var server = game.getServer();
                    var id = game.player.getUuid();
                    authority = server.submit(() -> ClipboardCorrectionProbe.check(
                            server.getPlayerManager().getPlayer(id), target, view, false));
                }
                case 45 -> {
                    if (!authority.isDone() || !delay.finished()) return;
                    authority.join();
                    require(arrived(game, target), "Old paste moved the player after correction");
                    Unbound.LOGGER.info("UNBOUND_CLIPBOARD delayed {} rejected on new view", delay.step);
                    delay = null;
                    if (++delayed < PasteDelays.Step.values().length) {
                        stage = 40;
                        return;
                    }
                    // Keep the diagnostic stationary even if remote End terrain is empty or solid.
                    var server = game.getServer();
                    var id = game.player.getUuid();
                    authority = server.submit(() -> {
                        var player = server.getPlayerManager().getPlayer(id);
                        require(player != null && player.changeGameMode(GameMode.SPECTATOR), "Cannot hold End position");
                    });
                }
                case 46 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    if (game.interactionManager.getCurrentGameMode() != GameMode.SPECTATOR) return;
                    require(arrived(game, target), "Position changed before dimension paste");
                    press(game, "i");
                }
                case 47 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    paste(game, CoordinateText.command(end));
                }
                case 48, 57 -> {
                    if (!(screen instanceof ConfirmScreen)) return;
                    var source = stage == 48 ? target : end;
                    require(UnboundClient.logicalPosition().position().equals(source), "Travel preceded confirmation");
                    click(screen, "Teleport");
                }
                case 49, 58 -> {
                    var expected = stage == 49 ? end : target;
                    if (!arrived(game, expected)) return;
                    if (stage == 49) {
                        require(game.getNetworkHandler() == correctionConnection, "Dimension change replaced connection");
                        correctionConnection = null;
                    }
                    authority = verifyServer(game, expected);
                }
                case 50 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    Unbound.LOGGER.info("UNBOUND_CLIPBOARD exact End paste verified");
                    disconnect(game);
                }
                case 53 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    oldConnection = null;
                    game.keyboard.setClipboard("waiting for End restart copy");
                    press(game, "F3+c");
                }
                case 54 -> {
                    String value = game.keyboard.getClipboard();
                    if ("waiting for End restart copy".equals(value)) return;
                    require(value.length() > 65536 && value.equals(CoordinateText.command(end))
                            && end.equals(CoordinateText.paste(value, target, 0)), "End restart changed the exact copy");
                    endLength = value.length();
                    Unbound.LOGGER.info("UNBOUND_CLIPBOARD exact End restart verified");
                }
                case 55 -> press(game, "i");
                case 56 -> {
                    if (!(screen instanceof CoordinateInspectorScreen)) return;
                    paste(game, copy);
                }
                case 59 -> {
                    if (!authority.isDone()) return;
                    authority.join();
                    game.keyboard.setClipboard("waiting for return copy");
                    press(game, "F3+c");
                }
                case 60 -> {
                    String value = game.keyboard.getClipboard();
                    if ("waiting for return copy".equals(value)) return;
                    require(copy.equals(value) && target.equals(CoordinateText.paste(value, end, 0)),
                            "Overworld return changed the exact copy");
                    Unbound.LOGGER.info("UNBOUND_CLIPBOARD Overworld return verified");
                    stage = 79;
                    return;
                }
                case 79 -> {
                    if (run != null) {
                        requirePrivateDisplay();
                        if (selections == null) selections = new ClipboardSelections(game.runDirectory.toPath(), run);
                        if (!selections.step(game.keyboard::setClipboard, game.keyboard::getClipboard)) return;
                        game.keyboard.setClipboard(copy);
                        require(copy.equals(game.keyboard.getClipboard()), "Return selection lost");
                        Unbound.LOGGER.info("UNBOUND_CLIPBOARD server selections 52 fields 208 run {}", run);
                    }
                    finish(game, "PASS F3+C, F3+I block, F3+I server entity, Shift+F3+I local entity, "
                            + "inspector cancellation, axis, XYZ, confirmed travel, server and HUD, "
                            + copy.length() + " characters copied back, X replacement preserved " + axisLength + "-character Z, "
                            + "restart F3+C " + restartedLength + " characters, stale confirmation refused, fresh paste verified, "
                            + "two corrections verified, delayed START, credit and decode rejected, End restart F3+C " + endLength + " characters, Overworld return verified");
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
        InspectionDelays.clear();
        PasteDelays.clear();
        Unbound.LOGGER.info("UNBOUND_CLIPBOARD {}", result);
        try { AtomicFiles.write(game.runDirectory.toPath().resolve("clipboard-result.txt"), result + "\n"); }
        catch (IOException error) { Unbound.LOGGER.error("Cannot write clipboard result", error); }
        game.scheduleStop();
    }
}
