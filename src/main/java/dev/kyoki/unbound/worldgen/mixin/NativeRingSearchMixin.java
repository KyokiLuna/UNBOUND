package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.worldgen.NativeRingSearch;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureSet;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructurePlacementCalculator.class)
abstract class NativeRingSearchMixin implements NativeRingSearch.Access {
    @Unique private NativeRingSearch<ConcentricRingsStructurePlacement> unbound$rings;

    @Override public void unbound$deferRings() { unbound$rings = new NativeRingSearch<>(); }
    @Override public boolean unbound$pendingRing(ConcentricRingsStructurePlacement placement) {
        return unbound$rings != null && unbound$rings.pending(placement);
    }

    // StructurePlacementCalculator.calculate's per-set lambda still builds both native indexes.
    @WrapOperation(method = "method_46711", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/gen/chunk/placement/StructurePlacementCalculator;calculateConcentricsRingPlacementPos(Lnet/minecraft/registry/entry/RegistryEntry;Lnet/minecraft/world/gen/chunk/placement/ConcentricRingsStructurePlacement;)Ljava/util/concurrent/CompletableFuture;"),
            require = 1, allow = 1)
    private CompletableFuture<List<ChunkPos>> unbound$deferSearch(StructurePlacementCalculator owner,
            RegistryEntry<StructureSet> set, ConcentricRingsStructurePlacement placement,
            Operation<CompletableFuture<List<ChunkPos>>> original) {
        if (unbound$rings == null) return original.call(owner, set, placement);
        return unbound$rings.defer(placement, () -> original.call(owner, set, placement));
    }

    // Only reached for an indexed placement, after tryCalculate and before the sole native join.
    @Inject(method = "getPlacementPositions", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;", remap = false),
            require = 1, allow = 1)
    private void unbound$startSearch(ConcentricRingsStructurePlacement placement, CallbackInfoReturnable<List<ChunkPos>> cir) {
        if (unbound$rings != null) unbound$rings.request(placement);
    }
}
