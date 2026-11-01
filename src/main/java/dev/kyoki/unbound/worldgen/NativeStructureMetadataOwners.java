package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.structure.MineshaftGenerator;
import net.minecraft.structure.PoolStructurePiece;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockBox;
import net.minecraft.world.gen.structure.MineshaftStructure;
import net.minecraft.world.gen.structure.JigsawStructure;

/** Native metadata callbacks that can require a decoration owner outside the ordinary feature halo. */
final class NativeStructureMetadataOwners {
    private NativeStructureMetadataOwners() { }

    static List<BlockBox> boxes(StructureStart start, boolean nativeFeatureGraph, StructureContext context) {
        // An unknown feature/decorator/processor may mutate any referenced start. Retain the
        // complete original owner range unless the caller has proved the whole native graph.
        if (!nativeFeatureGraph)
            return List.of(start.getBoundingBox());
        if (start.getStructure().getClass() == JigsawStructure.class) {
            for (var piece : start.getChildren()) if (piece.getClass() != PoolStructurePiece.class)
                return List.of(start.getBoundingBox());
            // Exact native pool pieces only delegate placement. Their position, bounds,
            // junctions and serialized pool data never change; JigsawStructure inherits the
            // empty postPlace. The graph proof includes every template pool and callback.
            return List.of();
        }
        if (start.getStructure().getClass() != MineshaftStructure.class)
            return List.of(start.getBoundingBox());
        var selected = new ArrayList<BlockBox>();
        for (var piece : start.getChildren()) {
            Class<?> type = piece.getClass();
            if (type == MineshaftGenerator.MineshaftCorridor.class) {
                var nbt = piece.toNbt(context);
                // MineshaftGenerator:430-499 only writes hasSpawner, guarded by these flags.
                // StructureStart.place invokes generate only in intersecting owner boxes.
                if (nbt.getBoolean("sc") && !nbt.getBoolean("hps")) {
                    var box = piece.getBoundingBox();
                    selected.add(new BlockBox(box.getMinX(), box.getMinY(), box.getMinZ(),
                            box.getMaxX(), box.getMaxY(), box.getMaxZ()));
                }
            } else if (type != MineshaftGenerator.MineshaftCrossing.class
                    && type != MineshaftGenerator.MineshaftStairs.class
                    && type != MineshaftGenerator.MineshaftRoom.class) {
                // Subclasses may override generate or serialization; exact native classes only.
                return List.of(start.getBoundingBox());
            }
        }
        // Native MineshaftStructure inherits the empty Structure.postPlace callback. All other
        // native mineshaft piece fields are immutable during placement; no owner can patch them.
        return List.copyOf(selected);
    }
}
