package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;

/** New default presets enter the logical world after native player membership is complete. */
public final class UnboundPresets {
    public static final Identifier BOOTSTRAP_BIOME = new Identifier("unbound", "preset_bootstrap");
    private static final RegistryKey<ChunkGeneratorSettings> BOOTSTRAP_SETTINGS = RegistryKey.of(RegistryKeys.CHUNK_GENERATOR_SETTINGS, BOOTSTRAP_BIOME);
    private static final RegistryKey<World> LOGICAL_OVERWORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld"));
    private static final ChunkTicketType<ChunkPos> SPAWN_SEARCH =
            ChunkTicketType.create("unbound_spawn_search", Comparator.comparingLong(ChunkPos::toLong));
    private static final Set<UUID> STARTING = new HashSet<>();
    private UnboundPresets() { }

    public static boolean isBootstrap(ChunkGenerator generator) {
        if (generator instanceof FlatChunkGenerator flat) return flat.getConfig().getBiome().getKey()
                .map(key -> key.getValue().equals(BOOTSTRAP_BIOME)).orElse(false);
        return generator instanceof NoiseChunkGenerator noise && noise.matchesSettings(BOOTSTRAP_SETTINGS)
                && generator.getBiomeSource().getBiomes().size() == 1
                && generator.getBiomeSource().getBiomes().stream().allMatch(biome -> biome.getKey()
                        .map(key -> key.getValue().equals(BOOTSTRAP_BIOME)).orElse(false));
    }

    /** Existing saved generators without the preset marker and retain their ordinary login flow. */
    public static void enter(ServerPlayerEntity player) {
        var source=player.getServerWorld();
        var server=player.getServer();
        ServerWorld target=server.getWorld(LOGICAL_OVERWORLD);
        if(!source.getRegistryKey().equals(World.OVERWORLD)||target==null
                ||!(target.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator selected)
                ||selected.preset().isEmpty()||!STARTING.add(player.getUuid()))return;
        if(!isBootstrap(source.getChunkManager().getChunkGenerator()) && !selected.preset().equals("flat")
                && !selected.preset().equals("single_biome_surface")) { STARTING.remove(player.getUuid());return; }
        if(!(target.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator)){
            STARTING.remove(player.getUuid());Unbound.LOGGER.error("UNBOUND preset is missing its logical Overworld");return;
        }
        SpawnPrepared prepared=target.getPersistentStateManager().getOrCreate(SpawnPrepared::read,SpawnPrepared::new,"unbound_preset_spawn");
        GameplayPosition destination=prepared.ready?GameplayAnchors.worldSpawn(target).position():GameplayPosition.blocks(
                new SpaceId(LOGICAL_OVERWORLD.getValue().toString()),ExactInteger.ZERO,ExactInteger.of(80),ExactInteger.ZERO);
        TeleportService.prepareWindow(target, destination).thenComposeAsync(ready -> {
            if (!ready.ok()) return CompletableFuture.failedFuture(new IllegalStateException(ready.message()));
            if (prepared.ready) return CompletableFuture.completedFuture(destination);
            return findSafeSpawn(target, destination).thenApply(feet -> {
                var frame = RebaseEngine.of(server).frameOf(target).state();
                GameplayAnchors.worldSpawnChanged(target, feet, 0);
                prepared.ready = true;
                prepared.markDirty();
                return frame.capture(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            });
        }, server).thenComposeAsync(at -> {
            if (server.getPlayerManager().getPlayer(player.getUuid()) != player || player.getServerWorld() != source)
                return CompletableFuture.completedFuture(new TeleportService.Result(true, "player left before spawn"));
            return TeleportService.teleport(player, at);
        }, server).whenCompleteAsync((arrived, failure) -> {
            STARTING.remove(player.getUuid());
            if (failure != null || !arrived.ok())
                Unbound.LOGGER.error("UNBOUND survival entry did not complete: {}", failure != null ? failure : arrived.message());
        }, server);
    }

    /** Search from the projected logical anchor and load each candidate through the native future. */
    private static CompletableFuture<BlockPos> findSafeSpawn(ServerWorld world, GameplayPosition anchor) {
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        var projected = frame.project(anchor);
        var center = new ChunkPos(BlockPos.ofFloored(projected.x(), projected.y(), projected.z()));
        var band = generator.nativeStratum().physicalBand(frame.verticalOrigin(), world.getBottomY(), world.getTopY())
                .orElseThrow(() -> new IllegalStateException("The initial spawn window has no native surface band"));
        var candidates = new ArrayList<ChunkPos>(9);
        candidates.add(center);
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            if (x != 0 || z != 0) candidates.add(new ChunkPos(center.x + x, center.z + z));
        }
        return searchSpawn(world, frame, band.minY() + 1, band.maxYExclusive() - 2, candidates, 0);
    }

    private static CompletableFuture<BlockPos> searchSpawn(ServerWorld world, FrameState frame, int bottom, int top,
            List<ChunkPos> candidates, int index) {
        var chunks = world.getChunkManager();
        var candidate = candidates.get(index);
        chunks.addTicket(SPAWN_SEARCH, candidate, 0, candidate);
        return chunks.getChunkFutureSyncOnMainThread(candidate.x, candidate.z, ChunkStatus.FULL, true)
                .thenApplyAsync(loaded -> {
                    if (RebaseEngine.of(world.getServer()).frameOf(world).state() != frame)
                        throw new IllegalStateException("Initial spawn moved while loading its surface");
                    Chunk chunk = loaded.left().orElseThrow(() -> new IllegalStateException("Initial spawn chunk unloaded"));
                    var feet = new BlockPos.Mutable();
                    for (int z = 2; z < 16; z += 4) for (int x = 2; x < 16; x += 4) {
                        int high = Math.min(top, chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) + 1);
                        for (int y = high; y >= bottom; y--) {
                            feet.set(candidate.getStartX() + x, y, candidate.getStartZ() + z);
                            if (safe(world, feet)) return feet.toImmutable();
                        }
                    }
                    if (index + 1 == candidates.size()) return makeSpawnFooting(world, frame, bottom, top, candidate);
                    return null;
                }, world.getServer()).whenCompleteAsync((position, error) ->
                        chunks.removeTicket(SPAWN_SEARCH, candidate, 0, candidate), world.getServer()).thenCompose(position ->
                        position != null ? CompletableFuture.completedFuture(position)
                                : searchSpawn(world, frame, bottom, top, candidates, index + 1));
    }

    /** An ocean-only start still needs solid, dry, mineable survival footing in the ready chunk. */
    private static BlockPos makeSpawnFooting(ServerWorld world, FrameState frame, int bottom, int top, ChunkPos chunk) {
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        int sea = ExactInteger.of(generator.getSeaLevel()).subtract(frame.originYBlocks())
                .max(ExactInteger.of(bottom)).min(ExactInteger.of(top)).intValueExact();
        int y = Math.max(bottom + 2, Math.min(top - 2, sea + 1));
        int centerX = chunk.getStartX() + 8, centerZ = chunk.getStartZ() + 8;
        for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) {
            world.setBlockState(new BlockPos(centerX + x, y - 1, centerZ + z), Blocks.GRASS_BLOCK.getDefaultState(), 3);
            for (int dy = 0; dy < 3; dy++) world.setBlockState(new BlockPos(centerX + x, y + dy, centerZ + z), Blocks.AIR.getDefaultState(), 3);
        }
        return new BlockPos(centerX, y, centerZ);
    }

    private static boolean safe(ServerWorld world,BlockPos feet) {
        BlockState ground=world.getBlockState(feet.down());
        return world.getBlockState(feet).isAir()&&world.getBlockState(feet.up()).isAir()
                &&ground.getFluidState().isEmpty()&&ground.isSolidBlock(world,feet.down())
                &&!ground.isOf(Blocks.MAGMA_BLOCK)&&!ground.isOf(Blocks.CACTUS)&&!ground.isOf(Blocks.CAMPFIRE)&&!ground.isOf(Blocks.SOUL_CAMPFIRE);
    }
    public static void reset(){STARTING.clear();}
    private static final class SpawnPrepared extends PersistentState {
        boolean ready;
        static SpawnPrepared read(NbtCompound nbt){var state=new SpawnPrepared();state.ready=nbt.getBoolean("ready");return state;}
        @Override public NbtCompound writeNbt(NbtCompound nbt){nbt.putBoolean("ready",ready);return nbt;}
    }
}
