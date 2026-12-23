package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The persisted, authoritative frame of one dimension directory ({@code unbound-frame.json}). Zero when the file is absent. */
public final class LiveFrame {
    public static final String FILE = "unbound-frame.json";

    private final Path dir;
    private final SpaceId space;
    private volatile FrameState state;

    private LiveFrame(Path dir, SpaceId space, FrameState state) { this.dir = dir; this.space = space; this.state = state; }

    static LiveFrame open(Path dimensionDir, SpaceId space) throws IOException {
        return new LiveFrame(dimensionDir, space, load(dimensionDir, space));
    }

    static FrameState load(Path dimensionDir, SpaceId space) throws IOException {
        Path file = dimensionDir.resolve(FILE);
        if (!Files.exists(file)) return FrameState.zero(space);
        FrameState s = FrameState.fromJson(AtomicFiles.read(file), dimensionDir);
        if (!s.space().equals(space)) throw new IOException("Frame file belongs to " + s.space() + ", not " + space);
        return s;
    }

    public Path dir() { return dir; }
    public SpaceId space() { return space; }
    public FrameState state() { return state; }

    /** Durably replace the frame. After this returns, a crash recovers to {@code next}; before it returns, to the old frame. */
    public synchronized void commit(FrameState next) throws IOException {
        if (!space.equals(next.space()))
            throw new IOException("Cannot commit a frame for " + next.space() + " in " + space);
        AtomicFiles.write(dir.resolve(FILE), next.toJson(dir));
        this.state = next;
    }

    /** Re-read from disk (used after a simulated or real restart). */
    public synchronized void reload() throws IOException {
        this.state = load(dir, space);
    }
}
