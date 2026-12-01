package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Exact ordered SKY blockers for one dimension's canonical section owners.
 *
 * <p>Each leaf entry contains a section's 256 highest blocking-interface offsets. Zero means none;
 * 1..16 identify the interface above a lower voxel in that section. Internal child masks locate the
 * greatest section for each column without visiting empty Y ranges. The B+tree's bounded fanout is a
 * disk-page size, not a coordinate, entry-count or tree-depth limit. All tree walks are iterative.
 * Immutable records use a fresh allocation epoch and an exact ordinal packed into adjacent pager
 * cells; random revision tokens never become random physical region addresses.
 *
 * <p>Section bodies, native headers and normalized structure catalogs are immutable records selected
 * by the same column root. Copy-on-write records become durable before that root is published, so a
 * crash exposes an old or new complete column. Geometry and source-interface revisions remain stable
 * across tick/light-only resaves. The caller supplies exact normalized geometry bytes, not a digest
 * that could silently substitute for a different palette.
 */
public final class CanonicalSkyRoofIndex {
    private static final int FANOUT = 16, NODE_MAGIC = 0x55535235, ROOT_MAGIC = 0x5553524A, BODY_MAGIC = 0x55535242, META_MAGIC = 0x5553524D;
    private static final SpaceId NODES = new SpaceId("unbound:sky_roof_nodes");
    private static final SpaceId BODIES = new SpaceId("unbound:sky_roof_bodies"), METADATA = new SpaceId("unbound:sky_roof_metadata");
    private static final UUID INITIAL = new UUID(0, 0);
    private final SectionStore store;
    private final PagedValueStore coordinates;
    private final UUID allocationEpoch = UUID.randomUUID();
    private ExactInteger nextOrdinal;
    private final Map<Column, Root> pending = new LinkedHashMap<>();
    private final HashSet<LogicalSectionKey> retired = new HashSet<>(), created = new HashSet<>();
    private BatchJournal journal;

    /** Owns private nodes for one exact column and only membership introduced by this batch. */
    private static final class BatchJournal {
        private final Column column;
        private final HashSet<LogicalSectionKey> retired = new HashSet<>(), created = new HashSet<>();
        private final Map<RecordId, Node> nodes = new HashMap<>();
        private ExactInteger nextNode = ExactInteger.ONE;

        BatchJournal(Column column) { this.column = column; }

        void requireColumn(Column actual) throws IOException {
            if (!column.equals(actual)) throw new IOException("Staged SKY node belongs to another column batch");
        }

        RecordId stage(UUID epoch, Node node) {
            // Durable locators reject negative ordinals. These private references therefore
            // cannot alias an existing record, even if an allocation epoch collides.
            var id = new RecordId(RecordKind.NODE, epoch, nextNode.negate());
            nextNode = nextNode.add(ExactInteger.ONE);
            nodes.put(id, node);
            return id;
        }
    }

    public record Revisions(UUID body, UUID sky, UUID geometry) { }
    public record ColumnMetadata(byte[] header, byte[] structures) {
        public ColumnMetadata { header = header.clone(); structures = structures.clone(); }
        @Override public byte[] header() { return header.clone(); }
        @Override public byte[] structures() { return structures.clone(); }
    }
    public record BodyUpdate(LogicalSectionKey section, byte[] body, byte[] geometryIdentity, byte[] summary) {
        public BodyUpdate { java.util.Objects.requireNonNull(section); body = body.clone(); geometryIdentity = geometryIdentity.clone(); summary = summary.clone(); }
        @Override public byte[] body() { return body.clone(); }
        @Override public byte[] geometryIdentity() { return geometryIdentity.clone(); }
        @Override public byte[] summary() { return summary.clone(); }
    }

    private record Column(SpaceId space, ExactInteger x, ExactInteger z) { }
    private enum RecordKind {
        NODE(NODES), BODY(BODIES), COLUMN(METADATA);
        final SpaceId family;
        RecordKind(SpaceId family) { this.family = family; }
    }
    private record RecordId(RecordKind kind, UUID epoch, ExactInteger ordinal) { }
    private record Root(RecordId tree, RecordId metadata, Revisions revisions) { }
    private static final Root EMPTY = new Root(null, null, new Revisions(INITIAL, INITIAL, INITIAL));
    private record Entry(ExactInteger y, byte[] descriptor, byte[] offsets, RecordId body) { }
    private record Body(byte[] geometry, StoredChunk stored) { }
    private record Child(ExactInteger max, byte[] descriptor, RecordId id, long[] mask) { }
    private record Node(byte[] owner, List<Entry> entries, List<Child> children, long[] mask) {
        boolean leaf() { return children == null; }
        ExactInteger max() { return leaf() ? entries.get(entries.size() - 1).y() : children.get(children.size() - 1).max(); }
        byte[] maxDescriptor() { return leaf() ? entries.get(entries.size() - 1).descriptor() : children.get(children.size() - 1).descriptor(); }
    }
    private record Step(Node node, int child) { }
    private record Candidate(Child child, ExactInteger lowerExclusive) { }

    public CanonicalSkyRoofIndex(SectionStore store, PagedValueStore coordinates) {
        this(store, coordinates, ExactInteger.ZERO);
    }

    /** Package-private allocator seam exercises continuation locators beyond primitive counters. */
    CanonicalSkyRoofIndex(SectionStore store, PagedValueStore coordinates, ExactInteger firstOrdinal) {
        this.store = java.util.Objects.requireNonNull(store);
        this.coordinates = java.util.Objects.requireNonNull(coordinates);
        if (firstOrdinal.signum() < 0) throw new IllegalArgumentException("Negative immutable record ordinal");
        this.nextOrdinal = firstOrdinal;
    }

    /** Replaces one summary while preserving its body; all-zero removes only the old roof candidates. */
    public synchronized void replace(LogicalSectionKey section, byte[] interfaceOffsets) throws IOException {
        if (journal != null) throw new IllegalStateException("Summary replacement cannot reenter an active batch");
        mutate(section, interfaceOffsets, null, null, false, false);
    }

    public synchronized void replaceBody(LogicalSectionKey section, byte[] body, byte[] geometryIdentity, byte[] interfaceOffsets) throws IOException {
        replaceColumn(section.space(), section.x(), section.z(), List.of(new BodyUpdate(section, body, geometryIdentity, interfaceOffsets)), null);
    }

    /** One native column write stages all its sections and metadata as one observable replacement. */
    public synchronized void replaceColumn(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ,
            List<BodyUpdate> updates, ColumnMetadata metadata) throws IOException {
        replaceColumn(space, chunkX, chunkZ, updates, metadata, Set.of());
    }

    /**
     * Publishes independently proven generator baselines without invalidating their existing semantic witnesses.
     * The caller must compare the complete incoming geometry and native SKY summary with the captured producer
     * baseline. Proofs name exact logical section Ys and apply only while that section has no owned body.
     * An already authoritative roof-only summary still changes the SKY revision when its offsets change.
     */
    public synchronized void replaceColumn(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ,
            List<BodyUpdate> updates, ColumnMetadata metadata, Set<ExactInteger> provenBaselineNewSections) throws IOException {
        if (journal != null) throw new IllegalStateException("Column replacement cannot reenter an active batch");
        var baselines = Set.copyOf(provenBaselineNewSections);
        var column = new Column(space, chunkX, chunkZ);
        for (BodyUpdate update : updates) if (!column.equals(column(update.section()))) throw new IllegalArgumentException("Batch body belongs to another column");
        boolean wasPending = pending.containsKey(column); Root previous = root(column);
        BatchJournal batch = new BatchJournal(column); journal = batch;
        try {
            store.withPlaneReads(() -> {
                if (freshSorted(previous, updates)) buildFresh(column, previous, updates, baselines);
                else for (BodyUpdate update : updates) mutate(update.section(), update.summary(), update.body(), update.geometryIdentity(), true,
                            baselines.contains(update.section().y()));
                if (metadata != null) replaceMetadata(column, metadata.header(), metadata.structures());
                persistNodes(column, root(column), batch);
            });
        } catch (IOException | RuntimeException failure) {
            if (wasPending) pending.put(column, previous); else pending.remove(column);
            rollback(batch, failure); throw failure;
        } finally { journal = null; }
    }

    private static boolean freshSorted(Root previous, List<BodyUpdate> updates) {
        if (previous.tree() != null || updates.isEmpty()) return false;
        ExactInteger last = null;
        for (BodyUpdate update : updates) {
            ExactInteger y = update.section().y();
            if (last != null && last.compareTo(y) >= 0) return false;
            last = y;
        }
        return true;
    }

    /** An absent tree has no previous paths to retain; assemble its complete ordered owners once. */
    private void buildFresh(Column column, Root previous, List<BodyUpdate> updates, Set<ExactInteger> baselines) throws IOException {
        var entries = new ArrayList<Entry>(updates.size());
        boolean skyChanged = false, geometryChanged = false;
        for (BodyUpdate update : updates) {
            var section = update.section(); byte[] summary = update.summary();
            validateSummary(summary);
            // Bodies retain the supplied order and ordinary collision checks. A malformed later
            // update still rolls these new records back together with the unpublished tree.
            RecordId body = writeBody(section, update.body(), update.geometryIdentity());
            entries.add(new Entry(section.y(), descriptor(section.space(), ExactInteger.ZERO, section.y(), ExactInteger.ZERO), summary, body));
            if (!baselines.contains(section.y())) {
                geometryChanged = true;
                skyChanged |= !empty(summary);
            }
        }
        byte[] owner = descriptor(column.space(), column.x(), ExactInteger.ZERO, column.z());
        var level = new ArrayList<Child>();
        for (int first = 0; first < entries.size();) {
            int end = first + Math.min(FANOUT, entries.size() - first);
            level.add(write(leaf(owner, entries.subList(first, end)))); first = end;
        }
        while (level.size() > 1) {
            var parents = new ArrayList<Child>();
            for (int first = 0; first < level.size();) {
                int end = first + Math.min(FANOUT, level.size() - first);
                parents.add(write(branch(owner, level.subList(first, end)))); first = end;
            }
            level = parents;
        }
        pending.put(column, new Root(level.get(0).id(), previous.metadata(), new Revisions(UUID.randomUUID(),
                skyChanged ? UUID.randomUUID() : previous.revisions().sky(),
                geometryChanged ? UUID.randomUUID() : previous.revisions().geometry())));
    }

    public synchronized Optional<StoredChunk> readBody(LogicalSectionKey section) throws IOException {
        Entry entry = entry(section);
        return entry == null || entry.body() == null ? Optional.empty() : Optional.of(body(section, entry.body()).stored());
    }

    /**
     * Authoritative bodies in one exact half-open section interval, selected from one column root.
     * Visits stored tree pages only; zero-summary AIR bodies remain present and roof-only entries do not.
     * The owner monitor keeps the selected immutable records alive until the complete batch is read.
     */
    public synchronized Map<ExactInteger, StoredChunk> readBodies(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ,
            ExactInteger minSectionInclusive, ExactInteger maxSectionExclusive) throws IOException {
        int order = minSectionInclusive.compareTo(maxSectionExclusive);
        if (order > 0) throw new IllegalArgumentException("Reversed body section interval");
        if (order == 0) return Map.of();
        var column = new Column(space, chunkX, chunkZ);
        var result = new LinkedHashMap<ExactInteger, StoredChunk>();
        store.withPlaneReads(() -> collectBodies(column, minSectionInclusive, maxSectionExclusive, result));
        return java.util.Collections.unmodifiableMap(result);
    }

    private void collectBodies(Column column, ExactInteger minSectionInclusive, ExactInteger maxSectionExclusive,
            Map<ExactInteger, StoredChunk> result) throws IOException {
        RecordId selected = root(column).tree();
        if (selected == null) return;
        var visited = new HashSet<RecordId>();
        Node first = read(selected, column, visited);
        if (first.max().compareTo(minSectionInclusive) < 0) return;
        var search = new ArrayDeque<Node>(); search.push(first);
        while (!search.isEmpty()) {
            Node node = search.pop();
            if (node.leaf()) {
                for (Entry entry : node.entries()) {
                    if (entry.y().compareTo(minSectionInclusive) < 0) continue;
                    if (entry.y().compareTo(maxSectionExclusive) >= 0) break;
                    if (entry.body() != null) {
                        var section = new LogicalSectionKey(column.space(), column.x(), entry.y(), column.z());
                        result.put(entry.y(), body(section, entry.body()).stored());
                    }
                }
            } else {
                // Reverse pushes preserve ascending Y iteration without enumerating any missing owners.
                for (int i = node.children().size() - 1; i >= 0; i--) {
                    Child child = node.children().get(i);
                    if (child.max().compareTo(minSectionInclusive) < 0
                            || i > 0 && node.children().get(i - 1).max().add(ExactInteger.ONE).compareTo(maxSectionExclusive) >= 0) continue;
                    search.push(read(child, column, visited));
                }
            }
        }
    }

    /** Missing owners remain unknown; a known all-AIR body has a present all-zero summary. */
    public synchronized Optional<byte[]> readSummary(LogicalSectionKey section) throws IOException {
        Entry entry = entry(section);
        return entry == null ? Optional.empty() : Optional.of(entry.offsets().clone());
    }

    public synchronized Optional<ColumnMetadata> readColumnMetadata(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ) throws IOException {
        var column = new Column(space, chunkX, chunkZ); Root root = root(column);
        return root.metadata() == null ? Optional.empty() : Optional.of(metadata(column, root.metadata()));
    }

    public synchronized void replaceColumnMetadata(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ, byte[] header, byte[] structures) throws IOException {
        if (journal != null) throw new IllegalStateException("Metadata replacement cannot reenter an active batch");
        replaceMetadata(new Column(space, chunkX, chunkZ), header, structures);
    }

    private void replaceMetadata(Column column, byte[] header, byte[] structures) throws IOException {
        if (journal != null) journal.requireColumn(column);
        Root previous = root(column);
        if (previous.metadata() != null) {
            var old = metadata(column, previous.metadata());
            if (Arrays.equals(header, old.header()) && Arrays.equals(structures, old.structures())) return;
        }
        RecordId id = unused(METADATA); var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(META_MAGIC); field(out, descriptor(column.space(), column.x(), ExactInteger.ZERO, column.z())); field(out, header); field(out, structures);
        }
        save(recordKey(METADATA, id), bytes.toByteArray());
        pending.put(column, new Root(previous.tree(), id, new Revisions(UUID.randomUUID(), previous.revisions().sky(), previous.revisions().geometry())));
        if (previous.metadata() != null) retire(recordKey(METADATA, previous.metadata()));
    }

    public synchronized Revisions revisions(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ) throws IOException {
        return root(new Column(space, chunkX, chunkZ)).revisions();
    }

    private void mutate(LogicalSectionKey section, byte[] interfaceOffsets, byte[] payload, byte[] geometry,
            boolean replaceBody, boolean provenBaselineNewBody) throws IOException {
        validateSummary(interfaceOffsets);
        var column = column(section);
        if (journal != null) journal.requireColumn(column);
        Root previous = root(column); RecordId root = previous.tree();
        var path = new ArrayDeque<Step>();
        var visited = new HashSet<RecordId>();
        Node leaf;
        if (root == null) leaf = leaf(descriptor(column.space(), column.x(), ExactInteger.ZERO, column.z()), List.of());
        else {
            Node node = read(root, column, visited);
            while (!node.leaf()) {
                int at = locate(node.children(), section.y());
                path.push(new Step(node, at));
                node = read(node.children().get(at), column, visited);
            }
            leaf = node;
        }
        var entries = new ArrayList<>(leaf.entries());
        int at = 0;
        while (at < entries.size() && entries.get(at).y().compareTo(section.y()) < 0) at++;
        boolean found = at < entries.size() && entries.get(at).y().equals(section.y());
        Entry old = found ? entries.get(at) : null;
        boolean empty = empty(interfaceOffsets);
        RecordId body = old == null ? null : old.body();
        boolean skyChanged = old == null ? !empty : !Arrays.equals(old.offsets(), interfaceOffsets);
        boolean geometryChanged = false, bodyChanged = false;
        if (replaceBody) {
            Body saved = body == null ? null : body(section, body);
            geometryChanged = saved == null || !Arrays.equals(saved.geometry(), geometry);
            bodyChanged = saved == null || geometryChanged || !Arrays.equals(saved.stored().payload(), payload);
            if (saved == null && provenBaselineNewBody) {
                geometryChanged = false;
                if (old == null) skyChanged = false;
            }
            if (bodyChanged) body = writeBody(section, payload, geometry);
        }
        if (!skyChanged && !bodyChanged) return;
        if (found) entries.remove(at);
        if (!empty || body != null) entries.add(at, new Entry(section.y(), descriptor(section.space(), ExactInteger.ZERO, section.y(), ExactInteger.ZERO), interfaceOffsets.clone(), body));
        List<Child> replacements = writeSplit(leaf(leaf.owner(), entries));
        while (!path.isEmpty()) {
            Step step = path.pop();
            var children = new ArrayList<>(step.node().children());
            children.remove(step.child()); children.addAll(step.child(), replacements);
            replacements = writeSplit(branch(step.node().owner(), children));
        }
        RecordId next = replacements.isEmpty() ? null : replacements.size() == 1 ? replacements.get(0).id()
                : write(branch(leaf.owner(), replacements)).id();
        // Collapse single-child roots without rewriting or imposing an integer tree height.
        var collapsed = new HashSet<RecordId>();
        while (next != null) {
            if (!collapsed.add(next)) throw new IOException("SKY tree contains a root cycle");
            Node node = read(next, column, new HashSet<>());
            if (node.leaf() || node.children().size() != 1) break;
            visited.add(next);
            next = node.children().get(0).id();
        }
        pending.put(column, new Root(next, previous.metadata(), new Revisions(UUID.randomUUID(), skyChanged ? UUID.randomUUID() : previous.revisions().sky(),
                geometryChanged ? UUID.randomUUID() : previous.revisions().geometry())));
        for (RecordId id : visited) retireNode(id);
        if (bodyChanged && old != null && old.body() != null) retire(recordKey(BODIES, old.body()));
    }

    public synchronized Optional<ExactInteger> highest(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ, int localX, int localZ) throws IOException {
        if (localX < 0 || localX >= 16 || localZ < 0 || localZ >= 16) throw new IllegalArgumentException("Local block column is outside its chunk");
        return Optional.ofNullable(highestAll(space, chunkX, chunkZ)[localX + localZ * 16]);
    }

    /** Null cells have no recorded blocker; a caller still supplies its known generated SKY policy. */
    public synchronized ExactInteger[] highestAll(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ) throws IOException {
        var column = new Column(space, chunkX, chunkZ);
        RecordId root = root(column).tree();
        var result = new ExactInteger[256];
        if (root == null) return result;
        var cache = new HashMap<RecordId, Node>();
        Node first = read(root, column, new HashSet<>()); cache.put(root, first);
        for (int cell = 0; cell < 256; cell++) {
            if (!set(first.mask(), cell)) continue;
            Node node = first;
            var visited = new HashSet<RecordId>(); visited.add(root);
            while (!node.leaf()) {
                Child selected = null;
                for (int i = node.children().size() - 1; i >= 0; i--)
                    if (set(node.children().get(i).mask(), cell)) { selected = node.children().get(i); break; }
                if (selected == null) throw new IOException("SKY tree mask has no contributing child");
                if (!visited.add(selected.id())) throw new IOException("SKY tree contains a cycle");
                node = cache.get(selected.id());
                if (node == null) { node = read(selected.id(), column, new HashSet<>()); cache.put(selected.id(), node); }
                verifyChild(selected, node);
            }
            for (int i = node.entries().size() - 1; i >= 0; i--) {
                Entry entry = node.entries().get(i); int offset = entry.offsets()[cell];
                if (offset != 0) { result[cell] = entry.y().shiftLeft(4).add(ExactInteger.of(offset)); break; }
            }
            if (result[cell] == null) throw new IOException("SKY leaf mask has no contributing interface");
        }
        return result;
    }

    /**
     * Highest interfaces owned by the exact half-open section interval. Internal masks and ordered
     * child fences skip excluded subtrees; neither the Y distance nor intervening section count is
     * enumerated. An interface at a section's upper boundary still belongs to its lower voxel.
     */
    public synchronized ExactInteger[] highestAll(SpaceId space, ExactInteger chunkX, ExactInteger chunkZ,
            ExactInteger minSectionInclusive, ExactInteger maxSectionExclusive) throws IOException {
        int order = minSectionInclusive.compareTo(maxSectionExclusive);
        if (order > 0) throw new IllegalArgumentException("Reversed SKY section interval");
        var result = new ExactInteger[256];
        if (order == 0) return result;
        var column = new Column(space, chunkX, chunkZ); RecordId root = root(column).tree();
        if (root == null) return result;
        Node first = read(root, column, new HashSet<>());
        if (first.max().compareTo(minSectionInclusive) < 0) return result;
        var cache = new HashMap<RecordId, Node>(); cache.put(root, first);
        var firstChild = new Child(first.max(), first.maxDescriptor(), root, first.mask());
        for (int cell = 0; cell < 256; cell++) {
            if (!set(first.mask(), cell)) continue;
            var search = new ArrayDeque<Candidate>(); search.push(new Candidate(firstChild, null));
            var visited = new HashSet<RecordId>();
            find: while (!search.isEmpty()) {
                Candidate candidate = search.pop(); Child child = candidate.child();
                if (!set(child.mask(), cell) || child.max().compareTo(minSectionInclusive) < 0
                        || candidate.lowerExclusive() != null && candidate.lowerExclusive().add(ExactInteger.ONE).compareTo(maxSectionExclusive) >= 0) continue;
                if (!visited.add(child.id())) throw new IOException("SKY range tree contains a cycle or repeated child");
                Node node = cache.get(child.id());
                if (node == null) { node = read(child.id(), column, new HashSet<>()); cache.put(child.id(), node); }
                verifyChild(child, node);
                if (node.leaf()) {
                    for (int i = node.entries().size() - 1; i >= 0; i--) {
                        Entry entry = node.entries().get(i);
                        if (entry.y().compareTo(maxSectionExclusive) >= 0) continue;
                        if (entry.y().compareTo(minSectionInclusive) < 0) break;
                        int offset = entry.offsets()[cell];
                        if (offset != 0) { result[cell] = entry.y().shiftLeft(4).add(ExactInteger.of(offset)); break find; }
                    }
                } else {
                    // Ascending push order makes the greatest eligible section run first.
                    for (int i = 0; i < node.children().size(); i++) search.push(new Candidate(node.children().get(i),
                            i == 0 ? candidate.lowerExclusive() : node.children().get(i - 1).max()));
                }
            }
        }
        return result;
    }

    /** Complete all immutable node/coordinate writes before publishing any new root. */
    public synchronized void flush() throws IOException {
        if (journal != null) throw new IllegalStateException("Cannot flush an active column batch");
        store.flush();
        for (var entry : pending.entrySet()) {
            var bytes = new ByteArrayOutputStream(); Root root = entry.getValue();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(ROOT_MAGIC); nullableReference(out, root.tree()); nullableReference(out, root.metadata());
                uuid(out, root.revisions().body()); uuid(out, root.revisions().sky()); uuid(out, root.revisions().geometry());
            }
            store.store(head(entry.getKey()), bytes.toByteArray());
        }
        store.flush(); pending.clear(); created.clear();
        // Old roots remain recoverable until their replacements are durable. Afterwards only the
        // rewritten paths are unreachable; shared children remain owned by the new tree.
        for (LogicalSectionKey key : retired) store.erase(key);
        retired.clear();
    }

    private Root root(Column column) throws IOException {
        if (pending.containsKey(column)) return pending.get(column);
        var value = store.peek(head(column)); if (value.isEmpty()) return EMPTY;
        try (var input = new DataInputStream(new ByteArrayInputStream(value.orElseThrow().payload()))) {
            if (input.readInt() != ROOT_MAGIC) throw new IOException("Invalid SKY root");
            RecordId tree = nullableReference(input, RecordKind.NODE), metadata = nullableReference(input, RecordKind.COLUMN);
            var root = new Root(tree, metadata, new Revisions(uuid(input), uuid(input), uuid(input))); end(input); return root;
        }
    }

    private Entry entry(LogicalSectionKey section) throws IOException {
        var column = column(section); RecordId id = root(column).tree();
        if (id == null) return null;
        var visited = new HashSet<RecordId>(); Node node = read(id, column, visited);
        while (!node.leaf()) node = read(node.children().get(locate(node.children(), section.y())), column, visited);
        for (Entry entry : node.entries()) if (entry.y().equals(section.y())) return entry;
        return null;
    }

    private Body body(LogicalSectionKey section, RecordId id) throws IOException {
        var saved = store.peek(recordKey(BODIES, id)).orElseThrow(() -> new IOException("Published section body is missing"));
        try (var input = new DataInputStream(new ByteArrayInputStream(saved.payload()))) {
            if (input.readInt() != BODY_MAGIC) throw new IOException("Invalid immutable section body");
            var identity = position(field(input));
            if (!identity.space().equals(section.space()) || !identity.x().absoluteBlock().equals(section.x())
                    || !identity.y().absoluteBlock().equals(section.y()) || !identity.z().absoluteBlock().equals(section.z()))
                throw new IOException("Immutable body belongs to another logical section");
            byte[] geometry = bytes(input);
            return new Body(geometry, new StoredChunk(input.readAllBytes(), saved.worldgenVersion()));
        }
    }

    private ColumnMetadata metadata(Column column, RecordId id) throws IOException {
        var saved = store.peek(recordKey(METADATA, id)).orElseThrow(() -> new IOException("Published column metadata is missing"));
        try (var input = new DataInputStream(new ByteArrayInputStream(saved.payload()))) {
            if (input.readInt() != META_MAGIC) throw new IOException("Invalid immutable column metadata");
            verifyOwner(column, position(field(input)));
            var metadata = new ColumnMetadata(bytes(input), bytes(input)); end(input); return metadata;
        }
    }

    private static void verifyOwner(Column column, GameplayPosition identity) throws IOException {
        if (!identity.space().equals(column.space()) || !identity.x().absoluteBlock().equals(column.x())
                || !identity.y().absoluteBlock().equals(ExactInteger.ZERO) || !identity.z().absoluteBlock().equals(column.z()))
            throw new IOException("SKY record belongs to another logical column");
    }

    private RecordId unused(SpaceId family) throws IOException {
        RecordKind kind = kind(family);
        while (true) {
            var id = new RecordId(kind, allocationEpoch, nextOrdinal);
            nextOrdinal = nextOrdinal.add(ExactInteger.ONE);
            if (store.peek(recordKey(family, id)).isEmpty()) return id;
        }
    }

    private RecordId writeBody(LogicalSectionKey section, byte[] payload, byte[] geometry) throws IOException {
        RecordId id = unused(BODIES); var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(BODY_MAGIC); field(out, descriptor(section.space(), section.x(), section.y(), section.z())); field(out, geometry); out.write(payload);
        }
        save(recordKey(BODIES, id), bytes.toByteArray());
        return id;
    }

    private void save(LogicalSectionKey key, byte[] payload) throws IOException {
        // These unique body, node and metadata records are unreachable from the durable
        // head. The first store.flush() makes them durable before the head can change.
        store.storeUnpublished(key, payload);
        if (created.add(key) && journal != null) journal.created.add(key);
    }

    private void retire(LogicalSectionKey key) {
        if (retired.add(key) && journal != null) journal.retired.add(key);
    }

    private void retireNode(RecordId id) throws IOException {
        if (id.ordinal().signum() < 0) {
            if (journal == null || !journal.nodes.containsKey(id)) throw new IOException("Missing private SKY node");
            return;
        }
        retire(nodeKey(id));
    }

    private void rollback(BatchJournal batch, Exception failure) {
        retired.removeAll(batch.retired);
        for (LogicalSectionKey key : batch.created) {
            try { store.erase(key); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            catch (UncheckedIOException cleanup) { failure.addSuppressed(cleanup.getCause()); }
        }
        created.removeAll(batch.created);
    }

    private List<Child> writeSplit(Node node) throws IOException {
        int size = node.leaf() ? node.entries().size() : node.children().size();
        if (size == 0) return List.of();
        if (size <= FANOUT) return List.of(write(node));
        int middle = size / 2;
        return node.leaf()
                ? List.of(write(leaf(node.owner(), node.entries().subList(0, middle))), write(leaf(node.owner(), node.entries().subList(middle, size))))
                : List.of(write(branch(node.owner(), node.children().subList(0, middle))), write(branch(node.owner(), node.children().subList(middle, size))));
    }

    private Child write(Node node) throws IOException {
        RecordId id;
        if (journal == null) { id = unused(NODES); persistNode(id, node); }
        else id = journal.stage(allocationEpoch, node);
        return new Child(node.max(), node.maxDescriptor(), id, node.mask());
    }

    private void persistNode(RecordId id, Node node) throws IOException {
        if (id.ordinal().signum() < 0) throw new IOException("Private SKY node cannot be persisted");
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(NODE_MAGIC); field(out, node.owner()); out.writeBoolean(node.leaf());
            out.writeByte(node.leaf() ? node.entries().size() : node.children().size());
            for (long mask : node.mask()) out.writeLong(mask);
            if (node.leaf()) for (Entry entry : node.entries()) { field(out, entry.descriptor()); out.write(entry.offsets()); nullableReference(out, entry.body()); }
            else for (Child child : node.children()) { field(out, child.descriptor()); reference(out, child.id()); for (long mask : child.mask()) out.writeLong(mask); }
        }
        save(nodeKey(id), bytes.toByteArray());
    }

    private record PersistStep(RecordId id, boolean finish) { }

    /** Only the final reachable arena nodes are encoded, in child-before-parent order. */
    private void persistNodes(Column column, Root root, BatchJournal batch) throws IOException {
        batch.requireColumn(column);
        if (root.tree() == null || root.tree().ordinal().signum() >= 0) return;
        var work = new ArrayDeque<PersistStep>();
        var visited = new HashSet<RecordId>();
        var persisted = new HashMap<RecordId, RecordId>();
        work.push(new PersistStep(root.tree(), false));
        while (!work.isEmpty()) {
            PersistStep step = work.pop();
            Node node = batch.nodes.get(step.id());
            if (node == null) throw new IOException("Missing private SKY node");
            if (step.finish()) {
                if (!node.leaf()) {
                    var children = new ArrayList<Child>(node.children().size());
                    for (Child child : node.children()) {
                        RecordId id = child.id().ordinal().signum() < 0 ? persisted.get(child.id()) : child.id();
                        if (id == null) throw new IOException("Private SKY child has not been persisted");
                        children.add(new Child(child.max(), child.descriptor(), id, child.mask()));
                    }
                    node = branch(node.owner(), children);
                }
                // Only reachable nodes acquire real locators. Every real locator still
                // performs the ordinary exact collision probe before any record write.
                RecordId id = unused(NODES);
                persistNode(id, node);
                persisted.put(step.id(), id);
                continue;
            }
            if (!visited.add(step.id())) throw new IOException("SKY staged tree contains a cycle or shared node");
            work.push(new PersistStep(step.id(), true));
            if (!node.leaf()) for (int at = node.children().size() - 1; at >= 0; at--) {
                Child child = node.children().get(at);
                if (child.id().ordinal().signum() >= 0) continue; // Unchanged durable subtree.
                Node staged = batch.nodes.get(child.id());
                if (staged == null) throw new IOException("Missing private SKY child");
                verifyChild(child, staged);
                work.push(new PersistStep(child.id(), false));
            }
        }
        RecordId tree = persisted.get(root.tree());
        if (tree == null) throw new IOException("Private SKY root has not been persisted");
        // A failure above leaves the old complete root recoverable by the batch rollback.
        pending.put(column, new Root(tree, root.metadata(), root.revisions()));
    }

    private Node read(Child child, Column column, HashSet<RecordId> visited) throws IOException {
        Node node = read(child.id(), column, visited); verifyChild(child, node); return node;
    }

    private static void verifyChild(Child child, Node node) throws IOException {
        if (!child.max().equals(node.max()) || !Arrays.equals(child.mask(), node.mask())) throw new IOException("SKY child summary does not match its node");
    }

    private Node read(RecordId id, Column column, HashSet<RecordId> visited) throws IOException {
        if (!visited.add(id)) throw new IOException("SKY tree contains a cycle");
        if (journal != null) {
            Node staged = journal.nodes.get(id);
            // Private builders inherit this captured column's newly encoded or verified durable owner.
            if (staged != null) { journal.requireColumn(column); return staged; }
        }
        if (id.ordinal().signum() < 0) throw new IOException("Missing private SKY node");
        var saved = store.peek(nodeKey(id)).orElseThrow(() -> new IOException("Published SKY node is missing"));
        try (var input = new DataInputStream(new ByteArrayInputStream(saved.payload()))) {
            if (input.readInt() != NODE_MAGIC) throw new IOException("Invalid SKY node");
            byte[] owner = field(input); var identity = position(owner);
            verifyOwner(column, identity);
            boolean leaf = input.readBoolean(); int size = input.readUnsignedByte();
            if (size == 0 || size > FANOUT) throw new IOException("Invalid SKY node page size");
            long[] expectedMask = mask(input); Node node;
            ExactInteger previous = null;
            var entries = new ArrayList<Entry>(); var children = new ArrayList<Child>();
            for (int i = 0; i < size; i++) {
                byte[] descriptor = field(input); var key = position(descriptor);
                if (!key.space().equals(column.space()) || key.x().absoluteBlock().signum() != 0 || key.z().absoluteBlock().signum() != 0)
                    throw new IOException("Invalid SKY section identity");
                ExactInteger y = key.y().absoluteBlock();
                if (previous != null && previous.compareTo(y) >= 0) throw new IOException("SKY node keys are not ordered");
                previous = y;
                if (leaf) {
                    byte[] offsets = input.readNBytes(256);
                    if (offsets.length != 256) throw new IOException("Invalid SKY leaf summary");
                    for (byte offset : offsets) if (offset < 0 || offset > 16) throw new IOException("Invalid SKY interface offset");
                    RecordId body = nullableReference(input, RecordKind.BODY);
                    if (empty(offsets) && body == null) throw new IOException("Empty SKY leaf has no authoritative body");
                    entries.add(new Entry(y, descriptor, offsets, body));
                } else children.add(new Child(y, descriptor, reference(input, RecordKind.NODE), mask(input)));
            }
            node = leaf ? leaf(owner, entries) : branch(owner, children);
            if (!Arrays.equals(expectedMask, node.mask())) throw new IOException("SKY node mask differs from its entries");
            end(input); return node;
        }
    }

    private GameplayPosition position(byte[] descriptor) throws IOException {
        try {
            GameplayPosition value = GameplayAddressPersistence.decode(coordinates, descriptor);
            if (value.x().fraction().signum() != 0 || value.y().fraction().signum() != 0 || value.z().fraction().signum() != 0) throw new IOException("SKY identity contains fractions");
            return value;
        } catch (IllegalArgumentException invalid) { throw new IOException("Invalid SKY identity", invalid); }
    }

    private byte[] descriptor(SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) throws IOException {
        return GameplayAddressPersistence.encode(coordinates, GameplayPosition.blocks(space, x, y, z));
    }
    private static Node leaf(byte[] owner, List<Entry> entries) {
        long[] mask = new long[4];
        for (Entry entry : entries) for (int i = 0; i < 256; i++) if (entry.offsets()[i] != 0) mask[i / 64] |= 1L << (i % 64);
        return new Node(owner, List.copyOf(entries), null, mask);
    }
    private static Node branch(byte[] owner, List<Child> children) {
        long[] mask = new long[4]; for (Child child : children) for (int i = 0; i < 4; i++) mask[i] |= child.mask()[i];
        return new Node(owner, null, List.copyOf(children), mask);
    }
    private static int locate(List<Child> children, ExactInteger y) {
        int at = 0; while (at + 1 < children.size() && children.get(at).max().compareTo(y) < 0) at++; return at;
    }
    private static boolean empty(byte[] offsets) { for (byte offset : offsets) if (offset != 0) return false; return true; }
    private static void validateSummary(byte[] offsets) {
        if (offsets.length != 256) throw new IllegalArgumentException("A section summary has 256 block columns");
        for (byte offset : offsets) if (offset < 0 || offset > 16) throw new IllegalArgumentException("Invalid bounded section interface");
    }
    private static boolean set(long[] mask, int cell) { return (mask[cell / 64] & 1L << (cell % 64)) != 0; }
    private static LogicalSectionKey head(Column column) {
        return new LogicalSectionKey(new SpaceId("unbound:sky_roof_heads/" + column.space().value().replace(':', '/')), column.x(), ExactInteger.ZERO, column.z());
    }
    private static LogicalSectionKey nodeKey(RecordId id) { return recordKey(NODES, id); }
    private static LogicalSectionKey recordKey(SpaceId family, RecordId id) {
        if (!id.kind().family.equals(family) || id.ordinal().signum() < 0) throw new IllegalArgumentException("Wrong typed record locator");
        var cell = id.ordinal().floorDivRem(32);
        // Consecutive immutable records fill ordinary 32x32 region cells instead of creating one
        // random region file per record. An epoch never reuses an orphan's cell after reopening.
        return new LogicalSectionKey(new SpaceId(family.value() + "/" + id.epoch()), cell[0], ExactInteger.ZERO, cell[1]);
    }
    private static RecordKind kind(SpaceId family) {
        for (RecordKind kind : RecordKind.values()) if (kind.family.equals(family)) return kind;
        throw new IllegalArgumentException("Unknown immutable record family");
    }
    private static Column column(LogicalSectionKey section) { return new Column(section.space(), section.x(), section.z()); }
    private static void field(DataOutputStream out, byte[] bytes) throws IOException { out.writeInt(bytes.length); out.write(bytes); }
    private static byte[] field(DataInputStream in) throws IOException {
        int count = in.readInt(); if (count < 0 || count > GameplayAddressPersistence.INLINE_BYTES) throw new IOException("Invalid SKY inline descriptor");
        byte[] bytes = in.readNBytes(count); if (bytes.length != count) throw new IOException("Truncated SKY descriptor"); return bytes;
    }
    private static byte[] bytes(DataInputStream in) throws IOException {
        int count = in.readInt(); if (count < 0 || count > in.available()) throw new IOException("Invalid bounded native payload field");
        byte[] bytes = in.readNBytes(count); if (bytes.length != count) throw new IOException("Truncated native payload field"); return bytes;
    }
    private static long[] mask(DataInputStream in) throws IOException { return new long[]{in.readLong(), in.readLong(), in.readLong(), in.readLong()}; }
    private static void uuid(DataOutputStream out, UUID id) throws IOException { out.writeLong(id.getMostSignificantBits()); out.writeLong(id.getLeastSignificantBits()); }
    private static UUID uuid(DataInputStream in) throws IOException { return new UUID(in.readLong(), in.readLong()); }
    private void reference(DataOutputStream out, RecordId id) throws IOException {
        if (id.ordinal().signum() < 0) throw new IOException("Private SKY reference cannot be serialized");
        out.writeByte(id.kind().ordinal()); uuid(out, id.epoch());
        field(out, descriptor(id.kind().family, id.ordinal(), ExactInteger.ZERO, ExactInteger.ZERO));
    }
    private RecordId reference(DataInputStream input, RecordKind expected) throws IOException {
        if (input.readUnsignedByte() != expected.ordinal()) throw new IOException("Wrong immutable record locator type");
        UUID epoch = uuid(input); var ordinal = position(field(input));
        if (!ordinal.space().equals(expected.family) || ordinal.x().absoluteBlock().signum() < 0
                || ordinal.y().absoluteBlock().signum() != 0 || ordinal.z().absoluteBlock().signum() != 0)
            throw new IOException("Invalid exact immutable record ordinal");
        return new RecordId(expected, epoch, ordinal.x().absoluteBlock());
    }
    private void nullableReference(DataOutputStream out, RecordId id) throws IOException { out.writeBoolean(id != null); if (id != null) reference(out, id); }
    private RecordId nullableReference(DataInputStream input, RecordKind expected) throws IOException { return input.readBoolean() ? reference(input, expected) : null; }
    private static void end(DataInputStream in) throws IOException { if (in.read() != -1) throw new IOException("Trailing SKY metadata"); }
}
