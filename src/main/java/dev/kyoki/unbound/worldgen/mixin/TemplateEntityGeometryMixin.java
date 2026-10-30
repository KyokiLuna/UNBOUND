package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationEntityGeometry;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserve native template placement; select generated sub-block geometry before chart translation. */
@Mixin(StructureTemplate.class)
public abstract class TemplateEntityGeometryMixin {
    @Redirect(method="spawnEntities",at=@At(value="INVOKE",target="Lnet/minecraft/util/math/Vec3d;add(DDD)Lnet/minecraft/util/math/Vec3d;"),require=1,expect=1)
    private Vec3d unbound$generatedEntityOffset(Vec3d local,double x,double y,double z) {
        return GenerationEntityGeometry.translate(local,x,y,z);
    }
}
