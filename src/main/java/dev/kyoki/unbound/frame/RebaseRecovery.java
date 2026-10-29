package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Startup half of crash recovery, run when a dimension's frame is first opened (before any chunk is read).
 *
 * <p>The frame file is replaced atomically, so it is always exactly the old frame or exactly the new one; there is no in-between to repair.
 * What recovery does is (1) drop half-written temp files and (2) check the journal is consistent with the frame file. The world-level half
 * (putting players back, restoring forced chunks) needs live worlds and runs from {@link RebaseEngine#recoverWorld}.
 */
public final class RebaseRecovery {
    private RebaseRecovery() { }

    public static void recover(Path dimensionDir, SpaceId space) throws IOException {
        if (!Files.isDirectory(dimensionDir)) return;
        try (DirectoryStream<Path> tmp = Files.newDirectoryStream(dimensionDir, "*.tmp")) {
            for (Path t : tmp) { Files.deleteIfExists(t); Unbound.LOGGER.warn("UNBOUND recovery: removed stray {}", t.getFileName()); }
        }
        Optional<RebaseJournal> journal = RebaseJournal.read(dimensionDir);
        if (journal.isEmpty()) return;
        FrameState onDisk = LiveFrame.load(dimensionDir, space);
        RebaseJournal j = journal.get();
        if (!onDisk.equals(j.from()) && !onDisk.equals(j.to())) {
            throw new IOException("Rebase journal " + j.id() + " matches neither the old nor the new frame; refusing to open " + space);
        }
        Unbound.LOGGER.warn("UNBOUND recovery: rebase {} was interrupted; the world is on the {} frame", j.id(), onDisk.equals(j.to()) ? "NEW" : "OLD");
    }

    /** True if the journal's rebase had passed the commit point when the process stopped. */
    public static boolean committed(RebaseJournal j, FrameState onDisk) { return onDisk.equals(j.to()) && !j.to().equals(j.from()); }
}
