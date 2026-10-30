package dev.kyoki.unbound.worldgen.mixin;

import net.minecraft.structure.StructurePiece;
import net.minecraft.util.math.BlockBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Constructors may recompute template bounds; a logical clone retains the full saved native box. */
@Mixin(StructurePiece.class)
public interface GenerationPieceBoundsAccessor {
    @Accessor("boundingBox") void unbound$setBoundingBox(BlockBox bounds);
}
