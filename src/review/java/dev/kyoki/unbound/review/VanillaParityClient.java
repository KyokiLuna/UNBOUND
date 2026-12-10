package dev.kyoki.unbound.review;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import dev.kyoki.unbound.perf.ParityPresentation;
import dev.kyoki.unbound.perf.ParityRuntimeControl;
import dev.kyoki.unbound.review.mixin.RenderChunkPerformanceAccess;
import dev.kyoki.unbound.review.mixin.WorldRendererPerformanceAccess;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.dimension.DimensionTypes;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.level.LevelInfo;

/** Opt-in P5.8 mode of the existing disposable review launch; completion is an actual rendered frame. */
final class VanillaParityClient {
    private static final String FOLDER = "UNBOUND-Vanilla-Parity";
    private static final String[] PROFILES = {"normal", "amplified", "nether", "end"};
    private static final int[][] SETTINGS = {{8, 5}, {12, 12}};
    private final boolean reload = System.getProperty("unbound.perf.mode", "").equals("client-reload");
    private final int samples = Integer.getInteger("unbound.perf.samples", 200);
    private final int warmups = Integer.getInteger("unbound.perf.warmups", 16);
    private final long timeoutNanos = Long.getLong("unbound.perf.timeoutSeconds", 600L) * 1_000_000_000L;
    private final boolean nativeControl;
    private final JsonObject result = new JsonObject();
    private final List<Group> groups = new ArrayList<>();
    private volatile MinecraftServer server;
    private volatile boolean admitted;
    private volatile Request request;
    private Request pendingAck;
    private int pendingAckSample;
    private CompletableFuture<Void> afterRequest;
    private Path output;
    private ParityRuntimeControl control;
    private boolean started, finished, originalPause, finalSaveRequested;
    private boolean staged;
    private boolean stagingMotionReleased;
    private volatile BlockPos stagingPosition;
    private int groupIndex, sample, side;
    private long joinedTick = -1;

    VanillaParityClient() { this(false); }

    private VanillaParityClient(boolean nativeControl) { this.nativeControl = nativeControl; }

    public static void registerNativeControl() {
        require(enabled(), "Native parity client requires an explicit client benchmark mode");
        new VanillaParityClient(true).register();
    }

    private static final class Group {
        final String profile, mode;
        final int setting, view, simulation;
        final JsonObject data = new JsonObject();
        final JsonArray pairs = new JsonArray(), warm = new JsonArray();
        long batchStarted;
        Group(String profile, String mode, int setting) {
            this.profile = profile; this.mode = mode; this.setting = setting;
            this.view = SETTINGS[setting][0]; this.simulation = SETTINGS[setting][1];
            data.addProperty("profile", profile); data.addProperty("mode", mode);
            data.addProperty("view_distance", view); data.addProperty("simulation_distance", simulation);
            data.add("pairs", pairs); data.add("warmup_pairs", warm);
        }
    }

    private record Arrival(RegistryKey<World> dimension, int x, int z, long seed, int minY, int height,
                           String generatorClass, int view, int simulation, long serverReadyNanos) { }

    private static final class Request {
        final Group group;
        final String side;
        final int logicalX, logicalZ;
        final JsonObject measured;
        final long started = System.nanoTime();
        volatile Arrival arrival;
        volatile NativeGenerationProbe.Measurement probe;
        volatile String failure;
        int readyFrames, requiredColumns, renderCandidates, deferredRenderCandidates;
        boolean readyToPresent;
        Request(Group group, String side, int x, int z, JsonObject measured) {
            this.group = group; this.side = side; this.logicalX = x; this.logicalZ = z; this.measured = measured;
        }
    }

    static boolean enabled() { return System.getProperty("unbound.perf.mode", "").startsWith("client-"); }

    void register() {
        ClientTickEvents.START_CLIENT_TICK.register(this::holdStagingMotion);
        ClientTickEvents.END_CLIENT_TICK.register(this::clientTick);
        ServerTickEvents.END_SERVER_TICK.register(this::serverTick);
        WorldRenderEvents.END.register(this::rendered);
        ParityPresentation.register(this::presented);
    }

    private void holdStagingMotion(MinecraftClient client) {
        if (!started || finished || stagingMotionReleased || client.player == null) return;
        // Own only untimed setup motion. Flight packets can be cleared while the initial
        // player is still grounded; hold velocity before movement without writing position.
        client.player.setNoGravity(true);
        client.player.setVelocity(0, 0, 0);
    }

    private void clientTick(MinecraftClient client) {
        if (finished) return;
        try {
            if (!started && client.currentScreen instanceof TitleScreen && client.getOverlay() == null) {
                started = true;
                require(samples > 0 && warmups >= 0, "Invalid benchmark sample counts");
                output = Path.of(System.getProperty("unbound.perf.output",
                        client.runDirectory.toPath().resolve("gen-vanilla-parity-client-" + (reload ? "reload" : "write") + ".json").toString())).toAbsolutePath();
                control = ParityRuntimeControl.create("client", output);
                require(!nativeControl || control.single() && control.side().equals("vanilla"),
                        "Clean native initializer requires the single vanilla control side");
                initializeResult();
                originalPause = client.options.pauseOnLostFocus;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(2);
                client.options.getSimulationDistance().setValue(5);
                boolean exists = client.getLevelStorage().levelExists(FOLDER);
                require(exists == reload, reload ? "Saved client benchmark world is missing" : "Client benchmark requires a fresh run directory");
                if (reload) client.createIntegratedServerLoader().start(new TitleScreen(), FOLDER);
                else client.createIntegratedServerLoader().createAndStart(FOLDER,
                        new LevelInfo("UNBOUND vanilla parity", GameMode.CREATIVE, false, Difficulty.NORMAL, true,
                                new GameRules(), DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(0L, true, false), registries -> WorldPresets.createDemoOptions(registries).with(registries,
                                new NoiseChunkGenerator(MultiNoiseBiomeSource.create(registries.getWrapperOrThrow(
                                        RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)),
                                        registries.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.OVERWORLD))));
            }
            if (!admitted || client.player == null || client.world == null) return;
            if (pendingAck != null) return;
            Request current = request;
            if (current != null) {
                if (current.failure != null) throw new IllegalStateException(current.failure);
                require(System.nanoTime() - current.started <= timeoutNanos,
                        "Actual request-to-visible timed out: " + current.group.profile + " " + current.side);
                return;
            }
            if (afterRequest != null) {
                if (!afterRequest.isDone()) return;
                afterRequest.join(); afterRequest = null;
            }
            if (groupIndex == groups.size()) {
                if (!finalSaveRequested) {
                    finalSaveRequested = true;
                    afterRequest = saveAll();
                    return;
                }
                finished = true;
                result.addProperty("complete", true); checkpoint();
                client.options.pauseOnLostFocus = originalPause;
                client.scheduleStop();
                return;
            }
            startRequest(client);
        } catch (RuntimeException failure) { fail(client, failure); }
    }

    private void serverTick(MinecraftServer currentServer) {
        if (!started || finished || admitted || currentServer.getPlayerManager().getPlayerList().isEmpty()) return;
        ServerPlayerEntity player = currentServer.getPlayerManager().getPlayerList().get(0);
        if (joinedTick < 0) joinedTick = currentServer.getTicks();
        if (currentServer.getTicks() <= joinedTick + 1
                || !player.getServerWorld().getPlayers().contains(player)) return;
        if (!nativeControl && (RebaseEngine.of(currentServer).anyBusy() || TeleportService.hasPending(player))) return;
        if (!staged) {
            ServerWorld source = currentServer.getOverworld();
            requireNativeStaging(source);
            var spawn = source.getSpawnPos();
            stagingPosition = new BlockPos(spawn.getX(), 160, spawn.getZ());
            placeInStaging(player, source);
            staged = true;
            return;
        }
        require(player.getServerWorld() == currentServer.getOverworld(), "Parity admission must start in the matched native staging world");
        requireNativeStaging(player.getServerWorld());
        require(player.getBlockPos().equals(stagingPosition), "Parity staging position changed before admission");
        player.changeGameMode(GameMode.CREATIVE); player.setNoGravity(true);
        player.getAbilities().flying = true; player.sendAbilitiesUpdate();
        currentServer.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, currentServer);
        currentServer.getGameRules().get(GameRules.RANDOM_TICK_SPEED).set(0, currentServer);
        var source = new JsonObject();
        source.addProperty("dimension", World.OVERWORLD.getValue().toString());
        source.addProperty("seed", currentServer.getOverworld().getSeed());
        source.addProperty("generator_class", currentServer.getOverworld().getChunkManager().getChunkGenerator().getClass().getName());
        source.addProperty("settings", ChunkGeneratorSettings.OVERWORLD.getValue().toString());
        source.addProperty("min_y", currentServer.getOverworld().getBottomY()); source.addProperty("height", currentServer.getOverworld().getHeight());
        source.addProperty("block_x", stagingPosition.getX()); source.addProperty("block_y", stagingPosition.getY()); source.addProperty("block_z", stagingPosition.getZ());
        result.add("staging_source", source);
        this.server = currentServer; admitted = true;
    }

    private static void requireNativeStaging(ServerWorld world) {
        require(world.getRegistryKey().equals(World.OVERWORLD) && world.getSeed() == 0
                        && world.getDimensionKey().equals(DimensionTypes.OVERWORLD) && world.getBottomY() == -64 && world.getHeight() == 384,
                "Parity source must be native Normal Overworld, seed0, height384");
        require(world.getChunkManager().getChunkGenerator().getClass() == NoiseChunkGenerator.class,
                "Parity source must use the exact native NoiseChunkGenerator");
        var generator = (NoiseChunkGenerator)world.getChunkManager().getChunkGenerator();
        require(generator.matchesSettings(ChunkGeneratorSettings.OVERWORLD)
                        && generator.getBiomeSource() instanceof MultiNoiseBiomeSource biomes
                        && biomes.matchesInstance(MultiNoiseBiomeSourceParameterLists.OVERWORLD),
                "Parity source must retain native Normal settings and biomes");
    }

    private void placeInStaging(ServerPlayerEntity player, ServerWorld source) {
        requireNativeStaging(source);
        // Native absolute position handling clears client velocity. Admit flight first so a
        // client tick between these ordered packets cannot introduce a falling velocity.
        player.setNoGravity(true); player.getAbilities().flying = true;
        player.setVelocity(0, 0, 0); player.fallDistance = 0;
        player.sendAbilitiesUpdate();
        player.teleport(source, stagingPosition.getX() + 0.5, stagingPosition.getY(), stagingPosition.getZ() + 0.5, 0, 25);
    }

    private void initializeResult() {
        result.addProperty("format", 2); result.addProperty("suite", "vanilla-parity-client");
        result.addProperty("lifetime", reload ? "reload" : "write"); result.addProperty("complete", false);
        result.addProperty("pid", ProcessHandle.current().pid()); result.addProperty("started_epoch_ms", System.currentTimeMillis());
        result.addProperty("heap_max_bytes", Runtime.getRuntime().maxMemory());
        result.addProperty("java_version", System.getProperty("java.version"));
        result.addProperty("jvm_arguments", ManagementFactory.getRuntimeMXBean().getInputArguments().toString());
        result.addProperty("framebuffer_width", MinecraftClient.getInstance().getWindow().getFramebufferWidth());
        result.addProperty("framebuffer_height", MinecraftClient.getInstance().getWindow().getFramebufferHeight());
        result.addProperty("samples", samples); result.addProperty("warmup_pairs", warmups);
        result.add("runtime_control", control.describe());
        result.addProperty("endpoint", "Window.swapBuffers RETURN plus glFinish: full native watch halo received and all actual post-frustum render candidates published for two presented, GPU-complete frames");
        result.addProperty("request", "native player dimension/position request; logical side uses the production TeleportService including window preparation");
        result.addProperty("sample_scope", "200 contiguous center advances through one fresh corridor; each request includes all watched chunks and actual visible sections");
        result.addProperty("throughput_definition", "completed target visible requests per sum of request-to-render durations; combined alternating-pair batch wall time retained separately");
        result.addProperty("reload_fixture", "nonzero inhabited time retained for every requested native watch-halo column before real save/stop/restart");
        String selectedProfile = System.getProperty("unbound.perf.profile", "");
        int selectedView = Integer.getInteger("unbound.perf.view", 0);
        require(selectedProfile.isEmpty() || List.of(PROFILES).contains(selectedProfile), "Diagnostic client profile must exist");
        require(selectedView == 0 || selectedView == 8 || selectedView == 12, "Diagnostic client settings must exist");
        result.addProperty("diagnostic_profile", selectedProfile); result.addProperty("diagnostic_view", selectedView);
        JsonArray groupData = new JsonArray(); result.add("groups", groupData);
        for (int setting = 0; setting < SETTINGS.length; setting++) for (String profile : PROFILES)
            for (String mode : reload ? new String[]{"visible_reload"} : new String[]{"visible"}) {
                if (selectedView != 0 && selectedView != SETTINGS[setting][0]
                        || !selectedProfile.isEmpty() && !selectedProfile.equals(profile)) continue;
                Group group = new Group(profile, mode, setting); groups.add(group); groupData.add(group.data);
            }
        checkpoint();
    }

    private void startRequest(MinecraftClient client) {
        Group group = groups.get(groupIndex);
        if (groupIndex == 0 && sample == 0 && side == 0) {
            // The source world must already be identical before the driver grants a timed request.
            // Await the ordinary native staging teleport packet rather than measuring it.
            if (!client.world.getRegistryKey().equals(World.OVERWORLD)
                    || !client.player.getBlockPos().equals(stagingPosition)) return;
            require(result.has("staging_source"), "Parity source provenance is missing before first grant");
        }
        // The exact native staging position has arrived. Release setup ownership before
        // acquisition; every timed request keeps its original native movement path.
        stagingMotionReleased = true;
        // acquire parks this render thread at initial admission; no GPU work may precede its grant.
        if (control.single()) org.lwjgl.opengl.GL11.glFinish();
        if (!control.acquire(group.profile, group.mode, group.view, group.simulation, sample)) return;
        if (sample == warmups && side == 0) group.batchStarted = System.nanoTime();
        client.options.getViewDistance().setValue(group.view);
        client.options.getSimulationDistance().setValue(group.simulation);
        int[] coordinate = coordinate(group, sample);
        String first = sample % 2 == 0 ? "vanilla" : "unbound";
        String which = control.single() ? control.side()
                : side == 0 ? first : first.equals("vanilla") ? "unbound" : "vanilla";
        JsonArray pairs = sample < warmups ? group.warm : group.pairs;
        JsonObject pair;
        if (side == 0) {
            pair = new JsonObject(); pair.addProperty("index", sample - warmups);
            pair.addProperty("chunk_x", coordinate[0]); pair.addProperty("chunk_z", coordinate[1]);
            pair.addProperty("first", first); pairs.add(pair);
        } else pair = pairs.get(pairs.size() - 1).getAsJsonObject();
        JsonObject measured = new JsonObject(); pair.add(which, measured);
        checkpoint();
        Request current = new Request(group, which, coordinate[0], coordinate[1], measured);
        request = current;
        server.execute(() -> {
            try {
                var manager = server.getPlayerManager();
                manager.setViewDistance(group.view); manager.setSimulationDistance(group.simulation);
                ServerPlayerEntity player = manager.getPlayerList().get(0);
                RegistryKey<World> key = RegistryKey.of(RegistryKeys.WORLD,
                        new Identifier(which.equals("unbound") ? "unbound" : "unbound_vanilla_perf",
                                which.equals("unbound") ? "perf_" + group.profile : group.profile));
                ServerWorld world = server.getWorld(key);
                require(world != null, "Shared performance dimension missing: " + key.getValue());
                if (which.equals("unbound")) require(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator
                                && world.getBottomY() == -768 && world.getHeight() == 1536,
                        "Actual client parity requires production logical generator and 1536-block window [-768,768)");
                else require(world.getChunkManager().getChunkGenerator().getClass() == NoiseChunkGenerator.class
                                && !key.getValue().getNamespace().equals("unbound"), "Vanilla client control must use native generator and storage");
                String settings = group.profile.equals("normal") ? "minecraft:overworld" : "minecraft:" + group.profile;
                var settingsKey = world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator logical
                        ? logical.settings().getKey().orElseThrow() : ((NoiseChunkGenerator)world.getChunkManager().getChunkGenerator()).getSettings().getKey().orElseThrow();
                require(settingsKey.getValue().toString().equals(settings), "Actual client generator settings differ from the requested profile");
                current.probe = NativeGenerationProbe.begin(world, Integer.MIN_VALUE, Integer.MIN_VALUE);
                double x = coordinate[0] * 16.0 + 0.5, z = coordinate[1] * 16.0 + 0.5;
                double y = group.profile.equals("nether") ? 100 : 160;
                player.setYaw(0); player.setPitch(25);
                if (which.equals("unbound")) {
                    GameplayPosition target = GameplayPosition.blocks(new SpaceId(key.getValue().toString()),
                            BigInteger.valueOf(coordinate[0] * 16L), BigInteger.valueOf((long)y), BigInteger.valueOf(coordinate[1] * 16L))
                            .offset(new PhysicalPosition(0.5, 0, 0.5));
                    TeleportService.teleport(player, target).whenComplete((moved, failure) -> server.execute(() -> {
                        if (failure != null || !moved.ok()) current.failure = "Logical benchmark request failed: " + (failure == null ? moved.message() : failure);
                        else arrive(current, player, world);
                    }));
                } else { player.teleport(world, x, y, z, 0, 25); arrive(current, player, world); }
            } catch (RuntimeException failure) { current.failure = failure.toString(); }
        });
    }

    private static void arrive(Request current, ServerPlayerEntity player, ServerWorld world) {
        player.setNoGravity(true); player.getAbilities().flying = true; player.sendAbilitiesUpdate();
        player.setVelocity(0, 0, 0);
        current.arrival = new Arrival(world.getRegistryKey(), player.getChunkPos().x, player.getChunkPos().z,
                world.getSeed(), world.getBottomY(), world.getHeight(), world.getChunkManager().getChunkGenerator().getClass().getName(),
                world.getServer().getPlayerManager().getViewDistance(), world.getServer().getPlayerManager().getSimulationDistance(),
                System.nanoTime() - current.started);
    }

    private void rendered(WorldRenderContext render) {
        MinecraftClient client = MinecraftClient.getInstance();
        Request current = request;
        if (finished || current == null || current.arrival == null) return;
        current.readyToPresent = false;
        try {
            Arrival arrival = current.arrival;
            if (client.world == null || client.player == null || !client.world.getRegistryKey().equals(arrival.dimension())
                    || client.player.getChunkPos().x != arrival.x() || client.player.getChunkPos().z != arrival.z()
                    || client.options.getClampedViewDistance() != current.group.view
                    || client.world.getSimulationDistance() != current.group.simulation) return;
            int required = 0;
            for (int dx = -current.group.view - 1; dx <= current.group.view + 1; dx++)
                for (int dz = -current.group.view - 1; dz <= current.group.view + 1; dz++) {
                    int x = arrival.x() + dx, z = arrival.z() + dz;
                    if (!ThreadedAnvilChunkStorage.isWithinDistance(x, z, arrival.x(), arrival.z(), current.group.view)) continue;
                    required++;
                    if (client.world.getChunkManager().getChunk(x, z, ChunkStatus.FULL, false) == null) return;
                }
            int candidates = 0;
            int deferred = 0;
            for (Object visible : ((WorldRendererPerformanceAccess)render.worldRenderer()).unbound$visibleRenderChunks()) {
                var built = ((RenderChunkPerformanceAccess)visible).unbound$builtChunk();
                int x = built.getOrigin().getX() >> 4, z = built.getOrigin().getZ() >> 4;
                if (!ThreadedAnvilChunkStorage.isWithinDistance(x, z, arrival.x(), arrival.z(), current.group.view)) continue;
                if (built.getData() == ChunkBuilder.ChunkData.EMPTY) {
                    // The native renderer requires four neighboring FULL columns to build a distant mesh.
                    // The complete watched halo above can legitimately leave a boundary mesh ineligible.
                    if (built.shouldBuild()) return;
                    deferred++;
                    continue;
                }
                candidates++;
            }
            if (candidates == 0) return;
            current.requiredColumns = required; current.renderCandidates = candidates;
            current.deferredRenderCandidates = deferred;
            current.readyToPresent = true;
        } catch (RuntimeException failure) { fail(client, failure); }
    }

    /** Called after native buffer presentation; each swap consumes one actual world-render token. */
    private void presented() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (finished) return;
        if (pendingAck != null) {
            if (!afterRequest.isDone()) return;
            try {
                afterRequest.join(); afterRequest = null;
                checkpoint();
                // This callback stays parked in completed until the driver's next grant.
                // Drain all later frames too before publishing the acknowledgement.
                org.lwjgl.opengl.GL11.glFinish();
                control.completed(pendingAck.group.profile, pendingAck.group.mode, pendingAck.group.view,
                        pendingAck.group.simulation, pendingAckSample);
                pendingAck = null;
            } catch (RuntimeException failure) { fail(client, failure); }
            return;
        }
        Request current = request;
        if (current == null || current.arrival == null) return;
        if (!current.readyToPresent) { current.readyFrames = 0; return; }
        current.readyToPresent = false;
        try {
            Arrival arrival = current.arrival;
            if (client.world == null || client.player == null || !client.world.getRegistryKey().equals(arrival.dimension())
                    || client.player.getChunkPos().x != arrival.x() || client.player.getChunkPos().z != arrival.z()
                    || client.options.getClampedViewDistance() != current.group.view
                    || client.world.getSimulationDistance() != current.group.simulation) { current.readyFrames = 0; return; }
            if (++current.readyFrames < 2) return;
            org.lwjgl.opengl.GL11.glFinish();
            long duration = System.nanoTime() - current.started;
            NativeGenerationProbe.end(current.probe);
            JsonObject measured = current.measured;
            measured.addProperty("ns", duration);
            measured.addProperty("server_ready_ns", arrival.serverReadyNanos());
            measured.addProperty("view_distance", client.options.getClampedViewDistance());
            measured.addProperty("simulation_distance", client.world.getSimulationDistance());
            measured.addProperty("server_view_distance", arrival.view());
            measured.addProperty("server_simulation_distance", arrival.simulation());
            measured.addProperty("framebuffer_width", client.getWindow().getFramebufferWidth());
            measured.addProperty("framebuffer_height", client.getWindow().getFramebufferHeight());
            measured.addProperty("required_columns", current.requiredColumns); measured.addProperty("received_columns", current.requiredColumns);
            measured.addProperty("render_candidate_sections", current.renderCandidates); measured.addProperty("ready_rendered_frames", current.readyFrames);
            measured.addProperty("native_deferred_render_sections", current.deferredRenderCandidates);
            measured.addProperty("ready_presented_frames", current.readyFrames); measured.addProperty("gpu_completed", true);
            measured.addProperty("physical_chunk_x", arrival.x()); measured.addProperty("physical_chunk_z", arrival.z());
            measured.add("native_pipeline", current.probe.result());
            require(!reload || current.probe.stages.isEmpty(), "Saved visible reload executed generation stages: " + current.probe.result());
            JsonObject description = new JsonObject();
            description.addProperty("dimension", arrival.dimension().getValue().toString()); description.addProperty("seed", arrival.seed());
            description.addProperty("min_y", arrival.minY()); description.addProperty("height", arrival.height());
            description.addProperty("generator_class", arrival.generatorClass()); current.group.data.add(current.side, description);
            afterRequest = preserveForReload(current, arrival);
            request = null;
            int completedSample = sample;
            if (++side == (control.single() ? 1 : 2)) {
                side = 0; sample++;
                if (sample == samples + warmups)
                    current.group.data.addProperty("measured_pair_batch_elapsed_ns", System.nanoTime() - current.group.batchStarted);
                if (sample == samples + warmups) { sample = 0; groupIndex++; }
            }
            checkpoint();
            if (control.single()) { pendingAck = current; pendingAckSample = completedSample; }
        } catch (RuntimeException failure) { fail(client, failure); }
    }

    private CompletableFuture<Void> preserveForReload(Request current, Arrival arrival) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        server.execute(() -> {
            try {
                if (!reload) {
                    ServerWorld world = server.getWorld(arrival.dimension());
                    int view = current.group.view;
                    for (int dx = -view - 1; dx <= view + 1; dx++) for (int dz = -view - 1; dz <= view + 1; dz++) {
                        int x = arrival.x() + dx, z = arrival.z() + dz;
                        if (!ThreadedAnvilChunkStorage.isWithinDistance(x, z, arrival.x(), arrival.z(), view)) continue;
                        var chunk = world.getChunk(x, z);
                        chunk.setInhabitedTime(Math.max(1, chunk.getInhabitedTime())); chunk.setNeedsSaving(true);
                    }
                }
                done.complete(null);
            } catch (RuntimeException failure) { done.completeExceptionally(failure); }
        });
        return done;
    }

    private CompletableFuture<Void> saveAll() {
        CompletableFuture<Void> done = new CompletableFuture<>();
        server.execute(() -> {
            try {
                // Save the player outside every target window, so the reload JVM cannot warm
                // a target watch halo during login before its controlled timed request.
                ServerPlayerEntity player = server.getPlayerManager().getPlayerList().get(0);
                placeInStaging(player, server.getOverworld());
                for (String profile : groups.stream().map(group -> group.profile).distinct().toList())
                    for (String which : control.single() ? new String[]{control.side()} : new String[]{"unbound", "vanilla"}) {
                    var key = RegistryKey.of(RegistryKeys.WORLD, new Identifier(which.equals("unbound") ? "unbound" : "unbound_vanilla_perf",
                            which.equals("unbound") ? "perf_" + profile : profile));
                    ServerWorld world = server.getWorld(key);
                    require(world != null, "Selected performance dimension missing during save: " + key.getValue());
                    world.save(null, true, false);
                }
                server.getPlayerManager().saveAllPlayerData();
                require(player.getServerWorld() == server.getOverworld() && player.getBlockPos().equals(stagingPosition),
                        "Parity final player save must retain the matched native staging source");
                done.complete(null);
            } catch (RuntimeException failure) { done.completeExceptionally(failure); }
        });
        return done;
    }

    private static int[] coordinate(Group group, int sample) {
        int row = sample / 20, column = sample % 20;
        return new int[]{16000 + group.setting * 4096 + (row % 2 == 0 ? column : 19 - column), 16000 + row};
    }

    private void checkpoint() {
        try {
            result.addProperty("finished_epoch_ms", System.currentTimeMillis());
            Files.createDirectories(output.getParent());
            Path temporary = output.resolveSibling(output.getFileName() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result));
            Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }

    private void fail(MinecraftClient client, RuntimeException failure) {
        if (finished) return;
        Request current = request;
        if (current != null) {
            if (current.probe != null) { NativeGenerationProbe.end(current.probe); current.measured.add("native_pipeline", current.probe.result()); }
            current.measured.addProperty("elapsed_until_failure_ns", System.nanoTime() - current.started);
        }
        result.addProperty("failure", failure.toString());
        try { if (output != null) checkpoint(); }
        finally { finished = true; client.options.pauseOnLostFocus = originalPause; client.scheduleStop(); }
        org.slf4j.LoggerFactory.getLogger("unbound-parity-client").error("P5.8 actual client benchmark failed", failure);
    }

    private static void require(boolean valid, String message) { if (!valid) throw new IllegalStateException(message); }
}
