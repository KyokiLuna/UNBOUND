package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.LinkOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Startup half of crash recovery, run when a dimension's frame is first opened (before any chunk is read).
 *
 * <p>The frame file is replaced atomically, so it is always exactly the old frame or exactly the new one; there is no in-between to repair.
 * Validate the frame and both journal endpoints before removing our own abandoned writes. The world-level half
 * (putting players back, restoring forced chunks) needs live worlds and runs from {@link RebaseEngine#recoverWorld}.
 */
public final class RebaseRecovery {
    private RebaseRecovery() { }

    public static void recover(Path dimensionDir, SpaceId space) throws IOException {
        recover(LiveFrame.open(dimensionDir, space));
    }

    static void recover(LiveFrame frame) throws IOException {
        Path dir = frame.dir();
        if (!Files.isDirectory(dir)) return;
        var journal = RebaseJournal.read(dir);
        if (journal.isPresent()) {
            var j = journal.get();
            if (!frame.space().equals(j.from().space()) || !frame.space().equals(j.to().space()))
                throw new IOException("Rebase journal " + j.id() + " crosses dimension ownership in " + dir);
            if (!frame.state().equals(j.from()) && !frame.state().equals(j.to()))
                throw new IOException("Rebase journal " + j.id() + " matches neither frame for " + frame.space());
            Unbound.LOGGER.warn("UNBOUND recovery: rebase {} was interrupted; the world is on the {} frame",
                    j.id(), committed(j, frame.state()) ? "NEW" : "OLD");
        }
        // Other mods can own temporary files in the same directory. Never sweep by suffix.
        for (String name : List.of(LiveFrame.FILE, RebaseJournal.FILE, PlayerReturns.FILE)) {
            Path temp = dir.resolve(name + ".tmp");
            if (Files.notExists(temp, LinkOption.NOFOLLOW_LINKS)) continue;
            if (!Files.isRegularFile(temp, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Unexpected recovery entry at " + temp);
            Files.deleteIfExists(temp);
        }
    }

    /** True if the journal's rebase had passed the commit point when the process stopped. */
    public static boolean committed(RebaseJournal j, FrameState onDisk) { return onDisk.equals(j.to()) && !j.to().equals(j.from()); }
}
