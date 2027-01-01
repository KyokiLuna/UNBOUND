package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.pager.mc.PristineTerrainChunk;
import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import dev.kyoki.unbound.worldgen.GenerationOrdering;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.LogicalTickScheduler;
import net.minecraft.block.Block;
import net.minecraft.fluid.Fluid;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.chunk.BlendingData;
import net.minecraft.world.tick.ChunkTickScheduler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldChunk.class)
public abstract class GenerationOrderMixin implements PristineTerrainChunk.TrackedChunk, dev.kyoki.unbound.simulation.SimulationCatchUp.TrackedChunk {
    @Shadow @Final private ChunkTickScheduler<Block> blockTickScheduler;
    @Shadow @Final private ChunkTickScheduler<Fluid> fluidTickScheduler;
    @Unique private boolean unbound$fresh;
    @Unique private boolean unbound$logical;
    @Unique private LogicalChunkGenerator unbound$generator;

    @Inject(method = "addChunkTickSchedulers", at = @At("HEAD"))
    private void unbound$resumeOrder(ServerWorld world, CallbackInfo ci) {
        if (!dev.kyoki.unbound.frame.RebaseEngine.isUnbound(world)) return;
        ((CanonicalTickMetadata.OrderFloor)world).unbound$resumeTickOrder(Math.max(
                CanonicalTickMetadata.nextOrder(blockTickScheduler), CanonicalTickMetadata.nextOrder(fluidTickScheduler)));
    }

    @Inject(method = "<init>(Lnet/minecraft/world/World;Lnet/minecraft/util/math/ChunkPos;Lnet/minecraft/world/chunk/UpgradeData;Lnet/minecraft/world/tick/ChunkTickScheduler;Lnet/minecraft/world/tick/ChunkTickScheduler;J[Lnet/minecraft/world/chunk/ChunkSection;Lnet/minecraft/world/chunk/WorldChunk$EntityLoader;Lnet/minecraft/world/gen/chunk/BlendingData;)V", at = @At("TAIL"))
    private void unbound$markLogical(World world, ChunkPos pos, UpgradeData upgrade, ChunkTickScheduler<Block> blocks, ChunkTickScheduler<Fluid> fluids,
            long inhabited, ChunkSection[] sections, WorldChunk.EntityLoader loader, BlendingData blending, CallbackInfo ci) {
        unbound$logical = world instanceof ServerWorld server && server.getChunkManager() != null
                && server.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator;
        if (unbound$logical) {
            unbound$generator = (LogicalChunkGenerator)((ServerWorld)world).getChunkManager().getChunkGenerator();
            ((LogicalTickScheduler<Block>)blocks).unbound$logical();
            ((LogicalTickScheduler<Fluid>)fluids).unbound$logical();
        }
    }

    @Inject(method = "<init>(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/world/chunk/ProtoChunk;Lnet/minecraft/world/chunk/WorldChunk$EntityLoader;)V", at = @At("TAIL"))
    private void unbound$normalizeInitialTicks(ServerWorld world, ProtoChunk proto, WorldChunk.EntityLoader loader, CallbackInfo ci) {
        if (!unbound$logical) return;
        unbound$fresh = true;
        ((LogicalTickScheduler<Block>)blockTickScheduler).unbound$normalizeFresh(block -> Registries.BLOCK.getId(block).toString());
        ((LogicalTickScheduler<Fluid>)fluidTickScheduler).unbound$normalizeFresh(fluid -> Registries.FLUID.getId(fluid).toString());
    }

    @Inject(method = "runPostProcessing", at = @At("HEAD"), cancellable = true)
    private void unbound$orderInitialUpdates(CallbackInfo ci) {
        if (!unbound$logical) return;
        var positions = ((WorldChunk)(Object)this).getPostProcessingLists();
        // ChunkSerializer:134-137 reads a saved FULL chunk through the base constructor, so the
        // transient fresh flag is absent even when :171-175 restores unexecuted generation work.
        // Keep the original fresh scope as well: block entities and upgrade work run after the lists.
        boolean initial = unbound$fresh || GenerationOrdering.hasPending(positions);
        GenerationContext active = GenerationContext.current();
        boolean captured = active != null && active.generator() == unbound$generator;
        if (initial && (!captured || !GenerationOrdering.inPostProcessing())) {
            WorldChunk chunk = (WorldChunk)(Object)this;
            GenerationContext context = captured ? active : unbound$generator.capture();
            context.run(() -> GenerationOrdering.postProcessing(chunk.getWorld().getTime(), chunk::runPostProcessing));
            ci.cancel();
            return;
        }
        if (initial) GenerationOrdering.postProcessing(positions);
    }

    @Inject(method = "runPostProcessing", at = @At("TAIL"))
    private void unbound$initialized(CallbackInfo ci) { unbound$fresh = false; }

    @Unique private PristineTerrainChunk.Candidate unbound$baseline;

    @Override public PristineTerrainChunk.Candidate unbound$pristineBaseline() { return unbound$baseline; }
    @Override public void unbound$pristineBaseline(PristineTerrainChunk.Candidate candidate) { unbound$baseline = candidate; }

    @Inject(method = "<init>(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/world/chunk/ProtoChunk;Lnet/minecraft/world/chunk/WorldChunk$EntityLoader;)V", at = @At("TAIL"))
    private void unbound$freshBaseline(ServerWorld world, ProtoChunk proto, WorldChunk.EntityLoader loader, CallbackInfo ci) {
        unbound$baseline = PristineTerrainChunk.fresh(world, (WorldChunk) (Object) this, proto);
    }
    @Unique private long unbound$lastSimulation = -1;
    @Unique private int unbound$randomTickSpeed;
    @Unique private boolean unbound$catchUpPending;
    @Unique private boolean unbound$simulationRead;
    @Override public long unbound$lastSimulation() { return unbound$lastSimulation; }
    @Override public int unbound$randomTickSpeed() { return unbound$randomTickSpeed; }
    @Override public boolean unbound$catchUpPending() { return unbound$catchUpPending; }
    @Override public boolean unbound$simulationRead() { return unbound$simulationRead; }
    @Override public void unbound$simulationRead(boolean value) { unbound$simulationRead = value; }
    @Override public void unbound$simulation(long time, int speed, boolean pending) {
        unbound$lastSimulation = time; unbound$randomTickSpeed = speed; unbound$catchUpPending = pending;
    }
    @Inject(method = "disableTickSchedulers", at = @At("HEAD"))
    private void unbound$catchUpBeforeActivation(long time, CallbackInfo ci) {
        WorldChunk chunk = (WorldChunk)(Object)this;
        if (chunk.getWorld() instanceof ServerWorld server)
            dev.kyoki.unbound.simulation.SimulationCatchUp.activate(server, chunk, time);
    }

    /** Native FULL conversion registers BE tickers before its neighborhood activation future finishes. */
    @Inject(method = "canTickBlockEntity", at = @At("HEAD"), cancellable = true)
    private void unbound$waitForCatchUp(net.minecraft.util.math.BlockPos pos,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (unbound$catchUpPending || dev.kyoki.unbound.simulation.CanonicalPageSimulation.pending((WorldChunk)(Object)this)) callback.setReturnValue(false);
    }

}
