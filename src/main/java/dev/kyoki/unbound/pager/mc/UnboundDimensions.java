package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.Optional;

/** Which vanilla storage directories belong to UNBOUND dimensions. */
public final class UnboundDimensions {
    /** Namespace of dimensions the pager owns. A datapack dimension {@code unbound:overworld} lives at {@code dimensions/unbound/overworld}. */
    public static final String NAMESPACE = "unbound";

    private UnboundDimensions() { }

    /**
     * {@code <world>/dimensions/unbound/<path...>/<region|entities|poi>} -> space {@code unbound:<path...>}.
     * Anything else (vanilla dimensions, other mods' dimensions) is not ours and stays on vanilla region files.
     */
    public static Optional<SpaceId> spaceOf(Path storageDirectory) {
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
