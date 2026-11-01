package dev.kyoki.unbound.pager.mc;

import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.simulation.CanonicalPageSimulation;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.Stratum;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Optional;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.LightType;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.ReadableContainer;
import net.minecraft.world.chunk.UpgradeData;

/** One actual private destination: complete FEATURES, saved owners, then vanilla light over saved geometry. */
public final class CanonicalChunkPreparation {
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.createPalettedContainerCodec(
            Block.STATE_IDS, BlockState.CODEC, PalettedContainer.PaletteProvider.BLOCK_STATE, Blocks.AIR.getDefaultState());
    private CanonicalChunkPreparation() { }

    public static NbtCompound prepare(ServerWorld world, UnboundStorage storage, FrameState target, ChunkPos center) throws IOException {
        if (!(world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator))
            throw new IOException("Canonical preparation requires the logical generator");
        var context = generator.context(target);
        // Native IO fences all recipient writes and validates these nine geometry/SKY owners at publication.
        // Capture before reading geometry so a later write cannot acquire a fresh-looking proof.
        NbtCompound lightWitnesses = storage.captureSkyWitnesses(target, center);
        // Native body light and both serialized light halos need the two excluded section rows.
        int bottom = world.getBottomY() - 32, top = world.getTopY() + 32;
        Optional<Stratum.PhysicalBand> sourceBand = generator.nativeStratum().physicalBand(target.verticalOrigin(), bottom, top);
        if (sourceBand.isPresent()) {
            sourceBand = Optional.of(new Stratum.PhysicalBand(generator.generationBand().getBottomY() - context.yOffset(),
                    generator.generationBand().getTopY() - context.yOffset()));
            bottom = Math.min(bottom, sourceBand.orElseThrow().minY());
            top = Math.max(top, sourceBand.orElseThrow().maxYExclusive());
        }
        // This is a bounded private native chart, never an enormous logical-to-primitive conversion.
        int packedHalf = FrameConstants.Y_WINDOW_HALF_BLOCKS + 16;
        if (bottom < -packedHalf || top > packedHalf)
            throw new IOException("Private boundary lighting needs a translated chart outside the packed native Y envelope");
        var height = HeightLimitView.create(bottom, top - bottom);
        var biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var decoder = new Decoder(biomes);
        var geometry = new LinkedHashMap<Long, ProtoChunk>();
        var roofCutoffs = new LinkedHashMap<Long, dev.kyoki.unbound.spatial.ExactInteger[]>();
        var windows = new LinkedHashMap<Long, UnboundStorage.WindowRead>();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            var pos = new ChunkPos(x, z);
            var merged = storage.inspect(target, pos);
            // Light or clock invalidation does not invalidate authoritative terrain. In particular,
            // reloading a saved edit must not generate nine replacement columns and populations
            // just to discard all their bodies in prepareMerge.
            if (merged.nbt() == null || !merged.missingSections().isEmpty()
                    || !"minecraft:full".equals(merged.nbt().getString("Status"))) {
                ProtoChunk fresh = generator.unpublishedWindow(target, pos, world);
                NbtCompound candidate = context.call(() -> ChunkSerializer.serialize(world, fresh));
                candidate.putString("Status", "minecraft:full"); candidate.putBoolean("isLightOn", false);
                ensureHalos(candidate, world.getBottomSectionCoord(), world.getTopSectionCoord());
                merged = storage.prepareMerge(target, pos, candidate);
            }
            windows.put(pos.toLong(), merged);
            var visible = geometry(world, pos, merged.nbt(), decoder);
            geometry.put(pos.toLong(), expandedGeometry(storage, generator, target, visible, height, decoder));
            if (world.getDimension().hasSkyLight() && generator.verticalProfile() == dev.kyoki.unbound.spatial.VerticalTerrain.Profile.OVERWORLD)
                roofCutoffs.put(pos.toLong(), storage.skyCutoffs(target, pos));
        }
        var result = windows.get(center.toLong());
        CanonicalPageSimulation.prepare(result.nbt(), result.pageMetadata(), result.needsPendingPreparation());
        // This is a real native solver over all nine edited columns, not cached pristine light.
        var vertical = dev.kyoki.unbound.spatial.VerticalTerrain.window(generator.verticalProfile(), target.verticalOrigin(), bottom, top);
        var light = CanonicalWindowLighting.solve(center, geometry, biomes, sourceBand, vertical, world.getDimension().hasSkyLight(), target, roofCutoffs);
        NbtCompound completed = result.nbt();
        var expandedCenter = geometry.get(center.toLong());
        var boundary = CanonicalSkyBoundary.fromPalettes(target, center, world.getBottomSectionCoord() - 1,
                expandedCenter.getSection(expandedCenter.sectionCoordToIndex(world.getBottomSectionCoord() - 1)).getBlockStateContainer(),
                world.getTopSectionCoord(), expandedCenter.getSection(expandedCenter.sectionCoordToIndex(world.getTopSectionCoord())).getBlockStateContainer());
        completed.put(CanonicalSkyBoundary.TAG, CanonicalSkyBoundary.encode(world.getTopSectionCoord(), boundary.blocks(),
                world.getBottomSectionCoord() - 1, boundary.lowerBlocks()));
        for (NbtElement value : completed.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)value;
            var pos = ChunkSectionPos.from(center, section.getByte("Y"));
            for (LightType type : LightType.values()) {
                if (type == LightType.SKY && !world.getDimension().hasSkyLight()) { section.remove("SkyLight"); continue; }
                byte[] bytes = new byte[2048]; var at = new net.minecraft.util.math.BlockPos.Mutable();
                // Read the effective native field, including SKY's sparse upper-column answer.
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    at.set(center.getStartX() + x, pos.getMinY() + y, center.getStartZ() + z);
                    int index = y * 256 + z * 16 + x;
                    bytes[index / 2] |= (byte)(light.light(type, at) << ((index & 1) * 4));
                }
                section.putByteArray(type == LightType.SKY ? "SkyLight" : "BlockLight", bytes);
            }
        }
        var proof = CanonicalSkyLight.create(world, target, center, world.getBottomSectionCoord(), world.getTopSectionCoord(),
                light.externalFloors(center, world.getTopY()), light.upperGuard(center, world.getTopY()), lightWitnesses);
        completed.put(CanonicalSkyLight.TAG, proof.nbt());
        completed.putBoolean("isLightOn", true);
        return completed;
    }

    static ProtoChunk geometry(ServerWorld world, ChunkPos pos, NbtCompound nbt) throws IOException {
        return geometry(world, pos, nbt, new Decoder(world.getRegistryManager().get(RegistryKeys.BIOME)));
    }

    private static ProtoChunk geometry(ServerWorld world, ChunkPos pos, NbtCompound nbt, Decoder decoder) throws IOException {
        var chunk = new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, world, decoder.biomes, null);
        boolean[] seen = new boolean[chunk.countVerticalSections()];
        for (NbtElement value : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            NbtCompound section = (NbtCompound)value; int index = chunk.sectionCoordToIndex(section.getByte("Y"));
            if (index < 0 || index >= seen.length) continue;
            if (seen[index] || !section.contains("block_states", NbtElement.COMPOUND_TYPE) || !section.contains("biomes", NbtElement.COMPOUND_TYPE))
                throw new IOException("Unready native light geometry section");
            seen[index] = true;
            chunk.getSectionArray()[index] = decoder.section(section);
        }
        for (boolean ready : seen) if (!ready) throw new IOException("Missing geometry cannot become AIR for lighting");
        chunk.setStatus(ChunkStatus.FEATURES); return chunk;
    }

    private static ProtoChunk expandedGeometry(UnboundStorage storage, LogicalChunkGenerator generator,
            FrameState frame, ProtoChunk visible, HeightLimitView height, Decoder decoder) throws IOException {
        var expanded = new ProtoChunk(visible.getPos(), UpgradeData.NO_UPGRADE_DATA, height, decoder.biomes, null);
        copySections(visible, expanded);
        for (int[] range : new int[][]{{height.getBottomY(), visible.getBottomY()}, {visible.getTopY(), height.getTopY()}}) {
            if (range[0] == range[1]) continue;
            // Generate only genuinely excluded rows, not another full copy of the visible window.
            var generated = generator.unpublishedGeometry(frame, visible.getPos(), HeightLimitView.create(range[0], range[1] - range[0]));
            copySections(generated, expanded);
            for (int y = generated.getBottomSectionCoord(); y < generated.getTopSectionCoord(); y++) {
                var saved = storage.savedBodyGeometry(frame, visible.getPos(), y);
                if (saved.isPresent()) expanded.getSectionArray()[expanded.sectionCoordToIndex(y)] = decoder.section(saved.orElseThrow());
            }
        }
        expanded.setStatus(ChunkStatus.FEATURES);
        return expanded;
    }

    private static void copySections(ProtoChunk source, ProtoChunk target) {
        for (int i = 0; i < source.countVerticalSections(); i++)
            target.getSectionArray()[target.sectionCoordToIndex(source.sectionIndexToCoord(i))] = source.getSectionArray()[i];
    }

    private static final class Decoder {
        final Registry<Biome> biomes;
        final Codec<ReadableContainer<RegistryEntry<Biome>>> biomeCodec;
        Decoder(Registry<Biome> biomes) {
            this.biomes = biomes;
            biomeCodec = PalettedContainer.createReadableContainerCodec(biomes.getIndexedEntries(), biomes.createEntryCodec(),
                    PalettedContainer.PaletteProvider.BIOME, biomes.entryOf(BiomeKeys.PLAINS));
        }
        ChunkSection section(NbtCompound section) throws IOException {
            var blocks = BLOCKS.parse(NbtOps.INSTANCE, section.getCompound("block_states")).result().orElseThrow(() -> new IOException("Invalid saved block palette"));
            var biome = biomeCodec.parse(NbtOps.INSTANCE, section.getCompound("biomes")).result().orElseThrow(() -> new IOException("Invalid saved biome palette"));
            return new ChunkSection(blocks, biome);
        }
    }

    private static void ensureHalos(NbtCompound candidate, int bottom, int top) {
        NbtList sections = candidate.getList("sections", NbtElement.COMPOUND_TYPE);
        for (int y : new int[]{bottom - 1, top}) {
            boolean found = false;
            for (NbtElement value : sections) if (((NbtCompound)value).getByte("Y") == y) found = true;
            if (!found) { var halo = new NbtCompound(); halo.putByte("Y", (byte)y); sections.add(halo); }
        }
        candidate.put("sections", sections);
    }
}
