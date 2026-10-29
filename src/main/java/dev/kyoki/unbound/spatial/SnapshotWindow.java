package dev.kyoki.unbound.spatial;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Explicit, bounded participating columns. This describes ownership, not a world freeze. */
public final class SnapshotWindow {
    public static final int MAX_COLUMNS = 4096;
    private final SimulationOrigin frame;
    private final List<PhysicalChunkPosition> columns;
    private final Set<LogicalChunkKey> logicalColumns;

    public SnapshotWindow(SimulationOrigin frame, Collection<PhysicalChunkPosition> columns) {
        this.frame = Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(columns, "columns");
        if (columns.isEmpty() || columns.size() > MAX_COLUMNS) {
            throw new IllegalArgumentException("Snapshot requires a nonempty bounded column set");
        }
        var unique = new HashSet<PhysicalChunkPosition>();
        for (var column : columns) {
            if (!unique.add(Objects.requireNonNull(column, "column"))) {
                throw new IllegalArgumentException("Duplicate snapshot column");
            }
        }
        this.columns = unique.stream().sorted(Comparator.comparingInt(PhysicalChunkPosition::x)
                .thenComparingInt(PhysicalChunkPosition::z)).toList();
        var logical = new HashSet<LogicalChunkKey>();
        for (var column : this.columns) logical.add(frame.chunkKey(column));
        this.logicalColumns = Set.copyOf(logical);
    }

    public SimulationOrigin frame() { return frame; }
    public List<PhysicalChunkPosition> columns() { return columns; }
    public Set<LogicalChunkKey> logicalColumns() { return logicalColumns; }
    public boolean contains(PhysicalChunkPosition column) { return logicalColumns.contains(frame.chunkKey(column)); }
    public boolean contains(LogicalChunkKey column) { return logicalColumns.contains(column); }
    public boolean contains(LogicalPosition position) { return contains(logicalChunk(position)); }

    public static LogicalChunkKey logicalChunk(LogicalPosition position) {
        Objects.requireNonNull(position, "position");
        return LogicalChunkKey.containing(new LogicalBlockKey(position.space(), position.x().absoluteBlock(),
                0, position.z().absoluteBlock()));
    }
}
