package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.PlayerReturns;
import dev.kyoki.unbound.frame.RebaseJournal;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** DimensionType.getSaveDirectory maps slash-separated IDs into a shared directory tree. */
final class DimensionDirectory {
    private DimensionDirectory() { }

    private static final Set<String> STORAGE = Set.of("region", "entities", "poi", "data",
            "unbound-pager", SectionStorageFormat.DIRECTORY, SectionStorageFormat.SLAB_DIRECTORY,
            "unbound-frame-values", "unbound-return-values", "unbound-gateway-links",
            UnboundDimensions.OWNER, CoordinateIdentityStorage.MARKER, SectionStorageFormat.MARKER,
            LiveFrame.FILE, RebaseJournal.FILE, PlayerReturns.FILE);

    private static boolean storage(String name) {
        return STORAGE.contains(name) || (name.endsWith(".tmp") && STORAGE.contains(name.substring(0, name.length() - 4)));
    }

    static void requireLocal(Path path) throws IOException {
        if (Files.isSymbolicLink(path))
            throw new IOException("Linked dimension storage " + path + " requires explicit recovery");
    }

    /** Check at bind and store open, before identity setup or frame recovery can touch another save. */
    static void requireLocalStorage(Path directory) throws IOException {
        requireLocal(directory);
        for (String name : STORAGE) {
            requireLocal(directory.resolve(name));
            requireLocal(directory.resolve(name + ".tmp"));
        }
    }

    /** A component such as "region" only conflicts when another world owns its parent. */
    static List<Path> storageParents(Path directory, String id) throws IOException {
        Path suffix = directory.getFileSystem().getPath("dimensions", id.replace(':', '/'));
        if (!directory.endsWith(suffix)) return List.of(); // Vanilla primary directories use special paths.
        var parents = new ArrayList<Path>();
        Path current = directory;
        for (int index = suffix.getNameCount() - 1; index >= 0; index--) {
            requireLocal(current);
            // The first three components identify the top-level dimension.
            if (index >= 3 && storage(current.getFileName().toString())) parents.add(current.getParent());
            current = current.getParent();
        }
        return parents;
    }

    /** Before publishing intent and again before identity. Unregistered callers require an empty directory. */
    static boolean available(Path directory, String id, boolean identitySetup) throws IOException {
        var root = directory.toAbsolutePath().normalize();
        if (Files.notExists(root, NOFOLLOW_LINKS)) return true;
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return false;
        try (var entries = Files.newDirectoryStream(root)) {
            for (var entry : entries) {
                String name = entry.getFileName().toString();
                if (identitySetup && Files.isRegularFile(entry, NOFOLLOW_LINKS)
                        && (name.equals(CoordinateIdentityStorage.MARKER + ".tmp")
                            || id != null && name.equals(UnboundDimensions.OWNER))) continue;
                // Only an exact validated owner may finish interrupted primary identity setup.
                if (identitySetup && "minecraft:overworld".equals(id)
                        && PrimaryCreation.setupEntry(entry, true, true)) continue;
                if (id == null || storage(name) || !root.endsWith("dimensions/" + id.replace(':', '/'))
                        || !containsOnlyChildren(root, entry, id)) return false;
            }
        }
        return true;
    }

    /** Every branch must reach an owner with the full expected key. Never walk a child's payloads or links. */
    private static boolean containsOnlyChildren(Path root, Path entry, String id) throws IOException {
        class Children extends SimpleFileVisitor<Path> {
            Path lastOwner;
            boolean rejected;

            private FileVisitResult reject() {
                rejected = true;
                return FileVisitResult.TERMINATE;
            }

            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path marker = dir.resolve(UnboundDimensions.OWNER);
                if (Files.notExists(marker, NOFOLLOW_LINKS)) return FileVisitResult.CONTINUE;
                if (!Files.isRegularFile(marker, NOFOLLOW_LINKS)
                        || !Files.notExists(dir.resolve(UnboundDimensions.OWNER + ".tmp"), NOFOLLOW_LINKS)) return reject();
                String relative = root.relativize(dir).toString().replace(dir.getFileSystem().getSeparator(), "/");
                String expected = id + "/" + relative;
                try { new SpaceId(expected); }
                catch (IllegalArgumentException invalid) { return reject(); }
                String saved = AtomicFiles.read(marker);
                if (!saved.startsWith(expected + "\n")
                        || !(saved.endsWith("\n" + UnboundDimensions.Density.LOGICAL.record)
                            || saved.endsWith("\n" + UnboundDimensions.Density.PACKAGED_V11.record))) return reject();
                lastOwner = dir;
                return FileVisitResult.SKIP_SUBTREE;
            }

            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) { return reject(); }

            @Override public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                if (failure != null) throw failure;
                // An empty, unmarked directory is not evidence of a registered descendant.
                return lastOwner != null && lastOwner.startsWith(dir) ? FileVisitResult.CONTINUE : reject();
            }
        }
        var children = new Children();
        Files.walkFileTree(entry, children);
        return !children.rejected && children.lastOwner != null;
    }
}
