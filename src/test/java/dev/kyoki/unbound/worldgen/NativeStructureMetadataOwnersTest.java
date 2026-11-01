package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.structure.MineshaftGenerator;
import net.minecraft.structure.PoolStructurePiece;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.pool.EmptyPoolElement;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.gen.structure.MineshaftStructure;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class NativeStructureMetadataOwnersTest {
    private static final StructureContext CONTEXT = new StructureContext(null, DynamicRegistryManager.EMPTY, null);

    @Test void onlyUnplacedCobwebCorridorsExpandTheNativeMetadataHalo() {
        var active = corridor(112, -40, -96, true, false);
        var plain = corridor(-112, -40, 96, false, false);
        var done = corridor(-96, -40, -112, true, true);
        var room = new MineshaftGenerator.MineshaftRoom(0, Random.create(19), -80, 80, MineshaftStructure.Type.NORMAL);
        var crossing = new MineshaftGenerator.MineshaftCrossing(1, new BlockBox(-100, -40, 40, -96, -38, 44),
                Direction.NORTH, MineshaftStructure.Type.NORMAL);
        var stairs = new MineshaftGenerator.MineshaftStairs(pieceNbt(64, -40, 64));
        var start = start(mineshaft(), active, plain, done, room, crossing, stairs);
        var before = active.toNbt(CONTEXT).copy();
        var boxes = NativeStructureMetadataOwners.boxes(start, true, CONTEXT);
        assertEquals(List.of(active.getBoundingBox()), boxes);
        assertEquals(before, active.toNbt(CONTEXT), "selection cannot advance a piece's placement state");
        assertTrue(start.getBoundingBox().getBlockCountX() > boxes.get(0).getBlockCountX());
        boxes.get(0).move(1000, 0, 0);
        assertEquals(112, active.getBoundingBox().getMinX(), "candidate bounds cannot mutate source pieces");
    }

    @Test void nativeMineshaftWithoutAnUnplacedSpawnerNeedsNoExtraMetadataOwner() {
        var start = start(mineshaft(), corridor(-32, 12, -16, false, false), corridor(32, 12, 16, true, true));
        assertTrue(NativeStructureMetadataOwners.boxes(start, true, CONTEXT).isEmpty());
    }

    @Test void exactNativeJigsawPiecesNeedNoMetadataOwnerAndUnknownPiecesStillKeepTheirRange() {
        var jigsaw = structure(StructureKeys.VILLAGE_PLAINS);
        var piece = new PoolStructurePiece(null, EmptyPoolElement.INSTANCE, new BlockPos(32, 70, -48), 1,
                BlockRotation.NONE, new BlockBox(32, 70, -48, 47, 85, -33));
        var start = start(jigsaw, piece);
        var before = piece.toNbt(CONTEXT).copy();
        assertTrue(NativeStructureMetadataOwners.boxes(start, true, CONTEXT).isEmpty());
        assertEquals(before, piece.toNbt(CONTEXT), "selection cannot alter position, bounds, junctions or serialized pool data");
        assertEquals(List.of(start.getBoundingBox()), NativeStructureMetadataOwners.boxes(start, false, CONTEXT));
        var subclass = new PoolStructurePiece(null, EmptyPoolElement.INSTANCE, BlockPos.ORIGIN, 1,
                BlockRotation.NONE, new BlockBox(0, 70, 0, 15, 85, 15)) { };
        var custom = start(jigsaw, piece, subclass);
        assertEquals(List.of(custom.getBoundingBox()), NativeStructureMetadataOwners.boxes(custom, true, CONTEXT));
        var otherPiece = start(jigsaw, piece, corridor(0, 20, 0, false, false));
        assertEquals(List.of(otherPiece.getBoundingBox()), NativeStructureMetadataOwners.boxes(otherPiece, true, CONTEXT));
    }

    @Test void unprovenCallbacksForeignStructuresAndPieceSubclassesKeepTheWholeRange() {
        var nativeStart = start(mineshaft(), corridor(0, 20, 0, true, false));
        assertEquals(List.of(nativeStart.getBoundingBox()), NativeStructureMetadataOwners.boxes(nativeStart, false, CONTEXT));
        var customPiece = new MineshaftGenerator.MineshaftCorridor(pieceNbt(64, 20, 64)) { };
        var customStart = start(mineshaft(), corridor(0, 20, 0, true, false), customPiece);
        assertEquals(List.of(customStart.getBoundingBox()), NativeStructureMetadataOwners.boxes(customStart, true, CONTEXT));
        var foreign = start(structure(StructureKeys.SWAMP_HUT), corridor(0, 20, 0, true, false));
        assertEquals(List.of(foreign.getBoundingBox()), NativeStructureMetadataOwners.boxes(foreign, true, CONTEXT));
    }

    private static MineshaftGenerator.MineshaftCorridor corridor(int x, int y, int z, boolean cobwebs, boolean placed) {
        var nbt = pieceNbt(x, y, z); nbt.putBoolean("sc", cobwebs); nbt.putBoolean("hps", placed);
        return new MineshaftGenerator.MineshaftCorridor(nbt);
    }
    private static NbtCompound pieceNbt(int x, int y, int z) {
        // Bootstrap the native piece registry before the first direct native constructor.
        mineshaft();
        var nbt = new NbtCompound(); nbt.putIntArray("BB", new int[]{x, y, z, x + 2, y + 2, z + 14});
        nbt.putInt("O", Direction.SOUTH.getHorizontal()); nbt.putInt("GD", 0); nbt.putInt("MST", 0);
        nbt.putInt("Num", 3); return nbt;
    }
    private static Structure mineshaft() { return structure(StructureKeys.MINESHAFT); }
    private static Structure structure(net.minecraft.registry.RegistryKey<Structure> key) {
        return WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(key).value();
    }
    private static StructureStart start(Structure structure, StructurePiece... pieces) {
        return new StructureStart(structure, new ChunkPos(0, 0), 0, new StructurePiecesList(List.of(pieces)));
    }
}
