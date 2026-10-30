package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.structure.DesertTempleGenerator;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.SwampHutGenerator;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import org.junit.jupiter.api.Test;

class StructureMetadataTest {
    @Test void shallowFieldsPreserveDeletesWholeValuesAndIndependentOwnerWrites() {
        var before = new NbtCompound(); before.putInt("HPos", -1); before.putString("obsolete", "remove");
        before.putBoolean("Cat", false); before.putBoolean("Witch", false); before.putIntArray("BB", new int[]{0, 64, 0, 7, 71, 9});
        var after = before.copy(); after.putInt("HPos", 73); after.putBoolean("Cat", true); after.remove("obsolete");
        var list = new NbtList(); list.add(NbtInt.of(4)); after.put("nested", list);
        after.putIntArray("BB", new int[]{0, 73, 0, 7, 80, 9});
        var patch = StructureMetadata.fields(before, after);
        after.getIntArray("BB")[1] = 999; list.add(NbtInt.of(99));
        var target = before.copy(); target.putBoolean("Witch", true); patch.apply(target);
        assertEquals(73, target.getInt("HPos")); assertTrue(target.getBoolean("Cat")); assertTrue(target.getBoolean("Witch"));
        assertFalse(target.contains("obsolete")); assertEquals(1, target.getList("nested", 3).size());
        assertArrayEquals(new int[]{0, 73, 0, 7, 80, 9}, target.getIntArray("BB"));
        target.getIntArray("BB")[1] = 1000;
        var second = before.copy(); patch.apply(second);
        assertEquals(73, second.getIntArray("BB")[1]); assertEquals(-1, before.getInt("HPos"));
        assertTrue(StructureMetadata.fields(before, before.copy()).empty());
    }

    @Test void realHutFlagsHeightAndBoundsSurviveWithoutMutatingInputPieces() {
        var fixture = fixture(); Structure structure = structure(StructureKeys.SWAMP_HUT);
        var piece = new SwampHutGenerator(Random.create(1), 0, 0);
        var before = start(structure, piece); var nbt = piece.toNbt(fixture.context());
        nbt.putInt("HPos", 73); nbt.putBoolean("Witch", true); nbt.putBoolean("Cat", true);
        int[] box = nbt.getIntArray("BB").clone(); box[1] += 9; box[4] += 9; nbt.putIntArray("BB", box);
        var after = start(structure, new SwampHutGenerator(nbt));
        var patch = StructureMetadata.compare(Map.of(structure, before), Map.of(structure, after), fixture.context());
        assertFalse(patch.empty());
        fixture.chunk().setStructureStart(structure, before);
        before.getBoundingBox(); // A replacement must not retain StructureStart's old cached bounding box.
        StructureMetadata.apply(patch, fixture.chunk(), fixture.context());
        var result = fixture.chunk().getStructureStart(structure);
        assertNotSame(before, result); assertNotSame(piece, result.getChildren().get(0));
        assertEquals(nbt, result.getChildren().get(0).toNbt(fixture.context()));
        assertEquals(box[1], result.getBoundingBox().getMinY());
        assertEquals(-1, piece.toNbt(fixture.context()).getInt("HPos"));
        assertFalse(piece.toNbt(fixture.context()).getBoolean("Cat"));
        result.getChildren().get(0).translate(0, 100, 0);
        var second = fixture(); second.chunk().setStructureStart(structure, before);
        StructureMetadata.apply(patch, second.chunk(), second.context());
        assertEquals(box[1], second.chunk().getStructureStart(structure).getChildren().get(0).getBoundingBox().getMinY());
    }

    @Test void realTempleChestFlagsMergeAndConflictsFollowOwnerOrder() {
        var fixture = fixture(); Structure structure = structure(StructureKeys.DESERT_PYRAMID);
        var piece = new DesertTempleGenerator(Random.create(2), 0, 0); var before = start(structure, piece);
        NbtCompound a = piece.toNbt(fixture.context()); a.putInt("HPos", 71); a.putBoolean("hasPlacedChest0", true);
        NbtCompound b = piece.toNbt(fixture.context()); b.putInt("HPos", 72); b.putBoolean("hasPlacedChest1", true);
        var first = StructureMetadata.compare(Map.of(structure, before), Map.of(structure, start(structure, new DesertTempleGenerator(a))), fixture.context());
        var second = StructureMetadata.compare(Map.of(structure, before), Map.of(structure, start(structure, new DesertTempleGenerator(b))), fixture.context());
        fixture.chunk().setStructureStart(structure, before);
        StructureMetadata.apply(first, fixture.chunk(), fixture.context()); StructureMetadata.apply(second, fixture.chunk(), fixture.context());
        NbtCompound result = fixture.chunk().getStructureStart(structure).getChildren().get(0).toNbt(fixture.context());
        assertEquals(72, result.getInt("HPos")); assertTrue(result.getBoolean("hasPlacedChest0")); assertTrue(result.getBoolean("hasPlacedChest1"));
        assertFalse(piece.toNbt(fixture.context()).getBoolean("hasPlacedChest0"));
        var reverse = fixture(); reverse.chunk().setStructureStart(structure, before);
        StructureMetadata.apply(second, reverse.chunk(), reverse.context()); StructureMetadata.apply(first, reverse.chunk(), reverse.context());
        assertEquals(71, reverse.chunk().getStructureStart(structure).getChildren().get(0).toNbt(reverse.context()).getInt("HPos"));
    }

    @Test void changedStartIdentityReferencesTypesOrChildCountsFailClosed() {
        var fixture = fixture(); Structure hut = structure(StructureKeys.SWAMP_HUT);
        var piece = new SwampHutGenerator(Random.create(3), 0, 0); var before = start(hut, piece);
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(), Map.of(hut, before), fixture.context()));
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(hut, before), Map.of(), fixture.context()));
        var referenced = new StructureStart(hut, before.getPos(), 1, new StructurePiecesList(List.of(piece)));
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(hut, before), Map.of(hut, referenced), fixture.context()));
        var larger = new StructureStart(hut, before.getPos(), 0, new StructurePiecesList(List.of(piece, piece)));
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(hut, before), Map.of(hut, larger), fixture.context()));
        var replaced = start(hut, new DesertTempleGenerator(Random.create(4), 0, 0));
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(hut, before), Map.of(hut, replaced), fixture.context()));
        var shifted = new StructureStart(hut, new ChunkPos(1, 0), 0, new StructurePiecesList(List.of(piece)));
        assertThrows(IllegalStateException.class, () -> StructureMetadata.compare(Map.of(hut, before), Map.of(hut, shifted), fixture.context()));
        assertTrue(StructureMetadata.compare(Map.of(hut, before), Map.of(hut, before), fixture.context()).empty());
    }

    @Test void everyReplacementIsValidatedBeforeAnyTargetStartChanges() {
        var fixture = fixture(); Structure hut = structure(StructureKeys.SWAMP_HUT), temple = structure(StructureKeys.DESERT_PYRAMID);
        var hutPiece = new SwampHutGenerator(Random.create(5), 0, 0);
        var templePiece = new DesertTempleGenerator(Random.create(6), 0, 0);
        var hutBefore = start(hut, hutPiece); var templeBefore = start(temple, templePiece);
        var hutNbt = hutPiece.toNbt(fixture.context()); hutNbt.putBoolean("Cat", true);
        var templeNbt = templePiece.toNbt(fixture.context()); templeNbt.putBoolean("hasPlacedChest0", true);
        var patch = StructureMetadata.compare(Map.of(hut, hutBefore, temple, templeBefore),
                Map.of(hut, start(hut, new SwampHutGenerator(hutNbt)), temple, start(temple, new DesertTempleGenerator(templeNbt))), fixture.context());
        fixture.chunk().setStructureStart(hut, hutBefore);
        var wrongIdentity = new StructureStart(temple, new ChunkPos(1, 0), 1, new StructurePiecesList(List.of(templePiece)));
        fixture.chunk().setStructureStart(temple, wrongIdentity);
        assertThrows(IllegalStateException.class, () -> StructureMetadata.apply(patch, fixture.chunk(), fixture.context()));
        assertSame(hutBefore, fixture.chunk().getStructureStart(hut));
        assertSame(wrongIdentity, fixture.chunk().getStructureStart(temple));
        assertFalse(hutPiece.toNbt(fixture.context()).getBoolean("Cat"));
    }

    @Test void completingRealPieceMetadataKeepsAStartReferenceIncrementedByLocate() {
        var fixture = fixture(); Structure temple = structure(StructureKeys.DESERT_PYRAMID);
        var piece = new DesertTempleGenerator(Random.create(7), 0, 0);
        var before = start(temple, piece);
        NbtCompound completed = piece.toNbt(fixture.context());
        completed.putInt("HPos", 73); completed.putBoolean("hasPlacedChest0", true);
        var patch = StructureMetadata.compare(Map.of(temple, before),
                Map.of(temple, start(temple, new DesertTempleGenerator(completed))), fixture.context());
        var published = start(temple, new DesertTempleGenerator(piece.toNbt(fixture.context())));
        published.incrementReferences();
        fixture.chunk().setStructureStart(temple, published);
        StructureMetadata.apply(patch, fixture.chunk(), fixture.context());
        var result = fixture.chunk().getStructureStart(temple);
        assertEquals(1, result.getReferences(), "feature metadata cannot reset an earlier locate(skipReferenced) increment");
        assertEquals(completed, result.getChildren().get(0).toNbt(fixture.context()));
        assertEquals(0, before.getReferences(), "private source references remain immutable");
    }

    private record Fixture(ProtoChunk chunk, StructureContext context) { }
    private static Fixture fixture() {
        var lookup = WorldgenSampling.registries();
        Registry<Biome> biomes = new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        return new Fixture(new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-64, 384), biomes, null),
                new StructureContext(null, DynamicRegistryManager.EMPTY, null));
    }
    private static Structure structure(net.minecraft.registry.RegistryKey<Structure> key) {
        return WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(key).value();
    }
    private static StructureStart start(Structure structure, StructurePiece piece) {
        return new StructureStart(structure, new ChunkPos(0, 0), 0, new StructurePiecesList(List.of(piece)));
    }
}
