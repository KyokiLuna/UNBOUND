package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalBlockPosition;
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
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;

/** New default presets enter the logical world after native player membership is complete. */
public final class UnboundPresets {
    public static final Identifier BOOTSTRAP_BIOME = new Identifier("unbound", "preset_bootstrap");
    private static final RegistryKey<ChunkGeneratorSettings> BOOTSTRAP_SETTINGS = RegistryKey.of(RegistryKeys.CHUNK_GENERATOR_SETTINGS, BOOTSTRAP_BIOME);
    private static final RegistryKey<World> LOGICAL_OVERWORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld"));
    private static final ExactInteger INITIAL_SPAWN_Y = ExactInteger.of(60);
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
        if(!source.getRegistryKey().equals(World.OVERWORLD)||RebaseEngine.isUnbound(source)||target==null
                ||!(target.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator selected)
                ||selected.preset().isEmpty()||!STARTING.add(player.getUuid()))return;
        if(!isBootstrap(source.getChunkManager().getChunkGenerator()) && !selected.preset().equals("flat")
                && !selected.preset().equals("single_biome_surface")) { STARTING.remove(player.getUuid());return; }
        if(!(target.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator)){
            STARTING.remove(player.getUuid());Unbound.LOGGER.error("UNBOUND preset is missing its logical Overworld");return;
        }
        SpawnPrepared prepared=target.getPersistentStateManager().getOrCreate(SpawnPrepared::read,SpawnPrepared::new,"unbound_preset_spawn");
        GameplayPosition destination=prepared.ready?GameplayAnchors.worldSpawn(target).position():GameplayPosition.blocks(
                new SpaceId(LOGICAL_OVERWORLD.getValue().toString()),ExactInteger.ZERO,INITIAL_SPAWN_Y,ExactInteger.ZERO);
        TeleportService.prepareWindow(target, destination).thenComposeAsync(ready -> {
            if (!ready.ok()) return CompletableFuture.failedFuture(new IllegalStateException(ready.message()));
            if (prepared.ready) return CompletableFuture.completedFuture(GameplayAnchors.worldSpawn(target).position());
            return findSafeSpawn(target, destination).thenApply(feet -> {
                // Another first join can have published the world spawn while terrain was loading.
                if (prepared.ready) return GameplayAnchors.worldSpawn(target).position();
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

    /** Resolve a fresh spawn in the current window without changing a saved world spawn. Called on the server thread. */
    public static CompletableFuture<BlockPos> findSafeSpawn(ServerWorld world, GameplayPosition anchor) {
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        var projected = anchor.projectBlock(frame.origin(), frame.verticalOrigin());
        var center = new ChunkPos(projected.x() >> 4, projected.z() >> 4);
        var band = generator.nativeStratum().physicalBand(frame.verticalOrigin(), world.getBottomY(), world.getTopY())
                .orElseThrow(() -> new IllegalStateException("The initial spawn window has no native surface band"));
        var candidates = new ArrayList<ChunkPos>(9);
        candidates.add(center);
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            if (x != 0 || z != 0) candidates.add(new ChunkPos(center.x + x, center.z + z));
        }
        int top = Math.min(band.maxYExclusive(), world.getTopY() - 2);
        return searchSpawn(world, frame, projected, band.minY() + 1, top, candidates, 0);
    }

    private static CompletableFuture<BlockPos> searchSpawn(ServerWorld world, FrameState frame,
            PhysicalBlockPosition preferred, int bottom, int top, List<ChunkPos> candidates, int index) {
        var chunks = world.getChunkManager();
        var candidate = candidates.get(index);
        chunks.addTicket(SPAWN_SEARCH, candidate, 0, candidate);
        return TravelChunkRequests.full(world, candidate)
                .thenApplyAsync(chunk -> {
                    if (RebaseEngine.of(world.getServer()).frameOf(world).state() != frame)
                        throw new IllegalStateException("Initial spawn moved while loading its surface");
                    SpawnSite best = naturalSpawn(world, chunk, preferred, bottom, top, null);
                    // Improve the elevation using already-ready terrain, not extra synchronous loads
                    // or a broad search for a mathematically perfect elevation on a mountain seed.
                    for (int i = index + 1; i < candidates.size(); i++) {
                        ChunkPos neighbor = candidates.get(i);
                        var resident = chunks.getWorldChunk(neighbor.x, neighbor.z);
                        if (resident != null) best = naturalSpawn(world, resident, preferred, bottom, top, best);
                    }
                    if (best != null) return best.feet();
                    if (index + 1 == candidates.size()) return makeSpawnFooting(world, frame, preferred, bottom, top, chunk);
                    return null;
                }, world.getServer()).whenCompleteAsync((position, error) ->
                        chunks.removeTicket(SPAWN_SEARCH, candidate, 0, candidate), world.getServer()).thenCompose(position ->
                        position != null ? CompletableFuture.completedFuture(position)
                                : searchSpawn(world, frame, preferred, bottom, top, candidates, index + 1));
    }

    private static SpawnSite naturalSpawn(ServerWorld world, Chunk chunk, PhysicalBlockPosition preferred,
            int bottom, int top, SpawnSite best) {
        var pos = chunk.getPos();
        var feet = new BlockPos.Mutable();
        var support = new BlockPos.Mutable();
        int skyCeiling = spawnSkyCeiling(chunk);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            // WORLD_SURFACE includes liquids, leaves and transparent roofs. Never walk down
            // from an unsuitable surface into a pocket that has two air blocks but no open sky.
            int y = surfaceY(chunk, x, z, bottom - 1, skyCeiling) + 1;
            // The native SKY source also includes canonical blockers beyond this physical window.
            if (y < bottom || y > top || y < chunk.getChunkSkyLight().get(x, z)) continue;
            feet.set(pos.getStartX() + x, y, pos.getStartZ() + z);
            if (better(feet, preferred, best) && safe(world, chunk, feet, support)) best = site(feet, preferred);
        }
        return best;
    }

    /** An ocean-only start still needs dry footing, without deleting fluids, builds, or overhangs. */
    private static BlockPos makeSpawnFooting(ServerWorld world, FrameState frame, PhysicalBlockPosition preferred,
            int bottom, int top, Chunk chunk) {
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        int sea = ExactInteger.of(generator.getSeaLevel()).subtract(frame.originYBlocks())
                .max(ExactInteger.of(bottom)).min(ExactInteger.of(top - 1)).intValueExact();
        int skyCeiling = spawnSkyCeiling(chunk);
        int[][] clearance = new int[16][16];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            clearance[z][x] = Math.max(surfaceY(chunk, x, z, bottom - 1, skyCeiling) + 2,
                    chunk.getChunkSkyLight().get(x, z) + 1);
        SpawnSite best = null;
        var feet = new BlockPos.Mutable();
        var probe = new BlockPos.Mutable();
        for (int z = 2; z < 14; z++) for (int x = 2; x < 14; x++) {
            int y = Math.max(bottom, sea + 1);
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++)
                y = Math.max(y, clearance[z + dz][x + dx]);
            if (y > top) continue;
            feet.set(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z);
            if (better(feet, preferred, best) && clearFootprint(chunk, feet, probe)) best = site(feet, preferred);
        }
        if (best == null) throw new IllegalStateException("No exposed initial spawn or clear footing in the native surface band");
        for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) {
            world.setBlockState(best.feet().add(x, -1, z), Blocks.GRASS_BLOCK.getDefaultState(), 3);
        }
        return best.feet();
    }

    private static boolean clearFootprint(Chunk chunk, BlockPos feet, BlockPos.Mutable probe) {
        for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) for (int y = -1; y <= 1; y++)
            if (!chunk.getBlockState(probe.set(feet.getX() + x, feet.getY() + y, feet.getZ() + z)).isAir()) return false;
        return true;
    }

    private static int spawnSkyCeiling(Chunk chunk) {
        var sky = CanonicalSkyDomain.of(chunk.getChunkSkyLight());
        // D30 partitions the original Overworld atmosphere from separate groups of upper islands.
        return sky != null && sky.layered() ? sky.islandStart() : chunk.getTopY();
    }

    private static int surfaceY(Chunk chunk, int x, int z, int bottom, int skyCeiling) {
        int high = chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z);
        if (high < skyCeiling) return high;
        // Only columns with a separate island above the native atmosphere need a capped
        // scan. Skip air sections and inspect real geometry rather than treating the cutoff as sky.
        for (int sectionY = (skyCeiling - 1) >> 4; sectionY >= bottom >> 4; sectionY--) {
            var section = chunk.getSection(chunk.sectionCoordToIndex(sectionY));
            if (section.isEmpty()) continue;
            int start = Math.min(skyCeiling - 1, sectionY * 16 + 15);
            int end = Math.max(bottom, sectionY * 16);
            for (int y = start; y >= end; y--)
                if (!section.getBlockState(x, y & 15, z).isAir()) return y;
        }
        return bottom - 1;
    }

    private record SpawnSite(BlockPos feet, int elevationError, int horizontalError) { }

    private static SpawnSite site(BlockPos feet, PhysicalBlockPosition preferred) {
        return new SpawnSite(feet.toImmutable(), Math.abs(feet.getY() - preferred.y()), horizontalError(feet, preferred));
    }

    private static boolean better(BlockPos feet, PhysicalBlockPosition preferred, SpawnSite best) {
        if (best == null) return true;
        int error = Math.abs(feet.getY() - preferred.y());
        return error < best.elevationError() || error == best.elevationError() && horizontalError(feet, preferred) < best.horizontalError();
    }

    private static int horizontalError(BlockPos feet, PhysicalBlockPosition preferred) {
        int dx = feet.getX() - preferred.x(), dz = feet.getZ() - preferred.z();
        return dx * dx + dz * dz;
    }

    private static boolean safe(ServerWorld world, Chunk chunk, BlockPos feet, BlockPos.Mutable probe) {
        if (!chunk.getBlockState(feet).isAir() || !chunk.getBlockState(probe.set(feet.getX(), feet.getY() + 1, feet.getZ())).isAir())
            return false;
        probe.set(feet.getX(), feet.getY() - 1, feet.getZ());
        BlockState ground = chunk.getBlockState(probe);
        return ground.getFluidState().isEmpty() && ground.isSolidBlock(world, probe)
                &&!ground.isOf(Blocks.MAGMA_BLOCK)&&!ground.isOf(Blocks.CACTUS)&&!ground.isOf(Blocks.CAMPFIRE)&&!ground.isOf(Blocks.SOUL_CAMPFIRE);
    }
    public static void reset(){STARTING.clear();}
    private static final class SpawnPrepared extends PersistentState {
        boolean ready;
        static SpawnPrepared read(NbtCompound nbt){var state=new SpawnPrepared();state.ready=nbt.getBoolean("ready");return state;}
        @Override public NbtCompound writeNbt(NbtCompound nbt){nbt.putBoolean("ready",ready);return nbt;}
    }
}
