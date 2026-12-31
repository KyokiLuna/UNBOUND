package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.RebaseJournal;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.worldgen.NetherExtensions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.util.Identifier;

/** Which vanilla storage directories belong to UNBOUND dimensions. */
public final class UnboundDimensions {
    /** Legacy namespace recognized even without a generator. A datapack dimension {@code unbound:overworld} lives at {@code dimensions/unbound/overworld}. */
    public static final String NAMESPACE = "unbound";

    static final String OWNER = "unbound-storage-owner";
    record Generation(Density density, NetherExtensions extensions) { }
    enum Density {
        NONE(""), LOGICAL("density_v1 logical\n"), PACKAGED_V11("density_v1 packaged_v11\n");
        final String record;
        Density(String record) { this.record = record; }
    }
    private record Route(SpaceId id, boolean logical, String policy) {
        String owner() { return id.value() + "\n" + policy; }
    }
    private static final Map<Path, Route> ROUTES = new HashMap<>();
    /** Only populated for paths that coincide with another possible world's storage. */
    private static final Map<Path, Path> STORAGE_CHILDREN = new HashMap<>();

    private UnboundDimensions() { }

    @FunctionalInterface
    interface Setup { void run() throws IOException; }

    static boolean fresh(Path directory, Identifier id) throws IOException {
        return fresh(directory, id, null);
    }

    static boolean fresh(Path directory, Identifier id, PrimaryCreation creation) throws IOException {
        DimensionDirectory.storageParents(directory.toAbsolutePath().normalize(), id.toString());
        if (creation != null) return creation.fresh(directory, id.toString());
        return DimensionDirectory.available(directory, id.toString(), false);
    }

    /** The live key owns storage. A terrain generator can deliberately share a sampling salt with another world. */
    static synchronized Density bind(Path directory, Identifier id, boolean logical, String policy,
            boolean samplesDensity, Setup setup) throws IOException {
        return bind(directory, id, logical, policy, samplesDensity, false, setup).density();
    }

    static synchronized Generation bind(Path directory, Identifier id, boolean logical, String policy,
            boolean samplesDensity, boolean nether, Setup setup) throws IOException {
        return bind(directory, id, logical, policy, samplesDensity, nether, java.util.function.Function.identity(), setup);
    }

    static synchronized <T> T bind(Path directory, Identifier id, boolean logical, String policy,
            boolean samplesDensity, boolean nether, java.util.function.Function<Generation, T> resolve,
            Setup setup) throws IOException {
        return bind(directory, id, logical, policy, samplesDensity, nether, null, resolve, setup);
    }

    static synchronized <T> T bind(Path directory, Identifier id, boolean logical, String policy,
            boolean samplesDensity, boolean nether, PrimaryCreation creation,
            java.util.function.Function<Generation, T> resolve, Setup setup) throws IOException {
        Path dir = directory.toAbsolutePath().normalize();
        for (String part : (id.getNamespace() + "/" + id.getPath()).split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals(".."))
                throw new IllegalStateException("Ambiguous dimension directory for " + id);
        }
        Path child = STORAGE_CHILDREN.get(dir);
        if (child != null) throw new IOException("Storage for " + id + " overlaps the dimension at " + child);
        var storageParents = DimensionDirectory.storageParents(dir, id.toString());
        if (logical) DimensionDirectory.requireLocalStorage(dir);
        for (Path parent : storageParents) {
            if (ROUTES.containsKey(parent) || FrameRegistry.existing(parent) != null
                    || !Files.notExists(parent.resolve(OWNER)) || !Files.notExists(parent.resolve(OWNER + ".tmp")))
                throw new IOException("Dimension " + id + " overlaps storage at " + parent);
        }
        Path marker = dir.resolve(OWNER);
        String stored = Files.notExists(marker) ? null : AtomicFiles.read(marker);
        boolean recorded = stored != null;
        // Old owners keep their exact recipe set. Only the complete current intent can resume
        // a fresh enrollment, including after interruption between ownership and layout.
        var extensions = NetherExtensions.LEGACY;
        if (samplesDensity && nether) {
            if (!recorded) extensions = NetherExtensions.SUPPORT;
            else for (var revision : NetherExtensions.values()) {
                if (stored.equals(id + "\n" + policy + revision.ownerRecord() + Density.LOGICAL.record)) {
                    extensions = revision;
                    break;
                }
            }
            policy += extensions.ownerRecord();
        }
        Density density = Density.NONE;
        if (samplesDensity) {
            // Content version 11 alone cannot identify which runtime built the router.
            // Only a confirmed copy can request the former packaged sampler.
            if (recorded && stored.equals(id + "\n" + policy + Density.PACKAGED_V11.record)) {
                density = Density.PACKAGED_V11;
            } else {
                if ((recorded && stored.equals(id + "\n" + policy)) || (!recorded && hasLogicalData(dir)))
                    throw new IllegalStateException("Missing terrain density provenance for " + id + " at " + dir
                            + ". Verify the creating build and recover on a copy before opening.");
                density = Density.LOGICAL;
            }
        }
        var route = new Route(new SpaceId(id.toString()), logical, policy + density.record);
        var prior = ROUTES.get(dir);
        var live = FrameRegistry.existing(dir);
        if ((prior != null && !prior.equals(route)) || (live != null && (!logical || !live.space().equals(route.id()))))
            throw new IllegalStateException("Conflicting owner for " + dir + " when opening " + id);

        // An old substring match may have routed this save under a different ID.
        // Never silently hide those edits. Fresh ambiguous paths need a durable owner on reopen.
        boolean ambiguous = logical && !legacySpace(dir.resolve("region")).equals(Optional.of(route.id()));
        String owner = route.owner();
        if (!recorded && !Files.notExists(dir.resolve(OWNER + ".tmp")))
            throw new IllegalStateException("Incomplete storage owner for " + id + " at " + dir
                    + ". Preserve the temporary record for recovery on a copy.");
        if (recorded) {
            if (!logical || !stored.equals(owner))
                throw new IllegalStateException("Storage owner does not match " + id + " at " + dir);
        } else if ((!logical || ambiguous) && hasLogicalData(dir)) {
            throw new IllegalStateException("Cannot establish ownership of existing UNBOUND data for " + id
                    + " at " + dir + ". Recover on a copy before opening this dimension.");
        }
        // Resolve the saved revision before claiming a fresh directory. An incompatible
        // generator must leave neither a new owner marker nor a live storage route.
        T selected = resolve.apply(new Generation(density, extensions));
        // Publish the versioned intent first. A crash before the layout is ready
        // can only resume under the same generator, dimension type and biome policy.
        if (!route.policy().isEmpty() && !recorded) {
            if (!fresh(dir, id, creation)) throw new IOException("Cannot enroll a nonempty native dimension at " + dir);
            AtomicFiles.write(marker, owner);
        }
        setup.run();
        if (ambiguous && !recorded && route.policy().isEmpty()) AtomicFiles.write(marker, owner);
        ROUTES.put(dir, route);
        for (Path parent : storageParents) STORAGE_CHILDREN.putIfAbsent(parent, dir);
        return selected;
    }

    private static boolean hasLogicalData(Path dir) {
        return !Files.notExists(dir.resolve(CoordinateIdentityStorage.MARKER))
                || !Files.notExists(dir.resolve(SectionStorageFormat.MARKER))
                || !Files.notExists(dir.resolve("unbound-pager")) || !Files.notExists(dir.resolve(SectionStorageFormat.DIRECTORY))
                || !Files.notExists(dir.resolve(SectionStorageFormat.SLAB_DIRECTORY))
                || !Files.notExists(dir.resolve(LiveFrame.FILE)) || !Files.notExists(dir.resolve(RebaseJournal.FILE));
    }

    static synchronized void reset() {
        ROUTES.clear();
        STORAGE_CHILDREN.clear();
    }

    public static synchronized Optional<SpaceId> spaceOf(Path storageDirectory) throws IOException {
        // A parent step after a link can reach a different directory than lexical normalization.
        // The route, frame and payload must all use the same location.
        boolean inDimensions = false;
        for (Path part : storageDirectory) {
            if (part.toString().equals("dimensions")) inDimensions = true;
            if (inDimensions && part.toString().equals(".."))
                throw new IOException("Ambiguous dimension storage path " + storageDirectory);
        }
        Path dir = storageDirectory.toAbsolutePath().normalize().getParent();
        var route = ROUTES.get(dir);
        if (route != null) {
            // New stores can open well after bootstrap. Never trust a stale enrollment.
            DimensionDirectory.storageParents(dir, route.id().value());
            if (route.logical()) DimensionDirectory.requireLocalStorage(dir);
            if (!route.policy().isEmpty() && !AtomicFiles.read(dir.resolve(OWNER)).equals(route.owner()))
                throw new IOException("Storage owner changed after opening " + dir);
            return route.logical() ? Optional.of(route.id()) : Optional.empty();
        }
        if (dir != null && (!Files.notExists(dir.resolve(OWNER)) || !Files.notExists(dir.resolve(OWNER + ".tmp"))))
            throw new IOException("Storage at " + dir + " requires its registered dimension key before opening");
        var legacy = legacySpace(storageDirectory.normalize());
        if (legacy.isPresent()) {
            DimensionDirectory.storageParents(dir, legacy.get().value());
            DimensionDirectory.requireLocalStorage(dir);
        }
        return legacy;
    }

    /** Detached legacy stores can be opened outside ServerWorld construction. */
    private static Optional<SpaceId> legacySpace(Path storageDirectory) {
        int n = storageDirectory.getNameCount();
        for (int i = 0; i + 2 < n - 1; i++) {
            if (storageDirectory.getName(i).toString().equals("dimensions") && storageDirectory.getName(i + 1).toString().equals(NAMESPACE)) {
                var path = new StringBuilder();
                for (int j = i + 2; j < n - 1; j++) { // last component is region/entities/poi
                    if (path.length() > 0) path.append('/');
                    path.append(storageDirectory.getName(j));
                }
                if (path.length() == 0) return Optional.empty();
                try { return Optional.of(new SpaceId(NAMESPACE + ":" + path)); } catch (IllegalArgumentException e) { return Optional.empty(); }
            }
        }
        return Optional.empty();
    }
}
