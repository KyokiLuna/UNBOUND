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
    private static final int SOURCE_BOTTOM = -64, SOURCE_TOP = 320;
    private GenerationChunkProjection() { }

    public static void apply(ServerWorld world, GenerationContext actual, ProtoChunk source, ProtoChunk target) {
        apply(Math.negateExact(actual.yOffset()), world.getRegistryManager().get(RegistryKeys.BIOME),
                StructureContext.from(world), source, target, world::onBlockChanged);
    }

    @FunctionalInterface
    interface BlockChange { void accept(BlockPos pos, BlockState before, BlockState after); }

    /** Package-visible kernel keeps projection tests independent of a live ServerWorld. */
    static void apply(int dy, Registry<Biome> biomes, StructureContext structures, ProtoChunk source,
                      ProtoChunk target, BlockChange publishPoi) {
        if (source == target || !source.getPos().equals(target.getPos()) || (dy & 15) != 0)
            throw new IllegalArgumentException("Generation projection requires distinct aligned charts of the same chunk");
        if (source.getStatus() != ChunkStatus.FEATURES || source.isLightOn()
                || source.getBottomY() > SOURCE_BOTTOM || source.getTopY() < SOURCE_TOP)
            throw new IllegalArgumentException("Generation projection requires the complete unlit canonical FEATURES band");
        if (!target.getEntities().isEmpty() || !target.getBlockEntityPositions().isEmpty()
                || target.getBlockTickScheduler().getTickCount() != 0 || target.getFluidTickScheduler().getTickCount() != 0)
            throw new IllegalStateException("Generation projection must precede all target persistent state");
        if (target.getBlendingData() != null || target.hasBelowZeroRetrogen() || target.isLightOn())
            throw new IllegalStateException("Generation projection requires a fresh unlit target");

        // Validate and deep-copy persistent records before replacing any physical section.
        List<NbtCompound> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
        for (BlockPos pos : source.getBlockEntityPositions()) if (included(pos.getY(), dy, target)) {
            NbtCompound nbt = source.getPackedBlockEntityNbt(pos);
            if (nbt == null) throw new IllegalStateException("Generated block entity has no serializable state at " + pos);
            blockEntities.add(GenerationNbtProjection.blockEntity(nbt, dy));
        }
        for (NbtCompound nbt : source.getEntities()) {
            NbtList pos = nbt.getList("Pos", NbtElement.DOUBLE_TYPE);
            if (pos.size() != 3 || !Double.isFinite(pos.getDouble(1)))
                throw new IllegalStateException("Generated entity has no finite root position");
            double y = pos.getDouble(1), projected = y + dy;
            if (y >= SOURCE_BOTTOM && y < SOURCE_TOP && projected >= target.getBottomY() && projected < target.getTopY())
                entities.add(GenerationNbtProjection.entity(nbt, dy));
        }
        var blocks = projectedTicks(source.getBlockTickScheduler(), dy, target);
        var fluids = projectedTicks(source.getFluidTickScheduler(), dy, target);
        Map<Structure, StructureStart> starts = new HashMap<>();
        source.getStructureStarts().forEach((structure, start) -> {
            if (!start.hasChildren()) { starts.put(structure, StructureStart.DEFAULT); return; }
            NbtList children = (NbtList) new StructurePiecesList(start.getChildren()).toNbt(structures);
            NbtList shifted = new NbtList();
            for (NbtElement piece : children) shifted.add(GenerationNbtProjection.structurePiece((NbtCompound) piece, dy));
            // StructureStart.fromNbt rerandomizes ocean monuments; clone pieces directly instead.
            StructurePiecesList pieces = StructurePiecesList.fromNbt(shifted, structures);
            if (pieces.pieces().size() != children.size()) throw new IllegalStateException("Generated structure piece was lost during projection");
            starts.put(structure, new StructureStart(structure, start.getPos(), start.getReferences(), pieces));
        });
        Map<Structure, LongSet> references = new HashMap<>();
        source.getStructureReferences().forEach((structure, refs) -> references.put(structure, new LongOpenHashSet(refs.toLongArray())));

        ChunkSection[] destination = target.getSectionArray();
        ChunkSection[] replacement = new ChunkSection[destination.length];
        for (int i = 0; i < replacement.length; i++) replacement[i] = voidSection(biomes);
        for (int y = SOURCE_BOTTOM; y < SOURCE_TOP; y += 16) {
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
                if (included(pos.getY(), dy, target)) target.markBlockForPostProcessing(pos.withY(Math.addExact(pos.getY(), dy)));
            }
        }
        target.setStructureStarts(starts);
        target.setStructureReferences(references);
        blockEntities.forEach(target::addPendingBlockEntityNbt);
        entities.forEach(target::addEntity);
        installTicks(blocks, target.getBlockTickScheduler());
        installTicks(fluids, target.getFluidTickScheduler());
        // Populate does not clear columns without a matching block, so discard every previous packed value first.
        for (Heightmap.Type type : Heightmap.Type.values())
            target.setHeightmap(type, new long[target.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(target, EnumSet.allOf(Heightmap.Type.class));
        target.setLightOn(false);
        target.setStatus(ChunkStatus.FEATURES);
        target.setNeedsSaving(true);
    }

    private static ChunkSection voidSection(Registry<Biome> biomes) {
        var blocks = new PalettedContainer<BlockState>(Block.STATE_IDS, Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE);
        var biome = new PalettedContainer<RegistryEntry<Biome>>(biomes.getIndexedEntries(), biomes.entryOf(BiomeKeys.THE_VOID), PalettedContainer.PaletteProvider.BIOME);
        return new ChunkSection(blocks, biome);
    }

    private static boolean included(int sourceY, int dy, ProtoChunk target) {
        return sourceY >= SOURCE_BOTTOM && sourceY < SOURCE_TOP && !target.isOutOfHeightLimit(Math.addExact(sourceY, dy));
    }

    @SuppressWarnings("unchecked")
    private static <T> List<Tick<T>> projectedTicks(BasicTickScheduler<T> scheduler, int dy, ProtoChunk target) {
        if (!(scheduler instanceof SimpleTickScheduler<?> simple)) throw new IllegalStateException("Generated ticks require a proto scheduler");
        List<Tick<T>> result = new ArrayList<>();
        for (Tick<T> tick : ((SimpleTickScheduler<T>) simple).getTicks()) {
            // Fresh ProtoChunk.scheduleTick always records delay=0 (SimpleTickScheduler.java:28-30).
            if (tick.delay() != 0) throw new IllegalStateException("Projection cannot discard an existing delayed tick");
            if (included(tick.pos().getY(), dy, target))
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
