package dev.kyoki.unbound.worldgen.mixin;

import com.mojang.datafixers.util.Pair;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.LogicalStrongholds;
import java.util.Set;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.gen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkGenerator.class)
public abstract class StrongholdLocateMixin {
    @Inject(method = "locateStructure(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/registry/entry/RegistryEntryList;Lnet/minecraft/util/math/BlockPos;IZ)Lcom/mojang/datafixers/util/Pair;", at = @At("HEAD"), cancellable = true)
    private void unbound$captureLocate(ServerWorld world, RegistryEntryList<Structure> structures, BlockPos center, int radius,
                                      boolean skipReferenced, CallbackInfoReturnable<Pair<BlockPos, RegistryEntry<Structure>>> cir) {
        if ((Object) this instanceof LogicalChunkGenerator generator) {
            GenerationContext active = GenerationContext.current();
            if (active == null || active.generator() != generator)
                cir.setReturnValue(generator.context().call(() -> generator.locateStructure(world, structures, center, radius, skipReferenced)));
        }
    }

    @Inject(method = "locateConcentricRingsStructure", at = @At("HEAD"), cancellable = true)
    private void unbound$locateLocalRings(Set<RegistryEntry<Structure>> structures, ServerWorld world, StructureAccessor accessor,
            BlockPos center, boolean skipReferenced, ConcentricRingsStructurePlacement placement,
            CallbackInfoReturnable<Pair<BlockPos, RegistryEntry<Structure>>> cir) {
        GenerationContext context = GenerationContext.current();
        if (context != null && (Object) this instanceof LogicalChunkGenerator)
            cir.setReturnValue(LogicalStrongholds.locate(context, structures, world, accessor, center, skipReferenced, placement));
    }
}
