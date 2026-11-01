package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.poi.PointOfInterestTypes;
import net.minecraft.world.tick.BasicTickScheduler;
import net.minecraft.world.tick.SimpleTickScheduler;
import net.minecraft.world.tick.Tick;

/** Copies freshly completed canonical generation into an unpublished physical slab, before native lighting. */
public final class GenerationChunkProjection {
    private GenerationChunkProjection() { }

    public static void apply(ServerWorld world, GenerationContext actual, ProtoChunk source, ProtoChunk target) {
        var band = actual.generator().generationBand();
        apply(Math.negateExact(actual.yOffset()), band.getBottomY(), band.getTopY(), world.getRegistryManager().get(RegistryKeys.BIOME),
                StructureContext.from(world), source, target, world::onBlockChanged);
    }

    /** Preparation charts own no live POI state until the completed destination is admitted. */
    public static void applyUnpublished(ServerWorld world, GenerationContext actual, ProtoChunk source, ProtoChunk target) {
        var band = actual.generator().generationBand();
        apply(Math.negateExact(actual.yOffset()), band.getBottomY(), band.getTopY(), world.getRegistryManager().get(RegistryKeys.BIOME),
                StructureContext.from(world), source, target, null);
    }

    /** The immediately following vertical pass owns final heightmaps when it actually visits this window. */
    public static void applyBeforeTerrain(ServerWorld world, GenerationContext actual, ProtoChunk source, ProtoChunk target) {
        var band = actual.generator().generationBand();
        apply(Math.negateExact(actual.yOffset()), band.getBottomY(), band.getTopY(), world.getRegistryManager().get(RegistryKeys.BIOME),
                StructureContext.from(world), source, target, world::onBlockChanged, !VerticalTerrainGeneration.rebuildsHeightmaps(actual, target));
    }

    /** Private preparation retains the same final barrier without publishing intermediate POI state. */
    public static void applyUnpublishedBeforeTerrain(ServerWorld world, GenerationContext actual, ProtoChunk source, ProtoChunk target) {
        var band = actual.generator().generationBand();
        apply(Math.negateExact(actual.yOffset()), band.getBottomY(), band.getTopY(), world.getRegistryManager().get(RegistryKeys.BIOME),
                StructureContext.from(world), source, target, null, !VerticalTerrainGeneration.rebuildsHeightmaps(actual, target));
    }

    @FunctionalInterface
    interface BlockChange { void accept(BlockPos pos, BlockState before, BlockState after); }

    /** Package-visible kernel keeps projection tests independent of a live ServerWorld. */
    static void apply(int dy, int sourceBottom, int sourceTop, Registry<Biome> biomes, StructureContext structures, ProtoChunk source,
                      ProtoChunk target, BlockChange publishPoi) {
        apply(dy, sourceBottom, sourceTop, biomes, structures, source, target, publishPoi, true);
    }

    static void apply(int dy, int sourceBottom, int sourceTop, Registry<Biome> biomes, StructureContext structures, ProtoChunk source,
                      ProtoChunk target, BlockChange publishPoi, boolean completeHeightmaps) {
        if (source == target || !source.getPos().equals(target.getPos()) || (dy & 15) != 0)
            throw new IllegalArgumentException("Generation projection requires distinct aligned charts of the same chunk");
        if (sourceBottom >= sourceTop || (sourceBottom & 15) != 0 || (sourceTop & 15) != 0
                || source.getStatus() != ChunkStatus.FEATURES || source.isLightOn()
                || source.getBottomY() > sourceBottom || source.getTopY() < sourceTop)
            throw new IllegalArgumentException("Generation projection requires the complete unlit canonical FEATURES band");
        if (!target.getEntities().isEmpty() || !target.getBlockEntityPositions().isEmpty()
                || target.getBlockTickScheduler().getTickCount() != 0 || target.getFluidTickScheduler().getTickCount() != 0)
            throw new IllegalStateException("Generation projection must precede all target persistent state");
        if (target.getBlendingData() != null || target.hasBelowZeroRetrogen() || target.isLightOn())
            throw new IllegalStateException("Generation projection requires a fresh unlit target");

        // Validate and deep-copy persistent records before replacing any physical section.
        List<NbtCompound> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
        for (BlockPos pos : source.getBlockEntityPositions()) if (included(pos.getY(), dy, sourceBottom, sourceTop, target)) {
            NbtCompound nbt = source.getPackedBlockEntityNbt(pos);
            if (nbt == null) throw new IllegalStateException("Generated block entity has no serializable state at " + pos);
            blockEntities.add(GenerationNbtProjection.blockEntity(nbt, dy));
        }
        for (NbtCompound nbt : source.getEntities()) {
            NbtList pos = nbt.getList("Pos", NbtElement.DOUBLE_TYPE);
            if (pos.size() != 3 || !Double.isFinite(pos.getDouble(1)))
                throw new IllegalStateException("Generated entity has no finite root position");
            double y = pos.getDouble(1), projected = y + dy;
            if (y >= sourceBottom && y < sourceTop && projected >= target.getBottomY() && projected < target.getTopY())
                entities.add(GenerationNbtProjection.entity(nbt, dy));
        }
        var blocks = projectedTicks(source.getBlockTickScheduler(), dy, sourceBottom, sourceTop, target);
        var fluids = projectedTicks(source.getFluidTickScheduler(), dy, sourceBottom, sourceTop, target);
        Map<Structure, StructureStart> starts = new HashMap<>();
        source.getStructureStarts().forEach((structure, start) -> {
            if (!start.hasChildren()) { starts.put(structure, StructureStart.DEFAULT); return; }
            StructureStart copied = GenerationStructureClone.copy(start, structures, GenerationContext.current(), 0, dy, 0);
            StructureStart published = target.getStructureStart(structure);
            if (published != null && published.hasChildren() && published.getStructure() == structure
                    && published.getPos().equals(copied.getPos()))
                copied = new StructureStart(structure, copied.getPos(), published.getReferences(), new StructurePiecesList(copied.getChildren()));
            starts.put(structure, copied);
        });
        Map<Structure, LongSet> references = new HashMap<>();
        source.getStructureReferences().forEach((structure, refs) -> references.put(structure, new LongOpenHashSet(refs.toLongArray())));

        ChunkSection[] destination = target.getSectionArray();
        ChunkSection[] replacement = new ChunkSection[destination.length];
        for (int i = 0; i < replacement.length; i++) replacement[i] = voidSection(biomes);
        for (int y = sourceBottom; y < sourceTop; y += 16) {
            int projected = Math.addExact(y, dy);
            if (target.isOutOfHeightLimit(projected)) continue;
            replacement[target.getSectionIndex(projected)] = GenerationChunkSnapshot.copySections(
                    new ChunkSection[]{source.getSection(source.getSectionIndex(y))})[0];
        }
        if (publishPoi != null) publishPoiChanges(target, destination, replacement, publishPoi);
        System.arraycopy(replacement, 0, destination, 0, replacement.length);
        Arrays.fill(target.getPostProcessingLists(), null);
        for (int i = 0; i < source.getPostProcessingLists().length; i++) {
            var list = source.getPostProcessingLists()[i];
            if (list == null) continue;
            for (short packed : list) {
                BlockPos pos = ProtoChunk.joinBlockPos(packed, source.sectionIndexToCoord(i), source.getPos());
                if (included(pos.getY(), dy, sourceBottom, sourceTop, target)) target.markBlockForPostProcessing(pos.withY(Math.addExact(pos.getY(), dy)));
            }
        }
        target.setStructureStarts(starts);
        target.setStructureReferences(references);
        blockEntities.forEach(target::addPendingBlockEntityNbt);
        entities.forEach(target::addEntity);
        installTicks(blocks, target.getBlockTickScheduler());
        installTicks(fluids, target.getFluidTickScheduler());
        if (completeHeightmaps) {
            // Populate does not clear columns without a matching block, so discard every previous packed value first.
            for (Heightmap.Type type : Heightmap.Type.values())
                target.setHeightmap(type, new long[target.getHeightmap(type).asLongArray().length]);
            Heightmap.populateHeightmaps(target, EnumSet.allOf(Heightmap.Type.class));
        }
        target.setLightOn(false);
        target.setStatus(ChunkStatus.FEATURES);
        target.setNeedsSaving(true);
    }

    private static ChunkSection voidSection(Registry<Biome> biomes) {
        var blocks = new PalettedContainer<BlockState>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        var biome = new PalettedContainer<RegistryEntry<Biome>>(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.THE_VOID), PalettedContainer.PaletteProvider.BIOME);
        return new ChunkSection(blocks, biome);
    }

    private static boolean included(int sourceY, int dy, int sourceBottom, int sourceTop, ProtoChunk target) {
        return sourceY >= sourceBottom && sourceY < sourceTop && !target.isOutOfHeightLimit(Math.addExact(sourceY, dy));
    }

    @SuppressWarnings("unchecked")
    private static <T> List<Tick<T>> projectedTicks(BasicTickScheduler<T> scheduler, int dy, int sourceBottom, int sourceTop, ProtoChunk target) {
        if (!(scheduler instanceof SimpleTickScheduler<?> simple)) throw new IllegalStateException("Generated ticks require a proto scheduler");
        List<Tick<T>> result = new ArrayList<>();
        for (Tick<T> tick : ((SimpleTickScheduler<T>) simple).getTicks()) {
            // Fresh ProtoChunk.scheduleTick always records delay=0 (SimpleTickScheduler.java:28-30).
            if (tick.delay() != 0) throw new IllegalStateException("Projection cannot discard an existing delayed tick");
            if (included(tick.pos().getY(), dy, sourceBottom, sourceTop, target))
                result.add(new Tick<>(tick.type(), tick.pos().withY(Math.addExact(tick.pos().getY(), dy)), 0, tick.priority()));
        }
        return result;
    }

    private static <T> void installTicks(List<Tick<T>> ticks, BasicTickScheduler<T> target) {
        long order = 0;
        for (Tick<T> tick : ticks) target.scheduleTick(tick.createOrderedTick(0, order++));
    }

    private static void publishPoiChanges(ProtoChunk target, ChunkSection[] before, ChunkSection[] after, BlockChange publish) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int i = 0; i < after.length; i++) {
            if (!before[i].hasAny(PointOfInterestTypes::isPointOfInterest) && !after[i].hasAny(PointOfInterestTypes::isPointOfInterest)) continue;
            int bottom = target.sectionIndexToCoord(i) * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState oldState = before[i].getBlockState(x, y, z), newState = after[i].getBlockState(x, y, z);
                if (!PointOfInterestTypes.getTypeForState(oldState).equals(PointOfInterestTypes.getTypeForState(newState))) {
                    pos.set(target.getPos().getStartX() + x, bottom + y, target.getPos().getStartZ() + z);
                    publish.accept(pos, oldState, newState);
                }
            }
        }
    }
}
