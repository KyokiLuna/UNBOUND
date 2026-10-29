package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationStructureGeometry;
import net.minecraft.structure.ShiftableStructurePiece;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.Vec3i;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep the native averaging and translation; remove only its generation-owner intersection dependence. */
@Mixin(ShiftableStructurePiece.class)
public abstract class ShiftableStructureGeometryMixin {
    @Redirect(method = "adjustToAverageHeight", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/BlockBox;contains(Lnet/minecraft/util/math/Vec3i;)Z"))
    private boolean unbound$completeGenerationFootprint(BlockBox ownerBox, Vec3i column) {
        return GenerationStructureGeometry.acceptsColumn(ownerBox, column);
    }
}
