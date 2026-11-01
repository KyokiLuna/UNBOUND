package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.pager.CanonicalSkyRoofIndex;
import dev.kyoki.unbound.pager.SectionStore;
import dev.kyoki.unbound.pager.StoredChunk;
import dev.kyoki.unbound.simulation.SimulationCatchUp;
import dev.kyoki.unbound.simulation.CanonicalPageSimulation;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.PhysicalChunkPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.PalettedContainer;

/** Native containers split into exact section owners; unknown terrain is an explicit readiness result. */
final class CanonicalWindowStorage implements AutoCloseable {
    private static final String HEIGHTMAP_CACHE = "unbound_heightmap_cache";
    private static final List<String> LISTS = List.of("block_entities", "entities", "block_ticks", "fluid_ticks");
    private static final Set<String> CONTAINERS = Set.of("sections", "block_entities", "entities", "block_ticks", "fluid_ticks", "PostProcessing", "Heightmaps", "CarvingMasks", "structures");
    private final SectionStore store;
    private final SectionStorageFormat.Window window;
    private final StorageTranslation.Kind kind;
    private final SectionStructureCatalog structures;
    private final CanonicalSkyRoofIndex columns;
    private final PagedValueStore coordinates;

    private record Parts(NbtCompound header, Map<Integer, NbtCompound> pages) { }
    private record ColumnRead(NbtCompound header, byte[] structures) {
        NbtCompound catalog() throws IOException { return structures == null ? new NbtCompound() : NbtPayload.decode(structures); }
    }

    CanonicalWindowStorage(SectionStore store, PagedValueStore coordinates, SectionStorageFormat.Window window, StorageTranslation.Kind kind) {
        this.store = store; this.window = window; this.kind = kind;
        this.coordinates = coordinates;
        this.columns = new CanonicalSkyRoofIndex(store, coordinates);
        this.structures = new SectionStructureCatalog(coordinates);
    }

    UnboundStorage.WindowRead inspect(FrameState frame, ChunkPos pos) throws IOException {
        ColumnRead column = readColumn(frame, pos);
        NbtCompound header = column.header();
        if (header.isEmpty()) {
            if (kind != StorageTranslation.Kind.REGION) return new UnboundStorage.WindowRead(null, List.of(), Map.of(), false, false, false, false);
            var proto = scratch(frame, pos);
            if (proto != null) return new UnboundStorage.WindowRead(proto, List.of(), Map.of(), true, false, false, false);
            var missing = new ArrayList<Integer>();
            for (int y = window.bottomSection(); y < window.topSection(); y++) missing.add(y);
            // No root means no owned body at any Y. Halos cannot authorize FULL; only nearby
            // excluded records can require preparation of this otherwise fresh column.
            return new UnboundStorage.WindowRead(null, missing, Map.of(), externalAuthorityNearby(frame, pos), false, false, false);
        }
        var pages = new LinkedHashMap<Integer, NbtCompound>();
        var missing = new ArrayList<Integer>();
        boolean any = !header.isEmpty();
        var owned = bodies(frame, pos);
        for (int y = window.bottomSection() - 1; y <= window.topSection(); y++) {
            var saved = page(frame, pos, y, owned);
            if (saved.isPresent()) {
                NbtCompound page = NbtPayload.decode(saved.orElseThrow().payload());
                pages.put(y, page); any |= page.getBoolean("body");
            }
            if (y >= window.bottomSection() && y < window.topSection() && !pages.getOrDefault(y, new NbtCompound()).getBoolean("body")) missing.add(y);
        }
        if (kind != StorageTranslation.Kind.REGION) {
            if (!any) return new UnboundStorage.WindowRead(null, List.of(), Map.of(), false, false, false, false);
            // Absence in entity/POI persistence means no saved records, rather than ungenerated terrain.
            for (int y : missing) pages.put(y, emptyPage(header));
            missing.clear();
        }
        if (kind == StorageTranslation.Kind.REGION && !any) {
            var proto = scratch(frame, pos);
            if (proto != null) return new UnboundStorage.WindowRead(proto, List.of(), Map.of(), true, false, false, false);
            // A fresh visible column can still receive light from saved excluded owners nearby.
            // Do not send it down native's pristine generation path before that authority is merged.
            any = externalAuthorityNearby(frame, pos);
        }
        if (!missing.isEmpty()) return new UnboundStorage.WindowRead(null, missing, metadata(pages), any, false, false, false);
        return assemble(frame, pos, header, pages, any, false, null, kind == StorageTranslation.Kind.REGION ? column.catalog() : null);
    }

    UnboundStorage.WindowRead prepare(FrameState frame, ChunkPos pos, NbtCompound fresh) throws IOException {
        if (kind != StorageTranslation.Kind.REGION) throw new IOException("Only terrain generation needs a fresh-window merge");
        Parts candidate = split(frame, pos, fresh);
        var pages = new LinkedHashMap<>(candidate.pages());
        boolean replaced = false, generated = false;
        var owned = bodies(frame, pos);
        for (int y = window.bottomSection() - 1; y <= window.topSection(); y++) {
            var stored = page(frame, pos, y, owned);
            if (stored.isPresent()) {
                var page = NbtPayload.decode(stored.orElseThrow().payload());
                if (page.getBoolean("body") || y < window.bottomSection() || y >= window.topSection()) {
                    pages.put(y, page); replaced = true; continue;
                }
            }
            if (y >= window.bottomSection() && y < window.topSection()) generated = true;
        }
        return assemble(frame, pos, candidate.header(), pages, replaced, replaced && generated, fresh.getCompound("structures"), catalog(frame, pos));
    }

    /** Excluded geometry still has the same exact owner; a saved light halo is never a body substitute. */
    java.util.Optional<NbtCompound> bodyGeometry(FrameState frame, ChunkPos pos, int sectionY) throws IOException {
        return bodyGeometry(key(frame, pos, sectionY));
    }
    java.util.Optional<NbtCompound> bodyGeometry(LogicalSectionKey owner) throws IOException {
        if (kind != StorageTranslation.Kind.REGION) throw new IOException("Only terrain owns block geometry");
        var stored = columns.readBody(owner);
        if (stored.isEmpty()) return java.util.Optional.empty();
        var page = NbtPayload.decode(stored.orElseThrow().payload());
        if (!page.getBoolean("body")) throw new IOException("An indexed BODY has no authoritative section geometry");
        return java.util.Optional.of(bodyGeometry(page).copy());
    }

    java.util.Optional<NbtCompound> beaconBodyGeometry(LogicalSectionKey owner) throws IOException {
        var body = bodyGeometry(owner);
        if (body.isEmpty() && columns.readSummary(owner).isPresent())
            throw new IOException("Recorded beacon section has no authoritative FULL BODY");
        return body;
    }

    /** The SKY index locates candidates only; native beacon opacity decides the actual obstruction. */
    CanonicalBeacon.Page beaconStep(FrameState frame, ChunkPos pos, int localX, int localZ,
            int topSection, ExactInteger maxExclusive) throws IOException {
        if (kind != StorageTranslation.Kind.REGION) throw new IOException("Only terrain owns beacon geometry");
        if (localX < 0 || localX >= 16 || localZ < 0 || localZ >= 16) throw new IllegalArgumentException("Outside column");
        var first = key(frame, pos, topSection);
        ExactInteger[] heights = maxExclusive == null ? columns.highestAll(first.space(), first.x(), first.z())
                : columns.highestAll(first.space(), first.x(), first.z(), first.y(), maxExclusive);
        var height = heights[localX + 16 * localZ];
        if (height == null) return new CanonicalBeacon.Page(CanonicalBeacon.Result.OPEN, null);
        var sectionY = dev.kyoki.unbound.spatial.GridMath.split(height.subtract(ExactInteger.ONE), 16).index();
        if (sectionY.compareTo(first.y()) < 0) return new CanonicalBeacon.Page(CanonicalBeacon.Result.OPEN, null);
        var owner = new LogicalSectionKey(first.space(), first.x(), sectionY, first.z());
        var stored = columns.readBody(owner);
        if (stored.isEmpty()) return new CanonicalBeacon.Page(CanonicalBeacon.Result.UNKNOWN, sectionY);
        var page = NbtPayload.decode(stored.orElseThrow().payload());
        if (!page.getBoolean("body")) return new CanonicalBeacon.Page(CanonicalBeacon.Result.UNKNOWN, sectionY);
        var blocks = decodeBlocks(bodyGeometry(page).getCompound("block_states"));
        var row = dev.kyoki.unbound.spatial.BeaconRay.row(sectionY);
        var result = CanonicalBeacon.testPage(blocks, localX, localZ, pos.getStartX(), row.bottomY(), pos.getStartZ());
        return new CanonicalBeacon.Page(result, sectionY);
    }

    private static NbtCompound bodyGeometry(NbtCompound page) throws IOException {
        var section = page.getCompound("section");
        if (!"minecraft:full".equals(page.getCompound("metadata").getString("Status"))
                || !section.contains("block_states", NbtElement.COMPOUND_TYPE)
                || !section.contains("biomes", NbtElement.COMPOUND_TYPE))
            throw new IOException("Excluded saved section has no authoritative FULL geometry");
        return section;
    }

    void write(FrameState frame, ChunkPos pos, NbtCompound nbt) throws IOException {
        write(frame, pos, nbt, false);
    }

    void writePrepared(FrameState frame, ChunkPos pos, NbtCompound nbt) throws IOException {
        write(frame, pos, nbt, true);
    }

    private void write(FrameState frame, ChunkPos pos, NbtCompound nbt, boolean prepared) throws IOException {
        if (kind == StorageTranslation.Kind.REGION && nbt == null) throw new IOException("Deleting canonical terrain requires a deterministic regeneration proof");
        if (kind == StorageTranslation.Kind.REGION && !"minecraft:full".equals(nbt.getString("Status"))) {
            NbtCompound scratch = nbt.copy(); StorageTranslation.stamp(scratch, pos.x, pos.z);
            store.store(scratchKey(frame, pos), NbtPayload.encode(scratch));
            return;
        }
        Parts parts = split(frame, pos, nbt == null ? new NbtCompound() : nbt);
        boolean lightAuthority = kind != StorageTranslation.Kind.REGION || validLightAuthority(frame, pos, parts.header());
        if (prepared && !lightAuthority) throw new IOException("A completed private LIGHT stage must carry exact current source witnesses");
        var bodies = new LinkedHashMap<Integer, NbtCompound>();
        var halos = new LinkedHashMap<Integer, NbtCompound>();
        var summaries = new HashMap<Integer, byte[]>();
        for (var entry : parts.pages().entrySet()) {
            NbtCompound page = entry.getValue();
            if (!page.getBoolean("body")) {
                var old = columns.readBody(key(frame, pos, entry.getKey()));
                if (old.isPresent()) {
                    var previous = NbtPayload.decode(old.orElseThrow().payload());
                    if (previous.getBoolean("body")) {
                        var geometry = previous.getCompound("section");
                        // An independently generated halo has not seen this body's edits or emitters.
                        // Its arrays cannot replace authoritative body lighting or upgrade its proof.
                        boolean same = true;
                        for (String light : List.of("BlockLight", "SkyLight"))
                            same &= java.util.Objects.equals(geometry.get(light), page.getCompound("section").get(light));
                        if (!same) previous.getCompound("metadata").putBoolean("isLightOn", false);
                        page = previous;
                        summaries.put(entry.getKey(), columns.readSummary(key(frame, pos, entry.getKey())).orElseThrow(() -> new IOException("Owned body has no matching SKY summary")));
                    }
                }
            }
            (page.getBoolean("body") ? bodies : halos).put(entry.getKey(), page);
        }
        var column = key(frame, pos, 0).column();
        var updates = new ArrayList<CanonicalSkyRoofIndex.BodyUpdate>();
        NbtCompound catalog = new NbtCompound();
        if (kind == StorageTranslation.Kind.REGION) {
            requireBoundary(parts.header());
            var view = new SummaryGeometry(frame, pos, bodies, parts.header());
            // Replacing the bottom row may alter the interface owned by the preceding saved section.
            int below = window.bottomSection() - 1;
            var previous = columns.readBody(key(frame, pos, below));
            if (previous.isPresent()) {
                bodies.putIfAbsent(below, NbtPayload.decode(previous.orElseThrow().payload()));
                view.add(below, bodies.get(below));
            }
            for (int y = window.bottomSection(); y < window.topSection(); y++) summaries.put(y, view.summary(y));
            if (bodies.containsKey(below)) summaries.put(below, view.summary(below));
            catalog = structures.merge(frame, pos, nbt.getCompound("structures"), catalog(frame, pos));
        }
        var baselineSections = kind == StorageTranslation.Kind.REGION && lightAuthority
                ? baselineSections(frame, pos, parts.header(), bodies, summaries) : Set.<ExactInteger>of();
        // The certificate is consumed here. Only source revisions and exact owners belong in
        // the durable light proof; this bounded input snapshot is not another body owner.
        if (kind == StorageTranslation.Kind.REGION) parts.header().getCompound(CanonicalSkyLight.TAG).remove("fresh_baseline");
        for (var entry : bodies.entrySet()) {
            byte[] geometry = kind == StorageTranslation.Kind.REGION ? NbtPayload.encode(entry.getValue().getCompound("section").getCompound("block_states")) : new byte[0];
            byte[] summary = kind == StorageTranslation.Kind.REGION ? summaries.get(entry.getKey()) : new byte[256];
            if (summary == null) throw new IOException("A body cannot publish without its native SKY summary");
            updates.add(new CanonicalSkyRoofIndex.BodyUpdate(key(frame, pos, entry.getKey()), NbtPayload.encode(entry.getValue()), geometry, summary));
        }
        columns.replaceColumn(frame.space(), column.x(), column.z(), updates,
                new CanonicalSkyRoofIndex.ColumnMetadata(NbtPayload.encode(parts.header()), NbtPayload.encode(catalog)), baselineSections);
        if (kind == StorageTranslation.Kind.REGION) {
            // Only this private preparation has solved the incoming replacement geometry. A
            // normal save may preserve an unchanged proof, but cannot certify a geometry edit.
            if (prepared) rebindSelfWitness(frame, pos, parts.header().getCompound(CanonicalSkyLight.TAG));
            lightAuthority &= prepared || validLightAuthority(frame, pos, parts.header());
            parts.header().putBoolean("isLightOn", parts.header().getBoolean("isLightOn") && lightAuthority);
            columns.replaceColumnMetadata(frame.space(), column.x(), column.z(), NbtPayload.encode(parts.header()), NbtPayload.encode(catalog));
            if (prepared) nbt.put(CanonicalSkyLight.TAG, parts.header().getCompound(CanonicalSkyLight.TAG).copy());
        }
        for (var entry : halos.entrySet()) store.store(key(frame, pos, entry.getKey()), NbtPayload.encode(entry.getValue()));
        if (kind == StorageTranslation.Kind.REGION) store.erase(scratchKey(frame, pos));
    }

    void flush() throws IOException { columns.flush(); store.flush(); }
    @Override public void close() throws IOException { try { flush(); } finally { store.close(); } }

    CanonicalSkyRoofIndex.Revisions revisions(FrameState frame, ChunkPos pos) throws IOException {
        var column = key(frame, pos, 0).column();
        return columns.revisions(frame.space(), column.x(), column.z());
    }

    ExactInteger[] skyCutoffs(FrameState frame, ChunkPos pos) throws IOException {
        var column = key(frame, pos, 0).column();
        return columns.highestAll(frame.space(), column.x(), column.z());
    }

    /** Complete identities accompany revision tokens; the digest used by the pager only routes them. */
    NbtCompound captureSkyWitnesses(FrameState frame, ChunkPos center) throws IOException {
        var result = new NbtCompound(); result.putInt("format", 1);
        var entries = new NbtList();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++) {
            var column = key(frame, new ChunkPos(x, z), 0).column();
            var version = columns.revisions(frame.space(), column.x(), column.z());
            var entry = new NbtCompound();
            entry.putByteArray("owner", GameplayAddressPersistence.encode(coordinates,
                    GameplayPosition.blocks(frame.space(), column.x(), ExactInteger.ZERO, column.z())));
            entry.putUuid("geometry", version.geometry()); entry.putUuid("sky", version.sky());
            entries.add(entry);
        }
        result.put("columns", entries); return result;
    }

    boolean validateSkyWitnesses(FrameState frame, ChunkPos center, NbtCompound witnesses) throws IOException {
        return checkedSkyWitnesses(frame, center, witnesses) != null;
    }

    /** The IO lane can transfer the versions it just validated directly into a saved-LIGHT lease. */
    java.util.Optional<Map<dev.kyoki.unbound.spatial.LogicalChunkKey, CanonicalSkyRoofIndex.Revisions>> validatedSkyWitnesses(
            FrameState frame, ChunkPos center, NbtCompound witnesses) throws IOException {
        var sources = checkedSkyWitnesses(frame, center, witnesses);
        return sources == null ? java.util.Optional.empty() : java.util.Optional.of(Map.copyOf(sources));
    }

    private Map<dev.kyoki.unbound.spatial.LogicalChunkKey, CanonicalSkyRoofIndex.Revisions> checkedSkyWitnesses(
            FrameState frame, ChunkPos center, NbtCompound witnesses) throws IOException {
        if (witnesses.getInt("format") != 1 || !witnesses.contains("columns", NbtElement.LIST_TYPE)) return null;
        var entries = witnesses.getList("columns", NbtElement.COMPOUND_TYPE);
        if (entries.size() != 9) return null;
        var expected = new LinkedHashMap<dev.kyoki.unbound.spatial.LogicalChunkKey, CanonicalSkyRoofIndex.Revisions>();
        for (int z = center.z - 1; z <= center.z + 1; z++) for (int x = center.x - 1; x <= center.x + 1; x++)
            expected.put(key(frame, new ChunkPos(x, z), 0).column(), null);
        for (NbtElement value : entries) {
            var entry = (NbtCompound)value;
            if (!entry.contains("owner", NbtElement.BYTE_ARRAY_TYPE) || !entry.containsUuid("geometry") || !entry.containsUuid("sky")) return null;
            var owner = witnessOwner(entry);
            if (owner == null || !expected.containsKey(owner) || expected.get(owner) != null) return null;
            var current = columns.revisions(owner.space(), owner.x(), owner.z());
            if (!current.geometry().equals(entry.getUuid("geometry")) || !current.sky().equals(entry.getUuid("sky"))) return null;
            expected.put(owner, current);
        }
        return expected;
    }

    private boolean validLightAuthority(FrameState frame, ChunkPos pos, NbtCompound header) throws IOException {
        if (!header.contains(CanonicalSkyLight.TAG, NbtElement.COMPOUND_TYPE)) return false;
        CanonicalSkyLight.Proof proof;
        try { proof = CanonicalSkyLight.decode(coordinates, header.getCompound(CanonicalSkyLight.TAG)); }
        catch (IOException | IllegalArgumentException invalid) { return false; }
        return proof.matches(frame, pos, window.bottomSection(), window.topSection())
                && validateSkyWitnesses(frame, pos, proof.witnesses());
    }

    private Set<ExactInteger> baselineSections(FrameState frame, ChunkPos pos, NbtCompound header,
            Map<Integer, NbtCompound> bodies, Map<Integer, byte[]> summaries) {
        var proof = header.getCompound(CanonicalSkyLight.TAG);
        if (!proof.contains("fresh_baseline", NbtElement.COMPOUND_TYPE)) return Set.of();
        var baseline = proof.getCompound("fresh_baseline");
        var entries = baseline.getList("sections", NbtElement.COMPOUND_TYPE);
        if (entries.size() != window.height() / 16) return Set.of();
        var seen = new java.util.HashSet<Integer>();
        var proven = new java.util.HashSet<ExactInteger>();
        for (NbtElement value : entries) {
            var entry = (NbtCompound)value;
            if (!entry.contains("Y", NbtElement.INT_TYPE) || !entry.contains("block_states", NbtElement.COMPOUND_TYPE)
                    || !entry.contains("sky_summary", NbtElement.BYTE_ARRAY_TYPE)) return Set.of();
            int y = entry.getInt("Y");
            if (y < window.bottomSection() || y >= window.topSection() || !seen.add(y)) return Set.of();
            var body = bodies.get(y); byte[] summary = entry.getByteArray("sky_summary");
            if (body == null || !body.getBoolean("body") || summary.length != 256
                    || !entry.getCompound("block_states").equals(body.getCompound("section").getCompound("block_states"))
                    || !Arrays.equals(summary, summaries.get(y))) return Set.of();
            proven.add(key(frame, pos, y).y());
        }
        return Set.copyOf(proven);
    }

    private void rebindSelfWitness(FrameState frame, ChunkPos center, NbtCompound proof) throws IOException {
        var expected = key(frame, center, 0).column();
        var version = columns.revisions(expected.space(), expected.x(), expected.z());
        var entries = proof.getCompound("witnesses").getList("columns", NbtElement.COMPOUND_TYPE);
        for (NbtElement value : entries) {
            var entry = (NbtCompound)value;
            if (expected.equals(witnessOwner(entry))) {
                entry.putUuid("geometry", version.geometry()); entry.putUuid("sky", version.sky()); return;
            }
        }
        throw new IOException("A prepared LIGHT proof has no exact self witness");
    }

    private dev.kyoki.unbound.spatial.LogicalChunkKey witnessOwner(NbtCompound entry) throws IOException {
        GameplayPosition owner;
        try { owner = GameplayAddressPersistence.decode(coordinates, entry.getByteArray("owner")); }
        catch (IllegalArgumentException | ArithmeticException invalid) { return null; }
        if (owner.x().fraction().signum() != 0 || owner.y().fraction().signum() != 0 || owner.z().fraction().signum() != 0
                || owner.y().absoluteBlock().signum() != 0) return null;
        return new dev.kyoki.unbound.spatial.LogicalChunkKey(owner.space(), owner.x().absoluteBlock(), owner.z().absoluteBlock());
    }

    private Parts split(FrameState frame, ChunkPos pos, NbtCompound nbt) throws IOException {
        // The actor already owns an immutable input snapshot. Copy only the independent
        // retained header, not the large native section/tick containers discarded here.
        // Ingress receipts belong to actor admission, never to durable per-page metadata.
        NbtCompound header = new NbtCompound();
        for (String name : nbt.getKeys()) {
            if (CONTAINERS.contains(name) || name.equals("Sections") || name.equals("Entities")
                    || name.equals(CanonicalTickMetadata.STORAGE_FRAME) || name.equals(StorageTranslation.STAMP)
                    || name.equals(CanonicalPageSimulation.PAGES_TAG) || name.equals(HEIGHTMAP_CACHE)
                    || name.equals(SimulationCatchUp.TIME_TAG) || name.equals(SimulationCatchUp.SPEED_TAG)) continue;
            header.put(name, nbt.get(name).copy());
        }
        if (!header.contains("DataVersion", NbtElement.NUMBER_TYPE)) header.putInt("DataVersion", SharedConstants.getGameVersion().getSaveVersion().getId());
        if (kind == StorageTranslation.Kind.REGION && header.contains(CanonicalSkyBoundary.TAG, NbtElement.COMPOUND_TYPE)) {
            requireBoundary(header);
            var owner = key(frame, pos, window.topSection());
            header.getCompound(CanonicalSkyBoundary.TAG).putByteArray(CanonicalSkyBoundary.OWNER,
                    GameplayAddressPersistence.encode(coordinates, GameplayPosition.blocks(owner.space(), owner.x(), owner.y(), owner.z())));
            if (header.getCompound(CanonicalSkyBoundary.TAG).contains(CanonicalSkyBoundary.LOWER_BLOCKS, NbtElement.COMPOUND_TYPE)) {
                var lower = key(frame, pos, window.bottomSection() - 1);
                header.getCompound(CanonicalSkyBoundary.TAG).putByteArray(CanonicalSkyBoundary.LOWER_OWNER,
                        GameplayAddressPersistence.encode(coordinates, GameplayPosition.blocks(lower.space(), lower.x(), lower.y(), lower.z())));
            }
        }
        String snapshot = UUID.randomUUID().toString();
        if (kind == StorageTranslation.Kind.REGION) {
            NbtCompound maps = checkedHeightmaps(nbt.getCompound("Heightmaps"));
            if (maps != null) {
                var owner = key(frame, pos, window.bottomSection());
                var cache = new NbtCompound(); cache.putInt("format", 1); cache.putInt("height", window.height()); cache.putString("snapshot", snapshot);
                cache.putByteArray("owner", GameplayAddressPersistence.encode(coordinates,
                        GameplayPosition.blocks(owner.space(), owner.x(), owner.y(), owner.z())));
                cache.put("maps", maps); header.put(HEIGHTMAP_CACHE, cache);
            }
        }
        NbtCompound pageHeader = header.copy(); pageHeader.remove(CanonicalSkyBoundary.TAG); pageHeader.remove(CanonicalSkyLight.TAG); pageHeader.remove(HEIGHTMAP_CACHE);
        var pages = new LinkedHashMap<Integer, NbtCompound>();
        for (int y = window.bottomSection(); y < window.topSection(); y++) {
            var page = emptyPage(pageHeader); page.putString("snapshot", snapshot);
            NbtCompound metadata = page.getCompound("metadata");
            NbtCompound clock = CanonicalPageSimulation.sectionMetadata(nbt, y);
            for (String key : clock.getKeys()) metadata.put(key, clock.get(key).copy());
            pages.put(y, page);
        }
        if (kind == StorageTranslation.Kind.POI) {
            NbtCompound sections = nbt.getCompound("Sections");
            for (String name : sections.getKeys()) {
                int y;
                try { y = Integer.parseInt(name); } catch (NumberFormatException invalid) { throw new IOException("Invalid native POI section", invalid); }
                requireBody(pages, y).put("poi", SectionNbtCoordinates.poi(sections.getCompound(name), -pos.getStartX(), Math.negateExact(Math.multiplyExact(y, 16)), -pos.getStartZ()));
            }
            return new Parts(header, pages);
        }
        if (kind == StorageTranslation.Kind.ENTITIES) {
            splitList(frame, pos, nbt.getList("Entities", NbtElement.COMPOUND_TYPE), "Entities", pages);
            return new Parts(header, pages);
        }
        if (!"minecraft:full".equals(nbt.getString("Status"))) throw new IOException("Only a completed FULL snapshot can own canonical terrain sections");
        if (nbt.getInt("yPos") != window.bottomSection()) throw new IOException("Native snapshot has a different physical section window");
        for (String unsupported : List.of("UpgradeData", "blending_data", "below_zero_retrogen"))
            if (nbt.contains(unsupported)) throw new IOException("Fresh canonical storage cannot convert legacy upgrade metadata: " + unsupported);
        var seen = new java.util.HashSet<Integer>();
        for (NbtElement element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            NbtCompound section = (NbtCompound)element;
            if (!section.contains("Y", NbtElement.BYTE_TYPE)) throw new IOException("Native section has no bounded byte Y");
            int y = section.getByte("Y");
            if (!seen.add(y)) throw new IOException("Duplicate native section");
            if (y < window.bottomSection() - 1 || y > window.topSection()) throw new IOException("Native section lies outside its geometry/light halo");
            var page = pages.computeIfAbsent(y, ignored -> haloPage(header));
            NbtCompound geometry = section.copy(); geometry.remove("Y");
            if (page.getBoolean("body") && (!geometry.contains("block_states", NbtElement.COMPOUND_TYPE) || !geometry.contains("biomes", NbtElement.COMPOUND_TYPE)))
                throw new IOException("Missing native geometry/biomes cannot be saved as an empty section");
            page.put("section", geometry);
        }
        for (int y = window.bottomSection() - 1; y <= window.topSection(); y++)
            if (!seen.contains(y)) throw new IOException("Native snapshot omits a real section or authoritative light halo: " + y);
        NbtList post = nbt.getList("PostProcessing", NbtElement.LIST_TYPE);
        if (post.size() != window.height() / 16) throw new IOException("Native post-processing has a different section window");
        for (int y = window.bottomSection(); y < window.topSection(); y++) {
            var page = pages.get(y); page.put("post", post.get(y - window.bottomSection()).copy());
            NbtCompound masks = new NbtCompound();
            for (String carver : nbt.getCompound("CarvingMasks").getKeys()) {
                long[] mask = nbt.getCompound("CarvingMasks").getLongArray(carver);
                int start = (y - window.bottomSection()) * 64;
                masks.putLongArray(carver, start >= mask.length ? new long[0] : Arrays.copyOfRange(mask, start, Math.min(start + 64, mask.length)));
            }
            page.put("carves", masks);
        }
        for (String list : LISTS) splitList(frame, pos, nbt.getList(list, NbtElement.COMPOUND_TYPE), list, pages);
        return new Parts(header, pages);
    }

    private void splitList(FrameState frame, ChunkPos pos, NbtList values, String name, Map<Integer, NbtCompound> pages) throws IOException {
        for (NbtElement element : values) {
            NbtCompound value = (NbtCompound)element;
            boolean entity = name.equals("entities") || name.equals("Entities");
            double at = entity ? value.getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(1) : value.getInt("y");
            if (!Double.isFinite(at) || at < window.bottomY() || at >= (long)window.bottomY() + window.height()) throw new IOException("Position-bearing record lies outside its owned native window");
            int y = Math.floorDiv((int)Math.floor(at), 16);
            NbtCompound page = requireBody(pages, y);
            NbtList list = page.getList(name, NbtElement.COMPOUND_TYPE);
            NbtCompound local = name.endsWith("_ticks") ? SectionNbtCoordinates.tick(value, -pos.getStartX(), -y * 16, -pos.getStartZ())
                    : SectionNbtCoordinates.deep(value, frame.space(), -pos.getStartX(), -y * 16, -pos.getStartZ());
            list.add(local); page.put(name, list);
        }
    }

    private UnboundStorage.WindowRead assemble(FrameState frame, ChunkPos pos, NbtCompound header,
            Map<Integer, NbtCompound> pages, boolean anyStored, boolean relight, NbtCompound freshStructures, NbtCompound savedStructures) throws IOException {
        NbtCompound nbt = header.copy();
        nbt.remove(CanonicalTickMetadata.STORAGE_FRAME);
        nbt.remove(CanonicalSkyBoundary.TAG);
        nbt.remove(HEIGHTMAP_CACHE);
        if (kind == StorageTranslation.Kind.REGION) {
            NbtCompound boundary = boundary(frame, pos, header, pages);
            if (boundary == null) relight = true;
            else nbt.put(CanonicalSkyBoundary.TAG, boundary);
            relight |= !validLightAuthority(frame, pos, header);
        }
        var metadata = metadata(pages);
        Long simulation = null; Integer speed = null; boolean mixedClocks = false;
        boolean unstampedClock = false;
        var pendingSnapshots = new java.util.HashSet<String>();
        var geometrySnapshots = new java.util.HashSet<String>();
        boolean light = true;
        long epoch = header.getLong("LastUpdate");
        for (int y = window.bottomSection(); y < window.topSection(); y++) {
            var page = requireBody(pages, y); var meta = page.getCompound("metadata");
            if (kind == StorageTranslation.Kind.REGION) {
                if (!"minecraft:full".equals(meta.getString("Status"))
                        || !page.getCompound("section").contains("block_states", NbtElement.COMPOUND_TYPE)
                        || !page.getCompound("section").contains("biomes", NbtElement.COMPOUND_TYPE))
                    throw new IOException("Stored section lacks authoritative FULL geometry/biomes: " + y);
                geometrySnapshots.add(page.getString("snapshot"));
            }
            epoch = Math.max(epoch, meta.getLong("LastUpdate")); light &= meta.getBoolean("isLightOn");
            if (meta.contains(SimulationCatchUp.TIME_TAG, NbtElement.LONG_TYPE)) {
                long time = meta.getLong(SimulationCatchUp.TIME_TAG); int value = meta.getInt(SimulationCatchUp.SPEED_TAG);
                if (simulation != null && (simulation != time || speed != value)) mixedClocks = true;
                simulation = time; speed = value;
            } else unstampedClock = true;
            for (String ticks : List.of("block_ticks", "fluid_ticks")) for (NbtElement entry : page.getList(ticks, NbtElement.COMPOUND_TYPE))
                if (((NbtCompound)entry).contains(CanonicalTickMetadata.PENDING, NbtElement.LONG_TYPE)) pendingSnapshots.add(page.getString("snapshot"));
        }
        mixedClocks |= simulation != null && unstampedClock;
        // A different write may have changed an overlapping body's boundary light. Admission must reconcile it.
        relight |= geometrySnapshots.size() > 1;
        if (mixedClocks) { nbt.remove(SimulationCatchUp.TIME_TAG); nbt.remove(SimulationCatchUp.SPEED_TAG); }
        else if (simulation != null) { nbt.putLong(SimulationCatchUp.TIME_TAG, simulation); nbt.putInt(SimulationCatchUp.SPEED_TAG, speed); }
        if (kind == StorageTranslation.Kind.POI) {
            var sections = new NbtCompound();
            for (int y = window.bottomSection(); y < window.topSection(); y++) if (pages.get(y).contains("poi"))
                sections.put(Integer.toString(y), SectionNbtCoordinates.poi(pages.get(y).getCompound("poi"), pos.getStartX(), y * 16, pos.getStartZ()));
            nbt.put("Sections", sections);
            return new UnboundStorage.WindowRead(nbt, List.of(), metadata, anyStored, false, false, false);
        }
        if (kind == StorageTranslation.Kind.ENTITIES) {
            nbt.putIntArray("Position", new int[]{pos.x, pos.z}); nbt.put("Entities", assembleList(frame, pos, pages, "Entities", epoch));
            return new UnboundStorage.WindowRead(nbt, List.of(), metadata, anyStored, false, false, false);
        }
        var sections = new NbtList(); var post = new NbtList(); var masks = new NbtCompound();
        for (int y = window.bottomSection() - 1; y <= window.topSection(); y++) {
            var page = pages.get(y);
            if (page == null || !page.contains("section")) { relight = true; continue; }
            NbtCompound section = page.getCompound("section").copy();
            if (y < window.bottomSection() || y >= window.topSection()) { section.remove("block_states"); section.remove("biomes"); }
            section.putByte("Y", (byte)y); sections.add(section);
            if (y < window.bottomSection() || y >= window.topSection()) continue;
            post.add(page.contains("post") ? page.get("post").copy() : new NbtList());
            for (String carver : page.getCompound("carves").getKeys()) {
                long[] joined = masks.contains(carver) ? masks.getLongArray(carver) : new long[window.height() / 16 * 64];
                long[] slice = page.getCompound("carves").getLongArray(carver);
                System.arraycopy(slice, 0, joined, (y - window.bottomSection()) * 64, slice.length); masks.putLongArray(carver, joined);
            }
        }
        for (String carver : masks.getKeys().toArray(new String[0])) {
            long[] bits = masks.getLongArray(carver); int length = bits.length; while (length > 0 && bits[length - 1] == 0) length--;
            masks.putLongArray(carver, Arrays.copyOf(bits, length));
        }
        nbt.putInt("xPos", pos.x); nbt.putInt("zPos", pos.z); nbt.putInt("yPos", window.bottomSection());
        nbt.putLong("LastUpdate", epoch); nbt.put("sections", sections); nbt.put("PostProcessing", post);
        nbt.put("CarvingMasks", masks);
        NbtCompound heights = matchingHeightmaps(frame, pos, header, pages);
        if (heights == null) nbt.remove("Heightmaps"); // Mixed/uncertain windows retain native reconstruction from their actual merged geometry.
        else nbt.put("Heightmaps", heights);
        for (String name : LISTS) nbt.put(name, assembleList(frame, pos, pages, name, epoch));
        nbt.put("structures", structures.read(frame, pos, window.bottomY(), window.bottomY() + window.height(), freshStructures, savedStructures));
        CanonicalPageSimulation.prepare(nbt, metadata, false);
        nbt.putString("Status", "minecraft:full");
        nbt.putBoolean("isLightOn", light && !relight);
        return new UnboundStorage.WindowRead(nbt, List.of(), metadata, anyStored, !light || relight, mixedClocks, pendingSnapshots.size() > 1);
    }

    private NbtList assembleList(FrameState frame, ChunkPos pos, Map<Integer, NbtCompound> pages, String name, long epoch) throws IOException {
        var records = new ArrayList<NbtCompound>();
        for (int y = window.bottomSection(); y < window.topSection(); y++) {
            var page = pages.get(y);
            for (NbtElement element : page.getList(name, NbtElement.COMPOUND_TYPE)) {
                NbtCompound value = (NbtCompound)element;
                NbtCompound shifted = name.endsWith("_ticks") ? SectionNbtCoordinates.tick(value, pos.getStartX(), y * 16, pos.getStartZ())
                        : SectionNbtCoordinates.deep(value, frame.space(), pos.getStartX(), y * 16, pos.getStartZ());
                // Assigned deadlines are restored directly by CanonicalTickScheduler before activation;
                // retaining native t avoids imposing an integer-age cap on the authoritative long deadline.
                records.add(shifted);
            }
        }
        if (name.endsWith("_ticks")) records.sort(Comparator.comparingLong((NbtCompound value) -> value.contains(CanonicalTickMetadata.DEADLINE) ? value.getLong(CanonicalTickMetadata.DEADLINE) : value.getInt("t"))
                .thenComparingInt(value -> value.getInt("p")).thenComparingLong(value -> value.contains(CanonicalTickMetadata.ORDER) ? value.getLong(CanonicalTickMetadata.ORDER) : value.getLong(CanonicalTickMetadata.PENDING)));
        NbtList list = new NbtList(); records.forEach(list::add); return list;
    }

    private ColumnRead readColumn(FrameState frame, ChunkPos pos) throws IOException {
        var column = key(frame, pos, 0).column();
        var metadata = columns.readColumnMetadata(frame.space(), column.x(), column.z());
        if (metadata.isEmpty() && !columns.revisions(frame.space(), column.x(), column.z()).body().equals(new UUID(0, 0)))
            throw new IOException("Owned canonical column has no matching native header and structure catalog");
        return metadata.isPresent() ? new ColumnRead(NbtPayload.decode(metadata.orElseThrow().header()), metadata.orElseThrow().structures())
                : new ColumnRead(new NbtCompound(), null);
    }

    private NbtCompound scratch(FrameState frame, ChunkPos pos) throws IOException {
        var proto = store.peek(scratchKey(frame, pos));
        if (proto.isEmpty()) return null;
        NbtCompound nbt = NbtPayload.decode(proto.orElseThrow().payload());
        StorageTranslation.toCurrent(kind, nbt, frame.origin().chunkKey(new PhysicalChunkPosition(pos.x, pos.z)), pos.x, pos.z);
        nbt.remove(CanonicalTickMetadata.STORAGE_FRAME);
        return nbt;
    }

    private NbtCompound catalog(FrameState frame, ChunkPos pos) throws IOException {
        var column = key(frame, pos, 0).column();
        var metadata = columns.readColumnMetadata(frame.space(), column.x(), column.z());
        return metadata.isPresent() ? NbtPayload.decode(metadata.orElseThrow().structures()) : new NbtCompound();
    }

    /** Native Heightmap stores 256 bounded offsets using ceilLog2(height+1) bits (Heightmap:constructor/setTo). */
    private NbtCompound checkedHeightmaps(NbtCompound maps) {
        int bits = net.minecraft.util.math.MathHelper.ceilLog2(window.height() + 1);
        int perLong = 64 / bits, length = (256 + perLong - 1) / perLong;
        var result = new NbtCompound();
        for (var type : net.minecraft.world.chunk.ChunkStatus.FULL.getHeightmapTypes()) {
            String name = type.getName();
            if (!maps.contains(name, NbtElement.LONG_ARRAY_TYPE)) return null;
            long[] values = maps.getLongArray(name);
            if (values.length != length) return null;
            var packed = new net.minecraft.util.collection.PackedIntegerArray(bits, 256, values);
            for (int i = 0; i < 256; i++) if (packed.get(i) > window.height()) return null;
            result.put(name, maps.get(name).copy());
        }
        return result;
    }

    /** A changed/overlapping page never borrows a whole-column heightmap from another snapshot or window. */
    private NbtCompound matchingHeightmaps(FrameState frame, ChunkPos pos, NbtCompound header, Map<Integer, NbtCompound> pages) {
        var cache = header.getCompound(HEIGHTMAP_CACHE);
        if (cache.getInt("format") != 1 || cache.getInt("height") != window.height()
                || !cache.contains("owner", NbtElement.BYTE_ARRAY_TYPE) || cache.getString("snapshot").isEmpty()) return null;
        String snapshot = cache.getString("snapshot");
        for (int y = window.bottomSection(); y < window.topSection(); y++)
            if (!snapshot.equals(pages.get(y).getString("snapshot"))) return null;
        try {
            var owner = GameplayAddressPersistence.decode(coordinates, cache.getByteArray("owner"));
            var expected = key(frame, pos, window.bottomSection());
            if (!owner.space().equals(expected.space()) || owner.x().fraction().signum() != 0
                    || owner.y().fraction().signum() != 0 || owner.z().fraction().signum() != 0
                    || !owner.x().absoluteBlock().equals(expected.x()) || !owner.y().absoluteBlock().equals(expected.y())
                    || !owner.z().absoluteBlock().equals(expected.z())) return null;
            return checkedHeightmaps(cache.getCompound("maps"));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null; // Derived data is optional; native reconstruction remains authoritative.
        }
    }

    private Map<ExactInteger, StoredChunk> bodies(FrameState frame, ChunkPos pos) throws IOException {
        var bottom = key(frame, pos, window.bottomSection() - 1);
        var top = key(frame, pos, window.topSection() + 1);
        return columns.readBodies(frame.space(), bottom.x(), bottom.z(), bottom.y(), top.y());
    }

    private java.util.Optional<StoredChunk> page(FrameState frame, ChunkPos pos, int sectionY,
            Map<ExactInteger, StoredChunk> bodies) throws IOException {
        var owned = bodies.get(key(frame, pos, sectionY).y());
        if (owned != null) return java.util.Optional.of(owned);
        // A nonauthoritative halo can complete only one of the two light-only rows. Missing
        // body pages remain explicitly ungenerated; probing their halo keys cannot make FULL.
        if (sectionY >= window.bottomSection() && sectionY < window.topSection()) return java.util.Optional.empty();
        var halo = store.peek(key(frame, pos, sectionY));
        if (halo.isPresent() && NbtPayload.decode(halo.orElseThrow().payload()).getBoolean("body"))
            throw new IOException("Version2 body has no authoritative column root");
        return halo;
    }

    private boolean externalAuthorityNearby(FrameState frame, ChunkPos pos) throws IOException {
        var visibleTop = frame.originYBlocks().add(ExactInteger.of(window.bottomY() + window.height()));
        for (int z = pos.z - 1; z <= pos.z + 1; z++) for (int x = pos.x - 1; x <= pos.x + 1; x++) {
            if (x == pos.x && z == pos.z) continue; // The caller already proved this column has no root.
            if (x < -PhysicalChunkPosition.LIMIT || x >= PhysicalChunkPosition.LIMIT || z < -PhysicalChunkPosition.LIMIT || z >= PhysicalChunkPosition.LIMIT) continue;
            var neighbor = new ChunkPos(x, z); var column = key(frame, neighbor, 0).column();
            if (columns.readColumnMetadata(frame.space(), column.x(), column.z()).isEmpty()) continue;
            // A pristine source-chart light import has not seen a saved neighboring edit.
            // Baseline-only publications keep this revision zero; edited/unknown input does not.
            if (!columns.revisions(frame.space(), column.x(), column.z()).geometry().equals(new UUID(0, 0))) return true;
            for (int y : new int[]{window.bottomSection() - 2, window.bottomSection() - 1, window.topSection(), window.topSection() + 1})
                if (columns.readBody(key(frame, neighbor, y)).isPresent()) return true;
            for (var cutoff : columns.highestAll(frame.space(), column.x(), column.z()))
                if (cutoff != null && cutoff.compareTo(visibleTop) > 0) return true;
        }
        return false;
    }

    private void requireBoundary(NbtCompound header) throws IOException {
        if (!header.contains(CanonicalSkyBoundary.TAG, NbtElement.COMPOUND_TYPE)) throw new IOException("A FULL body cannot publish without its prepared upper geometry");
        var boundary = header.getCompound(CanonicalSkyBoundary.TAG);
        if (boundary.getInt("Y") != window.topSection() || !boundary.contains("block_states", NbtElement.COMPOUND_TYPE))
            throw new IOException("Prepared upper geometry does not match the native window");
        if (boundary.contains(CanonicalSkyBoundary.LOWER_BLOCKS)
                && (!boundary.contains(CanonicalSkyBoundary.LOWER_Y, NbtElement.INT_TYPE)
                || boundary.getInt(CanonicalSkyBoundary.LOWER_Y) != window.bottomSection() - 1
                || !boundary.contains(CanonicalSkyBoundary.LOWER_BLOCKS, NbtElement.COMPOUND_TYPE)))
            throw new IOException("Prepared lower geometry does not match the native window");
    }

    /** Each excluded row is selected by exact identity; a missing lower palette requires preparation. */
    private NbtCompound boundary(FrameState frame, ChunkPos pos, NbtCompound header, Map<Integer, NbtCompound> pages) throws IOException {
        var upper = boundaryBlocks(frame, pos, header, pages, window.topSection(), false);
        var lower = boundaryBlocks(frame, pos, header, pages, window.bottomSection() - 1, true);
        if (upper == null || lower == null) return null;
        return CanonicalSkyBoundary.encode(window.topSection(), upper, window.bottomSection() - 1, lower);
    }

    private NbtCompound boundaryBlocks(FrameState frame, ChunkPos pos, NbtCompound header,
            Map<Integer, NbtCompound> pages, int sectionY, boolean lower) throws IOException {
        // inspect/prepare already selected these immutable owners in their single body batch.
        // A light-only halo remains nonauthoritative and cannot replace the saved geometry.
        var owned = pages.get(sectionY);
        if (owned != null && owned.getBoolean("body")) return bodyGeometry(owned).getCompound("block_states").copy();
        if (!header.contains(CanonicalSkyBoundary.TAG, NbtElement.COMPOUND_TYPE)) return null;
        var boundary = header.getCompound(CanonicalSkyBoundary.TAG);
        String ownerField = lower ? CanonicalSkyBoundary.LOWER_OWNER : CanonicalSkyBoundary.OWNER;
        String blocksField = lower ? CanonicalSkyBoundary.LOWER_BLOCKS : "block_states";
        if (!boundary.contains(ownerField, NbtElement.BYTE_ARRAY_TYPE)
                || !boundary.contains(blocksField, NbtElement.COMPOUND_TYPE)) return null;
        GameplayPosition owner;
        try { owner = GameplayAddressPersistence.decode(coordinates, boundary.getByteArray(ownerField)); }
        catch (RuntimeException invalid) { throw new IOException("Invalid exact boundary owner", invalid); }
        var expected = key(frame, pos, sectionY);
        if (!owner.space().equals(expected.space()) || owner.x().fraction().signum() != 0 || owner.y().fraction().signum() != 0 || owner.z().fraction().signum() != 0)
            throw new IOException("Invalid exact boundary identity");
        if (!owner.x().absoluteBlock().equals(expected.x()) || !owner.y().absoluteBlock().equals(expected.y()) || !owner.z().absoluteBlock().equals(expected.z())) return null;
        requireBoundary(header);
        return boundary.getCompound(blocksField).copy();
    }

    private final class SummaryGeometry implements BlockView {
        private final Map<Integer, PalettedContainer<BlockState>> sections = new HashMap<>();
        SummaryGeometry(FrameState frame, ChunkPos pos, Map<Integer, NbtCompound> bodies, NbtCompound header) throws IOException {
            for (var body : bodies.entrySet()) add(body.getKey(), body.getValue());
            if (!sections.containsKey(window.topSection())) {
                var above = bodyGeometry(frame, pos, window.topSection());
                var blocks = above.isPresent() ? above.orElseThrow().getCompound("block_states") : header.getCompound(CanonicalSkyBoundary.TAG).getCompound("block_states");
                sections.put(window.topSection(), decodeBlocks(blocks));
            }
        }
        void add(int sectionY, NbtCompound body) throws IOException { sections.put(sectionY, decodeBlocks(body.getCompound("section").getCompound("block_states"))); }
        byte[] summary(int sectionY) {
            var states = sections.get(sectionY);
            if (states == null) throw new IllegalStateException("A missing section cannot authorize SKY");
            boolean[] empty = {true};
            states.count((state, count) -> { if (count > 0 && (!state.isAir() || !state.getFluidState().isEmpty())) empty[0] = false; });
            return NativeSkySectionSummary.summarize(this, 0, sectionY * 16, 0, empty[0]);
        }
        @Override public int getBottomY() { return (window.bottomSection() - 1) * 16; }
        @Override public int getHeight() { return window.height() + 32; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            var states = sections.get(Math.floorDiv(pos.getY(), 16));
            if (states == null) throw new IllegalStateException("Unknown boundary geometry cannot become AIR");
            // Native ChunkSkyLight calculates with Chunk-local X/Z and the chunk's wrapped palette view.
            return states.get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }

    private static PalettedContainer<BlockState> decodeBlocks(NbtCompound blocks) throws IOException {
        return CanonicalSkyBoundary.BLOCKS.parse(NbtOps.INSTANCE, blocks).result().orElseThrow(() -> new IOException("Invalid authoritative block palette"));
    }

    private LogicalSectionKey key(FrameState frame, ChunkPos pos, int y) {
        return LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, y, pos.z);
    }

    private LogicalSectionKey scratchKey(FrameState frame, ChunkPos pos) {
        var k = key(frame, pos, 0);
        return new LogicalSectionKey(new SpaceId(frame.space().value() + "/canonical_proto"), k.x(), k.y(), k.z());
    }

    private static NbtCompound emptyPage(NbtCompound header) {
        var page = haloPage(header); page.putBoolean("body", true); return page;
    }

    private static NbtCompound haloPage(NbtCompound header) {
        var page = new NbtCompound(); page.putBoolean("body", false); page.put("metadata", header.copy()); return page;
    }

    private static NbtCompound requireBody(Map<Integer, NbtCompound> pages, int y) throws IOException {
        var page = pages.get(y);
        if (page == null || !page.getBoolean("body")) throw new IOException("Section is not ready: " + y);
        return page;
    }

    private Map<Integer, NbtCompound> metadata(Map<Integer, NbtCompound> pages) {
        var result = new HashMap<Integer, NbtCompound>();
        pages.forEach((y, page) -> {
            if (y >= window.bottomSection() && y < window.topSection() && page.getBoolean("body"))
                result.put(y, page.getCompound("metadata").copy());
        });
        return result;
    }
}
