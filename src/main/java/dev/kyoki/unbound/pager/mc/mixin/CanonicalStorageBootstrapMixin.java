package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.pager.mc.CanonicalStorageBootstrap;
import java.util.List;
import java.util.concurrent.Executor;
import java.nio.file.Path;
import com.mojang.datafixers.DataFixer;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.WorldGenerationProgressListener;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.random.RandomSequencesState;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.level.ServerWorldProperties;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.spawner.Spawner;
import net.minecraft.world.storage.EntityChunkDataAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Entity storage is constructed before region storage and before generator.bind; opt in before either opens. */
@Mixin(ServerWorld.class)
public abstract class CanonicalStorageBootstrapMixin {
    @Redirect(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/world/storage/EntityChunkDataAccess"))
    private EntityChunkDataAccess unbound$beforeIo(ServerWorld owner, Path directory, DataFixer fixer, boolean sync, Executor entityExecutor,
            MinecraftServer server, Executor executor, LevelStorage.Session session, ServerWorldProperties properties,
            RegistryKey<World> dimension, DimensionOptions options, WorldGenerationProgressListener progress, boolean debug, long seed,
            List<Spawner> spawners, boolean tickTime, RandomSequencesState random) {
        CanonicalStorageBootstrap.beforeEntityStorage(session, dimension, options);
        return new EntityChunkDataAccess(owner, directory, fixer, sync, entityExecutor);
    }
}
