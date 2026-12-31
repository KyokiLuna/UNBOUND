package dev.kyoki.unbound.review;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalCompasses;
import dev.kyoki.unbound.gameplay.PortalTravel;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.FarmlandBlock;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

/** Disposable developer launch helper. All gameplay, networking and terrain remain the production mod. */
public final class ReviewClient implements ClientModInitializer {
    private static final String FOLDER = "UNBOUND-Phase-5-Review";
    private static final String NAME = "UNBOUND Phase 5 Review";
    private static final BigInteger X = BigInteger.TEN.pow(12).add(BigInteger.valueOf(37));
    private static final BigInteger Z = BigInteger.TEN.pow(12).negate().subtract(BigInteger.valueOf(19));
    private static boolean started;
    private static boolean travelling;
    private static boolean arrived;
    private static boolean serverDone;
    private static boolean clientDone;
    private static boolean pauseRequested;
    private static boolean pauseOptionSaved;
    private static boolean originalPauseOnLostFocus;
    private static volatile BlockPos preparedFloor;
    private static volatile GameplayPosition readyPosition;
    private static volatile String failure;
    private ClipboardReplay clipboard;

    @Override public void onInitializeClient() {
        if (VanillaParityClient.enabled()) { new VanillaParityClient().register(); return; }
        if (Boolean.getBoolean("unbound.test.primary")) { new PrimaryReplay().register(); return; }
        var timing = Boolean.getBoolean("unbound.perf.playtest") ? new PlaytestTiming() : null;
        if (timing != null) timing.register();
        if (Boolean.getBoolean("unbound.perf.travel")) { new TravelReplay(timing).register(); return; }
        ClientTickEvents.END_CLIENT_TICK.register(this::clientTick);
        ServerTickEvents.END_SERVER_TICK.register(this::serverTick);
    }

    private void clientTick(MinecraftClient client) {
        if (clipboard != null) { clipboard.advance(client); return; }
        if (failure != null) { restorePauseOption(client); return; }
        if (!started && client.currentScreen instanceof TitleScreen && client.getOverlay() == null) {
            started = true;
            if (client.getLevelStorage().levelExists(FOLDER)) {
                fail("Review directory already contains the review world. Launch with a fresh -PunboundReviewDir; no existing world was changed.");
                return;
            }
            if (Boolean.getBoolean("unbound.test.clipboard")) PasteDelays.install();
            originalPauseOnLostFocus = client.options.pauseOnLostFocus;
            pauseOptionSaved = true;
            // GameRenderer:877-882 otherwise pauses a background launch after 500 ms,
            // preventing the integrated server from completing its fresh setup.
            client.options.pauseOnLostFocus = false;
            // An instrumented playtest uses the same distances as TravelReplay.
            boolean playtest = Boolean.getBoolean("unbound.perf.playtest");
            client.options.getViewDistance().setValue(playtest ? 8 : 2);
            // GameOptions validates simulation distance in [5, 32]; 2 resets to 12.
            client.options.getSimulationDistance().setValue(playtest ? 8 : 5);
            client.createIntegratedServerLoader().createAndStart(FOLDER,
                    new LevelInfo(NAME, GameMode.SURVIVAL, false, Difficulty.NORMAL, true, new GameRules(), DataConfiguration.SAFE_MODE),
                    new GeneratorOptions(0x554E424F554E44L, true, false), WorldPresets::createDemoOptions);
        }
        if (clientDone || readyPosition == null || preparedFloor == null || client.player == null || client.world == null) return;
        var received = UnboundClient.logicalPosition();
        if (received == null || !readyPosition.equals(received.position())
                || !client.world.getRegistryKey().equals(PortalTravel.OVERWORLD)) return;
        // Native DownloadingTerrainScreen:45-63 waits for rendered terrain too. A HUD
        // packet alone can arrive before the chunk packets that contain our platform.
        if (!client.player.getBlockPos().down().equals(preparedFloor)
                || !client.world.getBlockState(preparedFloor).isOf(Blocks.STONE_BRICKS)
                || !client.worldRenderer.isRenderingReady(client.player.getBlockPos())) return;
        if (!pauseRequested) {
            if (client.currentScreen != null || client.interactionManager == null
                    || client.interactionManager.getCurrentGameMode() != GameMode.SURVIVAL || !client.player.isAlive()) return;
            if (Boolean.getBoolean("unbound.test.clipboard")) {
                clipboard = new ClipboardReplay(readyPosition, preparedFloor, FOLDER);
                return;
            }
            restorePauseOption(client);
            client.setScreen(new GameMenuScreen(true));
            pauseRequested = true;
            return;
        }
        // Pause state is updated by MinecraftClient's render loop after setScreen.
        // Publish readiness only on a later client tick which observes the actual pause.
        if (!(client.currentScreen instanceof GameMenuScreen) || !client.isPaused()) return;
        try {
            AtomicFiles.write(client.runDirectory.toPath().resolve("REVIEW.md"), instructions(readyPosition));
            AtomicFiles.write(client.runDirectory.toPath().resolve("READY.txt"), "STATUS: READY FOR HUMAN REVIEW\nWorld: " + NAME
                    + "\nClient received exact logical HUD packet: " + readyPosition.displayX() + " " + readyPosition.displayY() + " " + readyPosition.displayZ()
                    + "\nMode: SURVIVAL\nNether portal: native survival flint-and-steel ignition verified.\nNative destination terrain rendered; prepared floor received; pause confirmed.\nProduction dimensions: unbound:overworld, unbound:the_nether, unbound:the_end\n");
        } catch (IOException error) { fail("Could not write review instructions: " + error); return; }
        clientDone = true;
        Unbound.LOGGER.info("UNBOUND_REVIEW_READY: paused survival client; exact HUD {}, {}, {}; {}", readyPosition.displayX(), readyPosition.displayY(), readyPosition.displayZ(), client.runDirectory);
    }

    private void serverTick(MinecraftServer server) {
        if (!started || serverDone || failure != null || !NAME.equals(server.getSaveProperties().getLevelName())
                || server.getPlayerManager().getPlayerList().isEmpty()) return;
        ServerPlayerEntity player = server.getPlayerManager().getPlayerList().get(0);
        ServerWorld world = server.getWorld(PortalTravel.OVERWORLD);
        if (world == null) { fail("Production UNBOUND Overworld did not load"); return; }
        if (travelling) {
            if (!arrived || player.getServerWorld() != world) return;
            // Teleport completion can run inside chunk publication. Do not request a
            // neighboring FULL chunk synchronously from its own completion chain.
            var center = player.getBlockPos();
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (world.getChunkManager().getWorldChunk((center.getX() >> 4) + dx,
                        (center.getZ() >> 4) + dz) == null) return;
            try { prepare(world, player); serverDone = true; }
            catch (RuntimeException setupError) { fail("Review setup failed: " + setupError); }
            return;
        }
        travelling = true;
        player.setNoGravity(true);
        TeleportService.teleport(player, GameplayPosition.blocks(new SpaceId(PortalTravel.OVERWORLD.getValue().toString()), X, BigInteger.valueOf(120), Z))
                .whenComplete((result, error) -> server.execute(() -> {
                    if (error != null || !result.ok()) { fail("Review travel failed: " + (error != null ? error : result.message())); return; }
                    arrived = true;
                }));
    }

    private static void prepare(ServerWorld world, ServerPlayerEntity player) {
        player.changeGameMode(GameMode.SURVIVAL);
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, player.getBlockPos());
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        var band = generator.nativeStratum().physicalBand(frame.verticalOrigin(), world.getBottomY(), world.getTopY()).orElseThrow();
        if (top.getY() > band.maxYExclusive()) {
            var probe = new BlockPos.Mutable();
            int y = band.maxYExclusive() - 1;
            var ground = Heightmap.Type.MOTION_BLOCKING_NO_LEAVES.getBlockPredicate();
            while (y >= band.minY() && !ground.test(world.getBlockState(probe.set(top.getX(), y, top.getZ())))) y--;
            top = top.withY(y + 1);
        }
        BlockPos floor = new BlockPos(top.getX(), Math.max(64, top.getY()) - 1, top.getZ());
        for (BlockPos pos : BlockPos.iterate(floor.add(-8, 0, -8), floor.add(8, 0, 8))) world.setBlockState(pos, Blocks.STONE_BRICKS.getDefaultState());
        for (BlockPos pos : BlockPos.iterate(floor.add(-8, 1, -8), floor.add(8, 5, 8))) world.setBlockState(pos, Blocks.AIR.getDefaultState());
        BlockPos stand = floor.up();
        BlockPos foot = stand.add(-5, 0, -5), head = foot.east();
        var bed = Blocks.RED_BED.getDefaultState().with(BedBlock.FACING, Direction.EAST).with(BedBlock.PART, BedPart.FOOT);
        world.setBlockState(foot, bed);
        Blocks.RED_BED.onPlaced(world, foot, bed, player, new ItemStack(Items.RED_BED));
        player.setSpawnPoint(world.getRegistryKey(), head, 0, false, false);
        world.setSpawnPos(stand, 180);
        world.setBlockState(stand.add(-6, 0, -3), Blocks.CRAFTING_TABLE.getDefaultState());
        BlockPos furnace = stand.add(-5, 0, -3);
        world.setBlockState(furnace, Blocks.FURNACE.getDefaultState());
        if (world.getBlockEntity(furnace) instanceof FurnaceBlockEntity inventory) {
            inventory.setStack(0, new ItemStack(Items.RAW_IRON, 3));
            inventory.setStack(1, new ItemStack(Items.COAL, 4));
        }
        BlockPos chest = stand.add(-4, 0, -3);
        world.setBlockState(chest, Blocks.CHEST.getDefaultState());
        if (world.getBlockEntity(chest) instanceof ChestBlockEntity inventory) {
            List<ItemStack> supplies = List.of(new ItemStack(Items.OAK_LOG, 32), new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.OBSIDIAN, 16),
                    new ItemStack(Items.FLINT_AND_STEEL), new ItemStack(Items.FIRE_CHARGE, 8), new ItemStack(Items.RED_BED, 2), new ItemStack(Items.WATER_BUCKET), new ItemStack(Items.COAL, 32),
                    new ItemStack(Items.WHEAT_SEEDS, 16), new ItemStack(Items.MAP, 4), new ItemStack(Items.COOKED_BEEF, 32), new ItemStack(Items.ENDER_EYE, 16));
            for (int i = 0; i < supplies.size(); i++) inventory.setStack(i, supplies.get(i));
        }
        for (int dx = -6; dx <= -3; dx++) for (int dz = 3; dz <= 6; dz++) {
            BlockPos soil = floor.add(dx, 0, dz);
            if (dx == -4 && dz == 4) world.setBlockState(soil, Blocks.WATER.getDefaultState());
            else {
                world.setBlockState(soil, Blocks.FARMLAND.getDefaultState().with(FarmlandBlock.MOISTURE, 7));
                world.setBlockState(soil.up(), Blocks.WHEAT.getDefaultState().with(CropBlock.AGE, 2));
            }
        }
        for (int dx : new int[]{-7, 7}) for (int dz : new int[]{-7, 7}) world.setBlockState(stand.add(dx, 0, dz), Blocks.TORCH.getDefaultState());
        BlockPos lodestone = stand.add(5, 0, -5);
        world.setBlockState(lodestone, Blocks.LODESTONE.getDefaultState());
        buildNetherPortal(world, player, stand.add(4, 0, 5));
        buildEndPortal(world, floor.add(3, 0, -1));

        player.getInventory().clear();
        ItemStack compass = new ItemStack(Items.COMPASS);
        player.getInventory().setStack(0, compass);
        player.getInventory().selectedSlot = 0;
        var binding = Items.COMPASS.useOnBlock(new ItemUsageContext(player, Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(lodestone), Direction.UP, lodestone, false)));
        if (!binding.isAccepted() || !compass.hasNbt() || !compass.getNbt().contains(LogicalCompasses.LODESTONE))
            throw new IllegalStateException("Native survival lodestone interaction did not bind the held review compass");
        player.getInventory().setStack(1, new ItemStack(Items.COMPASS));
        player.getInventory().setStack(2, FilledMapItem.createMap(world, stand.getX(), stand.getZ(), (byte)0, true, false));
        player.getInventory().setStack(3, new ItemStack(Items.IRON_PICKAXE));
        player.getInventory().setStack(4, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setStack(5, new ItemStack(Items.BREAD, 32));
        player.getInventory().setStack(6, new ItemStack(Items.TORCH, 32));
        player.getInventory().setStack(7, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setStack(8, guide());
        equip(player, EquipmentSlot.HEAD, Items.IRON_HELMET);
        equip(player, EquipmentSlot.CHEST, Items.IRON_CHESTPLATE);
        equip(player, EquipmentSlot.LEGS, Items.IRON_LEGGINGS);
        equip(player, EquipmentSlot.FEET, Items.IRON_BOOTS);
        player.teleport(world, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 180, 0);
        player.setNoGravity(false);
        player.setVelocity(Vec3d.ZERO);
        player.fallDistance = 0;
        world.save(null, true, false);
        preparedFloor = floor;
        readyPosition = TeleportService.position(player);
        player.sendMessage(Text.literal("Phase 5 review is ready. Escape resumes survival. Your guide is in hotbar slot 9; the client will pause after receiving exact logical coordinates."));
    }

    private static void buildNetherPortal(ServerWorld world, ServerPlayerEntity player, BlockPos base) {
        for (int x = 0; x < 4; x++) for (int y = 0; y < 5; y++) world.setBlockState(base.add(x, y, 0),
                x == 0 || x == 3 || y == 0 || y == 4 ? Blocks.OBSIDIAN.getDefaultState() : Blocks.AIR.getDefaultState());
        ItemStack previous = player.getMainHandStack();
        Vec3d position = player.getPos();
        float yaw = player.getYaw(), pitch = player.getPitch();
        try {
            player.teleport(world, base.getX() + 1.5, base.getY() + 1, base.getZ() - 2.5, 0, 0);
            ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
            player.setStackInHand(Hand.MAIN_HAND, flint);
            BlockPos bottom = base.east();
            var result = player.interactionManager.interactBlock(player, world, flint, Hand.MAIN_HAND,
                    new BlockHitResult(Vec3d.ofCenter(bottom).add(0, 0.5, 0), Direction.UP, bottom, false));
            if (!result.isAccepted() || flint.getDamage() != 1)
                throw new IllegalStateException("Native survival flint-and-steel interaction did not ignite the review frame");
            for (int x = 1; x <= 2; x++) for (int y = 1; y <= 3; y++) {
                var state = world.getBlockState(base.add(x, y, 0));
                if (!state.isOf(Blocks.NETHER_PORTAL) || state.get(NetherPortalBlock.AXIS) != Direction.Axis.X)
                    throw new IllegalStateException("Native survival ignition did not fill the review Nether portal");
            }
        } finally {
            player.setStackInHand(Hand.MAIN_HAND, previous);
            player.teleport(world, position.x, position.y, position.z, yaw, pitch);
        }
    }

    private static void buildEndPortal(ServerWorld world, BlockPos base) {
        for (int x = -1; x <= 3; x++) for (int z = -1; z <= 3; z++) world.setBlockState(base.add(x, 0, z),
                x == -1 || x == 3 || z == -1 || z == 3 ? Blocks.END_PORTAL_FRAME.getDefaultState() : Blocks.END_PORTAL.getDefaultState());
    }

    private static void equip(ServerPlayerEntity player, EquipmentSlot slot, Item item) { player.equipStack(slot, new ItemStack(item)); }

    private static ItemStack guide() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        var tag = stack.getOrCreateNbt();
        tag.putString("title", "Phase 5 review"); tag.putString("author", "UNBOUND");
        NbtList pages = new NbtList();
        for (String page : List.of("Welcome to Phase 5 survival.\n\nThe logical HUD also works during F3. Huge values use short previews. Press I to inspect exact X/Y/Z bits with Low/Top and Previous/Next.\n\nVanilla physical coordinates stay small.",
                "Bed, furnace, crafting table and supplies are on the left. Lodestone is ahead right.\n\nHotbar 1 points to that lodestone; 2 points to logical spawn; 3 is a vanilla map of this local slice.",
                "Obsidian portal: logical Nether, lit with survival flint and steel. The chest has ignition tools for your own frames.\n\nFloor portal: End. Defeat its dragon to open the exit and return home.",
                "Build above or below the old height limits. Bedrock is replaced with mineable blocks; there is no automatic void damage.\n\nDeep Overworld and both Nether directions have terrain.",
                "The End keeps its islands and dragon arena, with harmless void above/below.\n\nThis Default world and Amplified both generate upper Overworld islands.\n\nPreset defaults are supported.",
                "Try symbolic travel with cheats:\n\n/unbound tp \"2^(2147483648)+37\" 100 \"-2^(2147483648)-19\"\n\nI inspects exact integer bits without printing the entire coordinate. Save/reopen should retain that address.",
                "Hold U for 2 seconds to unstick: kills only you, no cheats needed, 30-second cooldown.\n\nAfter 15 seconds falling in empty space, chat offers recall to a recorded safe spot. /unbound recall uses that offer.",
                "Try sleeping, death/respawn, compasses, maps, mining/building, dimension travel and save/reopen.\n\nThe world is SURVIVAL with cheats enabled for coordinate experiments.\n\nAcceptance remains yours to record.")) pages.add(NbtString.of(Text.Serializer.toJson(Text.literal(page))));
        tag.put("pages", pages);
        return stack;
    }

    private static String instructions(GameplayPosition position) {
        return "# Phase 5 human review\n\nFresh world: **" + NAME + "**. Survival, normal difficulty, cheats available for review.\n\n"
                + "Start: `" + position.displayX() + " " + position.displayY() + " " + position.displayZ() + "` in `unbound:overworld`.\n\n"
                + "Press Escape to resume. The hotbar guide describes the fixtures; slot 1 is a bound lodestone compass, slot 2 a spawn compass, slot 3 a native local map.\n\n"
                + "- Left: bed, crafting table, a working furnace, supply chest and wheat farm.\n"
                + "- Ahead right: lodestone. Behind right: Nether portal lit through native survival flint and steel. The chest has flint and steel, fire charges and obsidian for your own frames. Right in the floor: native End portal.\n"
                + "- Verify survival in all three dimensions, bed/respawn, map/compass directions, saves, large coordinates and recall.\n"
                + "- Press I for the exact coordinate inspector. Low/Top selects either end; Previous/Next moves a 192-bit view. Huge HUD values use bounded previews while the exact origin arrives through continuation pages.\n"
                + "- With cheats enabled, try `/unbound tp \"2^(2147483648)+37\" 100 \"-2^(2147483648)-19\"`, inspect it with I, build there, then save/reopen. The existing visible frame transition still applies.\n"
                + "- Build above/below the old height limits. Bedrock is replaced with mineable blocks and empty vertical space causes no automatic void damage. Deep Overworld and both Nether directions contain terrain; the End keeps its islands and dragon arena.\n"
                + "- This fresh world uses the default Normal preset and its production logical-world entry, including sky islands. Amplified also has sky islands and keeps its usual amplified ground terrain. The six preset defaults are supported; native Superflat layer/Single Biome customization and native debug-world options remain documented limitations in docs/phase5-gameplay.md.\n"
                + "- Nether scaling is exact; native portal search chooses the exit. Defeat the End dragon to open its return portal.\n"
                + "- Hold U for 2 seconds to invoke /unbound unstick. Falling through empty space for 15 seconds offers recall to a recorded safe spot; without one, use unstick.\n\n"
                + "This setup mod stops making changes after preparation. Existing run/saves worlds were not used.\n"
                + "This playtest does not approve Phase 5. The final review requires Kyoki's explicit acceptance in acceptance/phase5-d34.md.\n";
    }

    private static void fail(String message) { failure = message; Unbound.LOGGER.error("UNBOUND_REVIEW_FAILED: {}", message); }

    private static void restorePauseOption(MinecraftClient client) {
        if (!pauseOptionSaved) return;
        client.options.pauseOnLostFocus = originalPauseOnLostFocus;
        client.options.write();
        pauseOptionSaved = false;
    }
}
