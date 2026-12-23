package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.mojang.serialization.Codec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureContext;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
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
    private static final int STAGE_FORMAT = 2;
    // Native CarvingMask packs the two 4-bit horizontal axes below Y.
    private static final int MASK_WORDS_PER_BLOCK_Y = 16 * 16 / Long.SIZE;
    private static final EnumSet<Heightmap.Type> FEATURE_HEIGHTMAPS = EnumSet.of(Heightmap.Type.MOTION_BLOCKING,
            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, Heightmap.Type.OCEAN_FLOOR, Heightmap.Type.WORLD_SURFACE);
    private static final class StagePalettes {
        private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.createPalettedContainerCodec(
                Block.STATE_IDS, BlockState.CODEC, PalettedContainer.PaletteProvider.BLOCK_STATE, net.minecraft.block.Blocks.AIR.getDefaultState());
    }
    private final ChunkPos pos;
    private final ChunkStatus status;
    private final HeightLimitView height;
    private final Registry<Biome> biomes;
    private final StructureContext structures;
    private final GenerationContext captured;
    private final ChunkSection[] sections;
    private final Map<Heightmap.Type, long[]> heightmaps = new EnumMap<>(Heightmap.Type.class);
    private volatile Map<Heightmap.Type, long[]> pristineFeatureHeights;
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

    private GenerationChunkSnapshot(ProtoChunk source, Registry<Biome> biomes, StructureContext structures,
                                    boolean takePalettes) {
        if ((source.getStatus() != ChunkStatus.CARVERS && source.getStatus() != ChunkStatus.FEATURES)
                || source.isLightOn() || source.getBlendingData() != null || source.hasBelowZeroRetrogen())
            throw new IllegalArgumentException("Source snapshots require an unlit, fresh CARVERS or FEATURES chunk");
        this.pos = source.getPos();
        this.status = source.getStatus();
        this.height = HeightLimitView.create(source.getBottomY(), source.getHeight());
        this.biomes = biomes;
        this.structures = structures;
        this.captured = GenerationContext.current();
        var incoming = source.getSectionArray();
        this.sections = new ChunkSection[incoming.length];
        for (int i = 0; i < incoming.length; i++) {
            ChunkSection section = incoming[i];
            if (takePalettes) {
                ((GenerationPaletteAccess<?>)section.getBlockStateContainer()).unbound$compactOwned();
                // Same normalized counters as an ordinary snapshot, with the original private palettes.
                this.sections[i] = new ChunkSection(section.getBlockStateContainer(), section.getBiomeContainer());
            } else {
                this.sections[i] = section instanceof GenerationFeatureSection view
                        ? view.snapshotSection() : copySection(section);
            }
        }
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
        return new GenerationChunkSnapshot(source, biomes, structures, false);
    }

    /** Consumes the unpublished raw builder of the proven native CARVERS single-flight. */
    static GenerationChunkSnapshot transferOwnedCarvers(ProtoChunk source, Registry<Biome> biomes, StructureContext structures) {
        if (source.getClass() != ProtoChunk.class || source.getStatus() != ChunkStatus.CARVERS
                || source.isLightOn() || source.getBlendingData() != null || source.hasBelowZeroRetrogen()) return null;
        ChunkSection[] incoming = source.getSectionArray();
        for (var section : incoming) {
            if (section == null || section.getClass() != ChunkSection.class
                    || section.getBlockStateContainer().getClass() != PalettedContainer.class
                    || section.getBiomeContainer().getClass() != PalettedContainer.class) return null;
        }
        var snapshot = new GenerationChunkSnapshot(source, biomes, structures, true);
        // Revoke the builder's access only after the complete capture, including copied metadata.
        Arrays.fill(incoming, null);
        return snapshot;
    }

    public ChunkPos pos() { return pos; }
    ChunkStatus status() { return status; }
    GenerationContext sourceContext() { return captured; }

    /** Reads the same state as an untouched native ProtoChunk without creating a feature recipient. */
    BlockState blockState(BlockPos at) {
        int y = at.getY();
        if (height.isOutOfHeightLimit(y)) return net.minecraft.block.Blocks.VOID_AIR.getDefaultState();
        var section = sections[height.getSectionIndex(y)];
        if (section.isEmpty()) return net.minecraft.block.Blocks.AIR.getDefaultState();
        return section.getBlockState(at.getX() & 15, y & 15, at.getZ() & 15);
    }

    /** Native ChunkRegion.getTopY on an already primed map. Missing maps still need native lazy priming. */
    Integer primedTopY(Heightmap.Type type, int x, int z) {
        long[] words = heightmaps.get(type);
        if (words == null) return null;
        int bits = MathHelper.ceilLog2(height.getHeight() + 1);
        int perWord = Long.SIZE / bits;
        int index = (x & 15) + (z & 15) * 16;
        int shift = (index % perWord) * bits;
        return height.getBottomY() + (int)((words[index / perWord] >>> shift) & ((1L << bits) - 1));
    }

    /** Disposable repository data, never a live-world chunk serialization or persistent save format. */
    NbtCompound stageNbt(UUID scope) {
        requireSourceContext(captured);
        var band = captured.generator().generationBand();
        if (height.getBottomY() != band.getBottomY() || height.getHeight() != band.getHeight())
            throw new IllegalArgumentException("Derived source snapshot differs from its native generation band");
        var nbt = new NbtCompound();
        nbt.putInt("format", STAGE_FORMAT); nbt.putUuid("scope", scope);
        nbt.putInt("generator_version", LogicalChunkGenerator.WORLDGEN_VERSION);
        nbt.putLong("seed", captured.worldSeed()); nbt.putString("dimension", captured.generator().logicalDimension().toString());
        nbt.putString("profile", captured.generator().verticalProfile().name());
        nbt.putInt("x", pos.x); nbt.putInt("z", pos.z); nbt.putString("status", status.toString());
        nbt.putInt("bottom", height.getBottomY()); nbt.putInt("height", height.getHeight());
        nbt.putLong("inhabited", inhabitedTime); nbt.putBoolean("needs_saving", needsSaving);
        var biomeCodec = biomeCodec(biomes); var sectionData = new NbtList();
        for (var section : sections) {
            // Native codec serialization locks its palette. Concurrent immutable readers must encode private copies.
            var data = new NbtCompound();
            var blocks = ((GenerationPaletteAccess<BlockState>)section.getBlockStateContainer()).unbound$independentCopy();
            data.put("blocks", StagePalettes.BLOCKS.encodeStart(NbtOps.INSTANCE, blocks).getOrThrow(false, message -> { }));
            data.put("biomes", biomeCodec.encodeStart(NbtOps.INSTANCE, copyBiomes(section.getBiomeContainer())).getOrThrow(false, message -> { }));
            sectionData.add(data);
        }
        nbt.put("sections", sectionData);
        var maps = new NbtCompound(); heightmaps.forEach((type, data) -> maps.putLongArray(type.name(), data.clone())); nbt.put("heightmaps", maps);
        var carving = new NbtCompound();
        int maximumMaskWords = Math.multiplyExact(height.getHeight(), MASK_WORDS_PER_BLOCK_Y);
        masks.forEach((step, data) -> {
            var sparse = CarvingMaskEncoding.compact(data, maximumMaskWords);
            if (sparse == null) carving.putLongArray(step.name(), data.clone());
            else carving.putByteArray(step.name(), sparse);
        });
        nbt.put("masks", carving);
        Registry<Structure> registry = starts.isEmpty() && references.isEmpty() ? null : structures.registryManager().get(RegistryKeys.STRUCTURE);
        var startData = new NbtCompound();
        starts.forEach((structure, start) -> {
            var data = new NbtCompound(); data.putInt("x", start.pos().x); data.putInt("z", start.pos().z);
            data.putInt("references", start.references()); data.putBoolean("valid", start.valid()); data.put("children", start.children().copy());
            startData.put(structureId(registry, structure), data);
        });
        nbt.put("starts", startData);
        var referenceData = new NbtCompound(); references.forEach((structure, data) -> referenceData.putLongArray(structureId(registry, structure), data.clone()));
        nbt.put("references", referenceData);
        var beData = new NbtList();
        for (var state : blockEntities) {
            var data = new NbtCompound(); data.putIntArray("pos", new int[]{state.pos().getX(), state.pos().getY(), state.pos().getZ()});
            data.putBoolean("live", state.live()); data.put("nbt", state.nbt().copy()); beData.add(data);
        }
        nbt.put("block_entities", beData);
        var entityData = new NbtList(); entities.forEach(entity -> entityData.add(entity.copy())); nbt.put("entities", entityData);
        nbt.put("block_ticks", blockTicks.copy()); nbt.put("fluid_ticks", fluidTicks.copy()); nbt.put("upgrade", upgrade.copy());
        var posts = new NbtList();
        for (short[] queue : postprocessing) {
            var data = new NbtCompound(); data.putBoolean("present", queue != null);
            if (queue != null) { var values = new int[queue.length]; for (int i = 0; i < queue.length; i++) values[i] = queue[i]; data.putIntArray("values", values); }
            posts.add(data);
        }
        nbt.put("post", posts);
        return nbt;
    }

    static GenerationChunkSnapshot fromStageNbt(NbtCompound nbt, UUID scope, ChunkPos expected, ChunkStatus expectedStatus,
            GenerationContext context, Registry<Biome> biomes, StructureContext structures) {
        return new GenerationChunkSnapshot(nbt, scope, expected, expectedStatus, context, biomes, structures);
    }

    private GenerationChunkSnapshot(NbtCompound nbt, UUID scope, ChunkPos expected, ChunkStatus expectedStatus,
            GenerationContext context, Registry<Biome> biomes, StructureContext structures) {
        requireSourceContext(context);
        var band = context.generator().generationBand();
        require(nbt, "format", NbtElement.INT_TYPE); require(nbt, "scope", NbtElement.INT_ARRAY_TYPE);
        require(nbt, "generator_version", NbtElement.INT_TYPE); require(nbt, "seed", NbtElement.LONG_TYPE);
        require(nbt, "dimension", NbtElement.STRING_TYPE); require(nbt, "profile", NbtElement.STRING_TYPE);
        require(nbt, "x", NbtElement.INT_TYPE); require(nbt, "z", NbtElement.INT_TYPE); require(nbt, "status", NbtElement.STRING_TYPE);
        require(nbt, "bottom", NbtElement.INT_TYPE); require(nbt, "height", NbtElement.INT_TYPE);
        if ((expectedStatus != ChunkStatus.CARVERS && expectedStatus != ChunkStatus.FEATURES)
                || nbt.getInt("format") != STAGE_FORMAT || !scope.equals(nbt.getUuid("scope"))
                || nbt.getInt("generator_version") != LogicalChunkGenerator.WORLDGEN_VERSION || nbt.getLong("seed") != context.worldSeed()
                || !nbt.getString("dimension").equals(context.generator().logicalDimension().toString())
                || !nbt.getString("profile").equals(context.generator().verticalProfile().name())
                || nbt.getInt("x") != expected.x || nbt.getInt("z") != expected.z || !nbt.getString("status").equals(expectedStatus.toString())
                || nbt.getInt("bottom") != band.getBottomY() || nbt.getInt("height") != band.getHeight())
            throw new IllegalArgumentException("Derived generation snapshot belongs to another scope, input or stage");
        this.pos = expected; this.status = expectedStatus; this.height = HeightLimitView.create(band.getBottomY(), band.getHeight());
        this.biomes = biomes; this.structures = structures; this.captured = context;
        require(nbt, "inhabited", NbtElement.LONG_TYPE); require(nbt, "needs_saving", NbtElement.BYTE_TYPE);
        this.inhabitedTime = nbt.getLong("inhabited"); this.needsSaving = nbt.getBoolean("needs_saving");
        var sectionData = compounds(nbt, "sections");
        if (sectionData.size() != height.countVerticalSections()) throw new IllegalArgumentException("Derived section count differs from its native band");
        this.sections = new ChunkSection[sectionData.size()]; var biomeCodec = biomeCodec(biomes);
        for (int i = 0; i < sections.length; i++) {
            var data = sectionData.getCompound(i); require(data, "blocks", NbtElement.COMPOUND_TYPE); require(data, "biomes", NbtElement.COMPOUND_TYPE);
            // The defaulted native block registry otherwise decodes an unknown name as AIR successfully.
            for (var entry : compounds(data.getCompound("blocks"), "palette")) {
                var state = (NbtCompound)entry; require(state, "Name", NbtElement.STRING_TYPE);
                if (Registries.BLOCK.getOrEmpty(new Identifier(state.getString("Name"))).isEmpty())
                    throw new IllegalArgumentException("Unknown derived block state");
                var decoded = BlockState.CODEC.parse(NbtOps.INSTANCE, state).getOrThrow(false, message -> { });
                if (!state.equals(BlockState.CODEC.encodeStart(NbtOps.INSTANCE, decoded).getOrThrow(false, message -> { })))
                    throw new IllegalArgumentException("Noncanonical derived block state");
            }
            var blocks = StagePalettes.BLOCKS.parse(NbtOps.INSTANCE, data.getCompound("blocks")).getOrThrow(false, message -> { });
            var palette = biomeCodec.parse(NbtOps.INSTANCE, data.getCompound("biomes")).getOrThrow(false, message -> { });
            sections[i] = new ChunkSection(blocks, palette);
        }
        require(nbt, "heightmaps", NbtElement.COMPOUND_TYPE); var maps = nbt.getCompound("heightmaps");
        int bits = net.minecraft.util.math.MathHelper.ceilLog2(height.getHeight() + 1), perWord = 64 / bits;
        int mapWords = (256 + perWord - 1) / perWord;
        for (String key : maps.getKeys()) {
            require(maps, key, NbtElement.LONG_ARRAY_TYPE); long[] data = maps.getLongArray(key).clone();
            if (data.length != mapWords) throw new IllegalArgumentException("Invalid derived heightmap length");
            heightmaps.put(Heightmap.Type.valueOf(key), data);
        }
        require(nbt, "masks", NbtElement.COMPOUND_TYPE); var carving = nbt.getCompound("masks");
        int maximumMaskWords = Math.multiplyExact(height.getHeight(), MASK_WORDS_PER_BLOCK_Y);
        for (String key : carving.getKeys()) {
            var step = GenerationStep.Carver.valueOf(key);
            if (carving.contains(key, NbtElement.BYTE_ARRAY_TYPE))
                masks.put(step, CarvingMaskEncoding.expand(carving.getByteArray(key), maximumMaskWords));
            else {
                require(carving, key, NbtElement.LONG_ARRAY_TYPE);
                masks.put(step, carving.getLongArray(key).clone());
            }
        }
        require(nbt, "starts", NbtElement.COMPOUND_TYPE); var startData = nbt.getCompound("starts");
        require(nbt, "references", NbtElement.COMPOUND_TYPE); var referenceData = nbt.getCompound("references");
        Registry<Structure> registry = startData.isEmpty() && referenceData.isEmpty() ? null : structures.registryManager().get(RegistryKeys.STRUCTURE);
        for (String key : startData.getKeys()) {
            require(startData, key, NbtElement.COMPOUND_TYPE); var data = startData.getCompound(key);
            require(data, "x", NbtElement.INT_TYPE); require(data, "z", NbtElement.INT_TYPE);
            require(data, "references", NbtElement.INT_TYPE); require(data, "valid", NbtElement.BYTE_TYPE);
            starts.put(structure(registry, key), new Start(new ChunkPos(data.getInt("x"), data.getInt("z")), data.getInt("references"), compounds(data, "children").copy(), data.getBoolean("valid")));
        }
        for (String key : referenceData.getKeys()) { require(referenceData, key, NbtElement.LONG_ARRAY_TYPE); references.put(structure(registry, key), referenceData.getLongArray(key).clone()); }
        var beData = compounds(nbt, "block_entities");
        for (var element : beData) {
            var data = (NbtCompound)element; require(data, "pos", NbtElement.INT_ARRAY_TYPE); require(data, "live", NbtElement.BYTE_TYPE); require(data, "nbt", NbtElement.COMPOUND_TYPE);
            int[] at = data.getIntArray("pos"); if (at.length != 3) throw new IllegalArgumentException("Invalid derived block entity position");
            blockEntities.add(new BlockEntityState(new BlockPos(at[0], at[1], at[2]), data.getCompound("nbt").copy(), data.getBoolean("live")));
        }
        for (var entity : compounds(nbt, "entities")) entities.add(((NbtCompound)entity).copy());
        this.blockTicks = compounds(nbt, "block_ticks").copy(); this.fluidTicks = compounds(nbt, "fluid_ticks").copy();
        require(nbt, "upgrade", NbtElement.COMPOUND_TYPE); this.upgrade = nbt.getCompound("upgrade").copy();
        var posts = compounds(nbt, "post"); if (posts.size() != sections.length) throw new IllegalArgumentException("Invalid derived postprocessing section count");
        this.postprocessing = new short[posts.size()][];
        for (int i = 0; i < posts.size(); i++) {
            var data = posts.getCompound(i); require(data, "present", NbtElement.BYTE_TYPE);
            if (!data.getBoolean("present")) continue;
            require(data, "values", NbtElement.INT_ARRAY_TYPE); int[] values = data.getIntArray("values"); short[] queue = postprocessing[i] = new short[values.length];
            for (int j = 0; j < values.length; j++) { if (values[j] < Short.MIN_VALUE || values[j] > Short.MAX_VALUE) throw new IllegalArgumentException("Invalid derived postprocessing value"); queue[j] = (short)values[j]; }
        }
    }

    private static void requireSourceContext(GenerationContext context) {
        if (context == null || context.frame().originYBlocks().signum() != 0
                || context.samplingIdentity() != context.generator().samplingIdentity())
            throw new IllegalArgumentException("Derived source snapshots require their repository's native-Y context");
    }

    private static Codec<ReadableContainer<RegistryEntry<Biome>>> biomeCodec(Registry<Biome> biomes) {
        return PalettedContainer.createReadableContainerCodec(biomes.getIndexedEntries(), biomes.createEntryCodec(), PalettedContainer.PaletteProvider.BIOME, biomes.entryOf(BiomeKeys.PLAINS));
    }

    private static String structureId(Registry<Structure> registry, Structure structure) {
        var id = registry.getId(structure); if (id == null) throw new IllegalArgumentException("Unregistered derived structure"); return id.toString();
    }

    private static Structure structure(Registry<Structure> registry, String id) {
        return registry.getOrEmpty(new Identifier(id)).orElseThrow(() -> new IllegalArgumentException("Unknown derived structure " + id));
    }

    private static void require(NbtCompound nbt, String key, int type) {
        if (!nbt.contains(key, type)) throw new IllegalArgumentException("Missing or invalid derived snapshot field " + key);
    }

    private static NbtList compounds(NbtCompound nbt, String key) {
        require(nbt, key, NbtElement.LIST_TYPE); var list = (NbtList)nbt.get(key);
        if (!list.isEmpty() && list.getHeldType() != NbtElement.COMPOUND_TYPE) throw new IllegalArgumentException("Invalid derived snapshot list " + key);
        return list;
    }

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
        if (status == ChunkStatus.CARVERS) {
            // The payload can be admitted before a FEATURES owner first asks for these maps.
            // Reserve the entire possible memo so a concurrent fill cannot grow the cache charge.
            int bits = Math.max(1, MathHelper.ceilLog2(height.getHeight() + 1));
            int perWord = Long.SIZE / bits;
            int words = (16 * 16 + perWord - 1) / perWord;
            bytes = StructureMetadata.retainedSum(bytes, 128L + FEATURE_HEIGHTMAPS.size() * (120L + 8L * words));
        }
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
    public ProtoChunk instantiate() { return instantiate(SectionAccess.OWNED); }

    /** Private feature metadata with section terrain copied only when that owner actually writes it. */
    ProtoChunk featureView() { return instantiate(SectionAccess.COPY_ON_WRITE); }

    /** Only the explicit native FEATURES priming sites call this with a pristine view of this source. */
    void primePristineFeatureHeights(ProtoChunk target, boolean nativeCallbacks) {
        var types = ChunkStatus.FEATURES.getHeightmapTypes();
        if (!nativeCallbacks || status != ChunkStatus.CARVERS || target.getStatus() != ChunkStatus.CARVERS
                || target.getClass() != ProtoChunk.class || !pos.equals(target.getPos())
                || height.getBottomY() != target.getBottomY() || height.getHeight() != target.getHeight()
                || !FEATURE_HEIGHTMAPS.equals(types)) {
            Heightmap.populateHeightmaps(target, types);
            return;
        }
        var ready = pristineFeatureHeights;
        if (ready == null) {
            synchronized (this) {
                ready = pristineFeatureHeights;
                if (ready == null) {
                    Heightmap.populateHeightmaps(target, types);
                    var captured = new EnumMap<Heightmap.Type, long[]>(Heightmap.Type.class);
                    for (var type : types) captured.put(type, target.getHeightmap(type).asLongArray().clone());
                    pristineFeatureHeights = Map.copyOf(captured);
                    return;
                }
            }
        }
        // Native Heightmap.setTo copies the packed words into this recipient's own array.
        ready.forEach(target::setHeightmap);
    }

    private enum SectionAccess { OWNED, COPY_ON_WRITE, PROJECTION_INPUT }

    /** Projection reads private snapshot sections and copies only those installed in its recipient. */
    void project(int dy, int sourceBottom, int sourceTop, ProtoChunk target,
            GenerationChunkProjection.BlockChange publishPoi, boolean completeHeightmaps) {
        ProtoChunk input = instantiate(SectionAccess.PROJECTION_INPUT);
        GenerationChunkProjection.apply(dy, sourceBottom, sourceTop, biomes, structures, input, target, publishPoi, completeHeightmaps);
    }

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

    private ProtoChunk instantiate(SectionAccess access) {
        var blocks = SimpleTickScheduler.tick(blockTicks.copy(), id -> Registries.BLOCK.getOrEmpty(new Identifier(id)), pos);
        var fluids = SimpleTickScheduler.tick(fluidTicks.copy(), id -> Registries.FLUID.getOrEmpty(new Identifier(id)), pos);
        if (blocks.getTickCount() != blockTicks.size() || fluids.getTickCount() != fluidTicks.size())
            throw new IllegalStateException("A configured tick could not be cloned without loss");
        var copiedUpgrade = new UpgradeData(upgrade.copy(), height);
        ChunkSection[] mutableSections;
        if (access == SectionAccess.COPY_ON_WRITE) {
            mutableSections = new ChunkSection[sections.length];
            for (int i = 0; i < sections.length; i++) mutableSections[i] = new GenerationFeatureSection(sections[i], biomes);
        } else if (access == SectionAccess.PROJECTION_INPUT) {
            // Native Chunk copies the array of section references. The projection never
            // mutates its input and never publishes one of the borrowed sections.
            mutableSections = sections;
        } else mutableSections = copySections(sections);
        var chunk = new ProtoChunk(pos, copiedUpgrade, mutableSections, blocks, fluids, height, biomes, null);
        chunk.setStatus(status);
        chunk.setInhabitedTime(inhabitedTime);
        if (access != SectionAccess.PROJECTION_INPUT) {
            heightmaps.forEach((type, data) -> chunk.setHeightmap(type, data.clone()));
            // The native constructor calls BitSet.valueOf(long[]), which copies its input.
            masks.forEach((step, data) -> chunk.setCarvingMask(step, new CarvingMask(data, height.getBottomY())));
        }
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
        for (int i = 0; i < source.length; i++) copy[i] = copySection(source[i]);
        return copy;
    }

    static ChunkSection copySection(ChunkSection source) {
        var blocks = ((GenerationPaletteAccess<BlockState>)source.getBlockStateContainer()).unbound$independentCopy();
        return new ChunkSection(blocks, copyBiomes(source.getBiomeContainer()));
    }

    private static ReadableContainer<RegistryEntry<Biome>> copyBiomes(ReadableContainer<RegistryEntry<Biome>> source) {
        if (source instanceof GenerationPaletteAccess<?> nativePalette)
            return ((GenerationPaletteAccess<RegistryEntry<Biome>>)nativePalette).unbound$independentCopy();
        var copy = source.slice();
        for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) copy.swapUnsafe(x, y, z, source.get(x, y, z));
        return copy;
    }
}
