package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeInterpolation;
import java.util.List;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ChunkNoiseSampler.class)
public abstract class NativeInterpolationMixin {
    @Shadow private int startBlockX;
    @Shadow int startBlockY;
    @Shadow private int startBlockZ;
    @Shadow int cellBlockX;
    @Shadow int cellBlockY;
    @Shadow int cellBlockZ;
    @Shadow long sampleUniqueIndex;
    @Shadow @Final List<ChunkNoiseSampler.DensityInterpolator> interpolators;

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateX(int blockX, double deltaX) {
        cellBlockX = blockX - startBlockX;
        NativeInterpolation.x(this, interpolators, deltaX);
    }

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateY(int blockY, double deltaY) {
        cellBlockY = blockY - startBlockY;
        NativeInterpolation.y(this, interpolators, deltaY);
    }

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateZ(int blockZ, double deltaZ) {
        cellBlockZ = blockZ - startBlockZ;
        ++sampleUniqueIndex;
        NativeInterpolation.z(this, interpolators, deltaZ);
    }
}
