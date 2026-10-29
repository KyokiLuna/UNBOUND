package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationRegion;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native code may reach the live accessor through toServerWorld(); retain its active private region. */
@Mixin(StructureAccessor.class)
public abstract class StructureRegionQueryMixin {
    @Inject(method = "getStructureAt(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/gen/structure/Structure;)Lnet/minecraft/structure/StructureStart;", at = @At("HEAD"), cancellable = true)
    private void unbound$regionBoundingBox(BlockPos pos, Structure structure, CallbackInfoReturnable<StructureStart> cir) {
        StructureAccessor routed = GenerationRegion.route((StructureAccessor)(Object)this);
        if (routed != null) cir.setReturnValue(routed.getStructureAt(pos, structure));
    }

    @Inject(method = "getStructureContaining(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/registry/RegistryKey;)Lnet/minecraft/structure/StructureStart;", at = @At("HEAD"), cancellable = true)
    private void unbound$regionKey(BlockPos pos, RegistryKey<Structure> key, CallbackInfoReturnable<StructureStart> cir) {
        StructureAccessor routed = GenerationRegion.route((StructureAccessor)(Object)this);
        if (routed != null) cir.setReturnValue(routed.getStructureContaining(pos, key));
    }

    @Inject(method = "getStructureContaining(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/registry/tag/TagKey;)Lnet/minecraft/structure/StructureStart;", at = @At("HEAD"), cancellable = true)
    private void unbound$regionTag(BlockPos pos, TagKey<Structure> tag, CallbackInfoReturnable<StructureStart> cir) {
        StructureAccessor routed = GenerationRegion.route((StructureAccessor)(Object)this);
        if (routed != null) cir.setReturnValue(routed.getStructureContaining(pos, tag));
    }

    @Inject(method = "getStructureContaining(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/gen/structure/Structure;)Lnet/minecraft/structure/StructureStart;", at = @At("HEAD"), cancellable = true)
    private void unbound$regionPiece(BlockPos pos, Structure structure, CallbackInfoReturnable<StructureStart> cir) {
        StructureAccessor routed = GenerationRegion.route((StructureAccessor)(Object)this);
        if (routed != null) cir.setReturnValue(routed.getStructureContaining(pos, structure));
    }
}
