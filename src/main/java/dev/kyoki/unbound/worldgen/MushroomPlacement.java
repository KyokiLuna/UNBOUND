package dev.kyoki.unbound.worldgen;

import java.util.Optional;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.FeaturePlacementContext;
import net.minecraft.world.gen.feature.PlacedFeature;

/** Read the source band including this owner's earlier writes, excluding the write halo. */
final class MushroomPlacement extends FeaturePlacementContext {
    private final int bottom, end;

    MushroomPlacement(StructureWorldAccess region, ChunkGenerator generator, PlacedFeature placed, int bottom, int height) {
        super(region, generator, Optional.of(placed));
        this.bottom = bottom;
        end = bottom + height;
    }

    @Override public int getBottomY() { return bottom; }

    @Override public int getTopY(Heightmap.Type type, int x, int z) {
        if (type != Heightmap.Type.MOTION_BLOCKING) throw new IllegalArgumentException("Unverified mushroom heightmap");
        var predicate = type.getBlockPredicate();
        var cursor = new BlockPos.Mutable();
        for (int y = end - 1; y >= bottom; y--)
            if (predicate.test(getBlockState(cursor.set(x, y, z)))) return y + 1;
        return bottom;
    }
}
