package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;

/** New default presets enter the logical world after native player membership is complete. */
public final class UnboundPresets {
    public static final Identifier BOOTSTRAP_BIOME = new Identifier("unbound", "preset_bootstrap");
    private static final RegistryKey<ChunkGeneratorSettings> BOOTSTRAP_SETTINGS = RegistryKey.of(RegistryKeys.CHUNK_GENERATOR_SETTINGS, BOOTSTRAP_BIOME);
    private static final RegistryKey<World> LOGICAL_OVERWORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "overworld"));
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
        TeleportService.prepareWindow(target,destination).whenComplete((ready,error)->server.execute(()->{
            if(server.getPlayerManager().getPlayer(player.getUuid())!=player||player.getServerWorld()!=source){STARTING.remove(player.getUuid());return;}
            if(error!=null||!ready.ok()){
                STARTING.remove(player.getUuid());Unbound.LOGGER.error("UNBOUND could not prepare survival entry: {}",error!=null?error:ready.message());return;
            }
            try {
                GameplayPosition at=destination;
                if(!prepared.ready) {
                    BlockPos feet=findSafeSpawn(target);
                    GameplayAnchors.worldSpawnChanged(target,feet,0);
                    prepared.ready=true;prepared.markDirty();
                    var frame=RebaseEngine.of(server).frameOf(target).state();
                    at=GameplayPosition.capture(frame.space(),frame.origin().sectorX(),frame.ySector(),frame.origin().sectorZ(),feet.getX()+0.5,feet.getY(),feet.getZ()+0.5);
                }
                TeleportService.teleport(player,at).whenComplete((arrived,failure)->server.execute(()->{
                    STARTING.remove(player.getUuid());
                    if(failure!=null||!arrived.ok())Unbound.LOGGER.error("UNBOUND survival entry did not complete: {}",failure!=null?failure:arrived.message());
                }));
            }catch(RuntimeException failure){STARTING.remove(player.getUuid());Unbound.LOGGER.error("UNBOUND survival spawn preparation failed",failure);}
        }));
    }

    /** Search only the preserved native surface band, so an upper chart cut can never become the spawn surface. */
    public static BlockPos findSafeSpawn(ServerWorld world) {
        var generator=(LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        int top=generator.generationBand().getTopY()-2,bottom=generator.generationBand().getBottomY()+1;
        var feet=new BlockPos.Mutable();
        for(int radius=0;radius<=1;radius++)for(int cz=-radius;cz<=radius;cz++)for(int cx=-radius;cx<=radius;cx++) {
            if(radius!=0&&Math.abs(cx)!=radius&&Math.abs(cz)!=radius)continue;
            world.getChunk(cx,cz);
            for(int z=2;z<16;z+=4)for(int x=2;x<16;x+=4)for(int y=top;y>=bottom;y--) {
                feet.set(cx*16+x,y,cz*16+z);
                if(safe(world,feet))return feet.toImmutable();
            }
        }
        // An ocean-only start still needs solid, dry, mineable survival footing.
        int y=Math.max(bottom+2,Math.min(top-2,generator.getSeaLevel()+1));
        for(int z=-2;z<=2;z++)for(int x=-2;x<=2;x++) {
            world.setBlockState(new BlockPos(x,y-1,z),Blocks.GRASS_BLOCK.getDefaultState(),3);
            for(int dy=0;dy<3;dy++)world.setBlockState(new BlockPos(x,y+dy,z),Blocks.AIR.getDefaultState(),3);
        }
        return new BlockPos(0,y,0);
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
