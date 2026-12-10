package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NativeCellInterpolation;
import dev.kyoki.unbound.worldgen.NativeInterpolation;
import dev.kyoki.unbound.worldgen.NativeSolidCells;
import java.util.List;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ChunkNoiseSampler.class)
public abstract class NativeInterpolationMixin implements NativeSolidCells.Emission, NativeCellInterpolation.Cursor {
    @Shadow private int startBlockX;
    @Shadow int startBlockY;
    @Shadow private int startBlockZ;
    @Shadow int cellBlockX;
    @Shadow int cellBlockY;
    @Shadow int cellBlockZ;
    @Shadow long sampleUniqueIndex;
    @Shadow int index;
    @Shadow boolean isInInterpolationLoop;
    @Shadow boolean isSamplingForCaches;
    @Shadow @Final List<ChunkNoiseSampler.DensityInterpolator> interpolators;
    @Shadow @Final int horizontalCellBlockCount;
    @Unique private boolean unbound$solidCell;

    @Override public boolean unbound$samplesCellCache() { return isInInterpolationLoop && isSamplingForCaches; }

    @Override public void unbound$completeCellCacheCursor() {
        // Same terminal cursor as the admitted native 4×8×4 EachApplier.fill.
        cellBlockX = 3;
        cellBlockY = 0;
        cellBlockZ = 3;
        index = 128;
    }

    @Override public boolean unbound$solidCell() { return unbound$solidCell; }
    @Override public void unbound$solidCell(boolean value) { unbound$solidCell = value; }

    @Override public boolean unbound$consumeSolidCell(DensityFunction.NoisePos position) {
        if (!unbound$solidCell || position != (Object)this) return false;
        int last = horizontalCellBlockCount - 1;
        if (cellBlockY == 0 && cellBlockX == last && cellBlockZ == last) unbound$solidCell = false;
        return true;
    }

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateX(int blockX, double deltaX) {
        cellBlockX = blockX - startBlockX;
        if (!unbound$solidCell || cellBlockY == 0 && cellBlockX == horizontalCellBlockCount - 1)
            NativeInterpolation.x(this, interpolators, deltaX);
    }

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateY(int blockY, double deltaY) {
        cellBlockY = blockY - startBlockY;
        if (!unbound$solidCell || cellBlockY == 0)
            NativeInterpolation.y(this, interpolators, deltaY);
    }

    /**
     * @author Codex
     * @reason Preserve native state order while removing only admitted interpolation callback allocation.
     */
    @Overwrite public void interpolateZ(int blockZ, double deltaZ) {
        cellBlockZ = blockZ - startBlockZ;
        ++sampleUniqueIndex;
        int last = horizontalCellBlockCount - 1;
        if (!unbound$solidCell || cellBlockY == 0 && cellBlockX == last && cellBlockZ == last)
            NativeInterpolation.z(this, interpolators, deltaZ);
    }
}
