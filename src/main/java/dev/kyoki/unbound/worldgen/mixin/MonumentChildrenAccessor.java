package dev.kyoki.unbound.worldgen.mixin;

import java.util.List;
import net.minecraft.structure.OceanMonumentGenerator;
import net.minecraft.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Native Base.translate only shifts its outer box; reconstructed room pieces need the same finite frame shift. */
@Mixin(OceanMonumentGenerator.Base.class)
public interface MonumentChildrenAccessor {
    @Accessor("children") List<StructurePiece> unbound$children();
}
