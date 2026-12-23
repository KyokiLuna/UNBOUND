package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One {@link LiveFrame} per UNBOUND dimension directory. Opening a dimension runs crash recovery first. */
public final class FrameRegistry {
    private static final Map<Path, LiveFrame> FRAMES = new ConcurrentHashMap<>();

    private FrameRegistry() { }

    public static synchronized LiveFrame forDimension(Path dimensionDir, SpaceId space) throws IOException {
        Path key = dimensionDir.toAbsolutePath().normalize();
        LiveFrame existing = FRAMES.get(key);
        if (existing != null) {
            if (!existing.space().equals(space))
                throw new IOException("Directory " + key + " already belongs to " + existing.space() + ", requested " + space);
            return existing;
        }
        LiveFrame frame = LiveFrame.open(key, space);
        RebaseRecovery.recover(frame);
        FRAMES.put(key, frame);
        return frame;
    }

    public static LiveFrame existing(Path dimensionDir) { return existingCanonical(dimensionDir.toAbsolutePath().normalize()); }

    static LiveFrame existingCanonical(Path normalizedAbsolutePath) { return FRAMES.get(normalizedAbsolutePath); }

    /** Forget all in-memory frames (server stop, or a simulated restart in tests). The next open re-reads disk and runs recovery. */
    public static synchronized void reset() { FRAMES.clear(); }
}
