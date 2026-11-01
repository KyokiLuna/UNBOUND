package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.carver.CarvingMask;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.tick.SimpleTickScheduler;

/**
 * Immutable CARVERS input or completed FEATURES output. Unlike ChunkSerializer.deserialize,
 * constructing a private ProtoChunk publishes no POI or lighting state into the real world.
 * Copies follow ProtoChunk:59-66, ChunkSection:32-35, SimpleTickScheduler:63-66 and StructurePiecesList:58-78.
 */
public final class GenerationChunkSnapshot {
    private final ChunkPos pos;
    private final ChunkStatus status;
    private final HeightLimitView height;
    private final Registry<Biome> biomes;
    private final StructureContext structures;
    private final GenerationContext captured;
    private final ChunkSection[] sections;
    private final Map<Heightmap.Type, long[]> heightmaps = new EnumMap<>(Heightmap.Type.class);
    private final Map<GenerationStep.Carver, long[]> masks = new EnumMap<>(GenerationStep.Carver.class);
    private final Map<Structure, Start> starts = new HashMap<>();
    private final Map<Structure, long[]> references = new HashMap<>();
    private final List<BlockEntityState> blockEntities = new ArrayList<>();
    private final List<NbtCompound> entities = new ArrayList<>();
    private final short[][] postprocessing;
    private final NbtList blockTicks, fluidTicks;
    private final NbtCompound upgrade;
    private final long inhabitedTime;
    private final boolean needsSaving;

    private record BlockEntityState(BlockPos pos, NbtCompound nbt, boolean live) { }
    private record Start(ChunkPos pos, int references, NbtList children, boolean valid) { }

    private GenerationChunkSnapshot(ProtoChunk source, Registry<Biome> biomes, StructureContext structures) {
        if ((source.getStatus() != ChunkStatus.CARVERS && source.getStatus() != ChunkStatus.FEATURES)
                || source.isLightOn() || source.getBlendingData() != null || source.hasBelowZeroRetrogen())
            throw new IllegalArgumentException("Source snapshots require an unlit, fresh CARVERS or FEATURES chunk");
        this.pos = source.getPos();
        this.status = source.getStatus();
        this.height = HeightLimitView.create(source.getBottomY(), source.getHeight());
        this.biomes = biomes;
        this.structures = structures;
        this.captured = GenerationContext.current();
        this.sections = copySections(source.getSectionArray());
        this.upgrade = source.getUpgradeData().toNbt().copy();
        this.inhabitedTime = source.getInhabitedTime();
        this.needsSaving = source.needsSaving();
        for (var entry : source.getHeightmaps()) heightmaps.put(entry.getKey(), entry.getValue().asLongArray().clone());
        for (GenerationStep.Carver step : GenerationStep.Carver.values()) {
            CarvingMask mask = source.getCarvingMask(step);
            if (mask != null) masks.put(step, mask.getMask());
        }
        source.getStructureStarts().forEach((structure, start) -> {
            var children = new StructurePiecesList(start.getChildren());
            starts.put(structure, new Start(start.getPos(), start.getReferences(), (NbtList) children.toNbt(structures), start.hasChildren()));
        });
        source.getStructureReferences().forEach((structure, refs) -> references.put(structure, refs.toLongArray()));
        for (BlockPos p : source.getBlockEntityPositions()) {
            NbtCompound nbt = source.getPackedBlockEntityNbt(p);
            if (nbt == null) throw new IllegalStateException("Block entity has no serializable state at " + p);
            blockEntities.add(new BlockEntityState(p.toImmutable(), nbt.copy(), source.getBlockEntity(p) != null));
        }
        for (NbtCompound entity : source.getEntities()) entities.add(entity.copy());
        this.postprocessing = new short[source.getPostProcessingLists().length][];
        for (int i = 0; i < postprocessing.length; i++) {
            var list = source.getPostProcessingLists()[i];
            if (list != null) postprocessing[i] = list.toShortArray();
        }
        var ticks = source.getTickSchedulers();
        this.blockTicks = ((NbtList) ticks.blocks().toNbt(0, block -> Registries.BLOCK.getId(block).toString())).copy();
        this.fluidTicks = ((NbtList) ticks.fluids().toNbt(0, fluid -> Registries.FLUID.getId(fluid).toString())).copy();
    }

    /** Capture an immutable stage result; subsequent consumers always receive private mutable copies. */
    public static GenerationChunkSnapshot capture(ProtoChunk source, Registry<Biome> biomes, StructureContext structures) {
        return new GenerationChunkSnapshot(source, biomes, structures);
    }

    public ChunkPos pos() { return pos; }

    /**
     * A lower-stage view of completed native CARVERS data. Native terrain stages do not alter
     * BIOMES or structure metadata; private neighbors need those values, never completed blocks.
     */
    ProtoChunk biomesView() {
        if (status != ChunkStatus.CARVERS) throw new IllegalArgumentException("Biome reuse requires a CARVERS source");
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
        projectBiomesTo(chunk, 0);
        copyStructuresInto(chunk);
        chunk.setStatus(ChunkStatus.BIOMES);
        return chunk;
    }

    /** Native terrain stages leave BIOMES unchanged; project only their owned immutable palettes. */
    void projectBiomesTo(Chunk target, int dy) {
        if (status != ChunkStatus.CARVERS) throw new IllegalArgumentException("Biome reuse requires a CARVERS source");
        if (!pos.equals(target.getPos()) || (dy & 15) != 0)
            throw new IllegalArgumentException("Biome projection requires the same aligned column");
        var destination = target.getSectionArray();
        for (int i = 0; i < destination.length; i++) {
            int sourceY = Math.subtractExact(target.sectionIndexToCoord(i) * 16, dy);
            var palette = sourceY >= height.getBottomY() && sourceY < height.getTopY()
                    ? copyBiomes(sections[(sourceY - height.getBottomY()) / 16].getBiomeContainer())
                    : new PalettedContainer<RegistryEntry<Biome>>(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.THE_VOID), PalettedContainer.PaletteProvider.BIOME);
            destination[i] = new ChunkSection(destination[i].getBlockStateContainer(), palette);
        }
    }

    /** Conservative retained payload, including native palettes and all privately owned persistent records. */
    long retainedBytes() {
        long bytes = 512L + 8L * sections.length + 96L * (heightmaps.size() + masks.size() + starts.size() + references.size());
        for (var section : sections) bytes = StructureMetadata.retainedSum(bytes, 512L + 4L * section.getPacketSize());
        for (long[] data : heightmaps.values()) bytes = StructureMetadata.retainedSum(bytes, 24L + 8L * data.length);
        for (long[] data : masks.values()) bytes = StructureMetadata.retainedSum(bytes, 24L + 8L * data.length);
        for (long[] data : references.values()) bytes = StructureMetadata.retainedSum(bytes, 24L + 8L * data.length);
        for (var start : starts.values()) bytes = StructureMetadata.retainedSum(bytes, 96L + StructureMetadata.retainedNbtBytes(start.children()));
        for (var entity : blockEntities) bytes = StructureMetadata.retainedSum(bytes, 80L + StructureMetadata.retainedNbtBytes(entity.nbt()));
        for (var entity : entities) bytes = StructureMetadata.retainedSum(bytes, 24L + StructureMetadata.retainedNbtBytes(entity));
        for (short[] data : postprocessing) if (data != null) bytes = StructureMetadata.retainedSum(bytes, 24L + 2L * data.length);
        bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(blockTicks));
        bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(fluidTicks));
        return StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(upgrade));
    }

    /** Every caller gets independent sections, palettes, BEs, queues, masks, references and structure pieces. */
    public ProtoChunk instantiate() { return instantiate(false); }

    /** Private feature metadata with section terrain copied only when that owner actually writes it. */
    ProtoChunk featureView() { return instantiate(true); }

    /**
     * Confined to the native lighting pass, which reads section blocks and writes only
     * its shell's ChunkSkyLight cache (Chunk:449-450, ChunkSkyLight:38-77).
     * BlockView queries retain private live and pending block entities; structures,
     * population records and heightmaps are not inputs to native lighting.
     * Mutable feature and population recipients use their own instantiate()/featureView() shells.
     */
    ProtoChunk lightingView() {
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, sections,
                new SimpleTickScheduler<>(), new SimpleTickScheduler<>(), height, biomes, null) {
            @Override public BlockState setBlockState(BlockPos at, BlockState state, boolean moved) {
                throw new UnsupportedOperationException("Immutable lighting geometry cannot receive terrain writes");
            }
        };
        chunk.setStatus(status);
        chunk.setInhabitedTime(inhabitedTime);
        copyBlockEntitiesInto(chunk);
        chunk.setNeedsSaving(needsSaving);
        return chunk;
    }

    private ProtoChunk instantiate(boolean featureCopyOnWrite) {
        var blocks = SimpleTickScheduler.tick(blockTicks.copy(), id -> Registries.BLOCK.getOrEmpty(new Identifier(id)), pos);
        var fluids = SimpleTickScheduler.tick(fluidTicks.copy(), id -> Registries.FLUID.getOrEmpty(new Identifier(id)), pos);
        if (blocks.getTickCount() != blockTicks.size() || fluids.getTickCount() != fluidTicks.size())
            throw new IllegalStateException("A configured tick could not be cloned without loss");
        var copiedUpgrade = new UpgradeData(upgrade.copy(), height);
        ChunkSection[] mutableSections;
        if (featureCopyOnWrite) {
            mutableSections = new ChunkSection[sections.length];
            for (int i = 0; i < sections.length; i++) mutableSections[i] = new GenerationFeatureSection(sections[i], biomes);
        } else mutableSections = copySections(sections);
        var chunk = new ProtoChunk(pos, copiedUpgrade, mutableSections, blocks, fluids, height, biomes, null);
        chunk.setStatus(status);
        chunk.setInhabitedTime(inhabitedTime);
        heightmaps.forEach((type, data) -> chunk.setHeightmap(type, data.clone()));
        masks.forEach((step, data) -> chunk.setCarvingMask(step, new CarvingMask(data.clone(), height.getBottomY())));
        copyStructuresInto(chunk);
        copyBlockEntitiesInto(chunk);
        for (NbtCompound entity : entities) chunk.addEntity(entity.copy());
        for (int i = 0; i < postprocessing.length; i++) {
            if (postprocessing[i] == null) continue;
            // Preserve the distinction between a present empty queue and an absent queue as well as its order.
            var list = net.minecraft.world.chunk.Chunk.getList(chunk.getPostProcessingLists(), i);
            for (short value : postprocessing[i]) list.add(value);
        }
        chunk.setNeedsSaving(needsSaving);
        return chunk;
    }

    private void copyBlockEntitiesInto(ProtoChunk chunk) {
        for (BlockEntityState state : blockEntities) {
            NbtCompound nbt = state.nbt().copy();
            if (state.live()) {
                BlockEntity entity = BlockEntity.createFromNbt(state.pos(), chunk.getBlockState(state.pos()), nbt);
                if (entity == null) throw new IllegalStateException("A configured block entity could not be cloned at " + state.pos());
                chunk.setBlockEntity(entity);
            } else chunk.addPendingBlockEntityNbt(nbt);
        }
    }

    private void copyStructuresInto(ProtoChunk chunk) {
        starts.forEach((structure, start) -> {
            if (!start.valid()) { chunk.setStructureStart(structure, StructureStart.DEFAULT); return; }
            StructurePiecesList children = GenerationStructureClone.pieces(structure, start.pos(), start.children(), structures, captured);
            chunk.setStructureStart(structure, new StructureStart(structure, start.pos(), start.references(), children));
        });
        Map<Structure, it.unimi.dsi.fastutil.longs.LongSet> copiedReferences = new HashMap<>();
        references.forEach((structure, refs) -> copiedReferences.put(structure, new LongOpenHashSet(refs)));
        chunk.setStructureReferences(copiedReferences);
    }

    /**
     * Vanilla palette copy() retains resize listeners (SingularPalette:96-100, ArrayPalette:113-114).
     * Copy packed data while binding a fresh palette to its new owner.
     */
    public static ChunkSection[] copySections(ChunkSection[] source) {
        ChunkSection[] copy = new ChunkSection[source.length];
        for (int i = 0; i < source.length; i++) {
            var original = source[i].getBlockStateContainer();
            var blocks = ((GenerationPaletteAccess<BlockState>)original).unbound$independentCopy();
            copy[i] = new ChunkSection(blocks, copyBiomes(source[i].getBiomeContainer()));
        }
        return copy;
    }

    private static ReadableContainer<RegistryEntry<Biome>> copyBiomes(ReadableContainer<RegistryEntry<Biome>> source) {
        if (source instanceof GenerationPaletteAccess<?> nativePalette)
            return ((GenerationPaletteAccess<RegistryEntry<Biome>>)nativePalette).unbound$independentCopy();
        var copy = source.slice();
        for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) copy.swapUnsafe(x, y, z, source.get(x, y, z));
        return copy;
    }
}
