package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.util.List;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ChunkRegion is constructed by ChunkStatus before the generator's stage entry establishes its context. */
@Mixin(ChunkRegion.class)
public abstract class ChunkRegionRandomMixin {
    @Shadow @Final @Mutable private Random random;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$regionRandom(ServerWorld world, List<Chunk> chunks, ChunkStatus status, int placementRadius, CallbackInfo ci) {
        if (world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator) {
            ChunkPos center = chunks.get(chunks.size() / 2).getPos();
            random = Random.create(generator.capture().columnSeed(world.getSeed(), 0x524547494f4eL, center.getStartX(), center.getStartZ()));
        }
    }
}
