package dev.kyoki.unbound.spatial;


import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** A bounded journal of known safe spots. All distance arithmetic stays exact in spatial. */
public final class RecallLocationIndex {
    public static final int CAPACITY=32;
    private final List<GameplayPosition> locations=new ArrayList<>();
    public boolean add(GameplayPosition position) {
        for (var old : locations) if (LogicalProximity.withinInclusive(old, position, 4)) return false;
        locations.add(position);
        if(locations.size()>CAPACITY)locations.remove(0);
        return true;
    }
    public List<GameplayPosition> locations() { return List.copyOf(locations); }
    public Optional<GameplayPosition> nearest(GameplayPosition from) {
        GameplayPosition nearest=null;
        GameplayPosition latestInSpace = null;
        Distance distance = null;
        var point = SparseDecimalDistance.Point.of(from);
        for(GameplayPosition candidate:locations) {
            if(!candidate.space().equals(from.space()))continue;
            latestInSpace = candidate;
            // A shared chart cancels each named term. Across charts, use recency if
            // there is no safe spot whose distance can be ranked in the current chart.
            if (!candidate.x().sector().sharesChart(from.x().sector())
                    || !candidate.y().sector().sharesChart(from.y().sector())
                    || !candidate.z().sector().sharesChart(from.z().sector())) continue;
            var d = new Distance(candidate, from, point);
            if(distance==null || d.compareTo(distance)<0){nearest=candidate;distance=d;}
        }
        if(nearest==null)nearest=latestInSpace;
        if(nearest==null && !locations.isEmpty())nearest=locations.get(locations.size()-1);
        return Optional.ofNullable(nearest);
    }
    private static final class Distance {
        private static final int UNKNOWN = 2;
        private static final Comparator<LogicalAxis> HORIZONTAL = Comparator.comparing(LogicalAxis::sector)
                .thenComparingInt(LogicalAxis::block).thenComparing(LogicalAxis::fraction);
        private static final Comparator<LogicalVerticalAxis> VERTICAL = Comparator.comparing(LogicalVerticalAxis::sector)
                .thenComparingInt(LogicalVerticalAxis::block).thenComparing(LogicalVerticalAxis::fraction);

        private final GameplayPosition candidate, from;
        private final SparseDecimalDistance sparse;
        private ExactDecimal ordinary;

        Distance(GameplayPosition candidate, GameplayPosition from, SparseDecimalDistance.Point point) {
            this.candidate = candidate;
            this.from = from;
            sparse = point == null ? null : point.squaredDistanceTo(SparseDecimalDistance.Point.of(candidate));
        }

        int compareTo(Distance other) {
            if (sparse != null && other.sparse != null) return sparse.compareTo(other.sparse);
            int dominance = dominance(other.candidate);
            if (dominance != 0) return dominance;
            return ordinary().compareTo(other.ordinary());
        }

        // A strict improvement on one axis suffices when none of the other axes is farther away.
        private int dominance(GameplayPosition other) {
            int x = axisDistance(candidate.x(), other.x(), from.x(), HORIZONTAL);
            int y = axisDistance(candidate.y(), other.y(), from.y(), VERTICAL);
            int z = axisDistance(candidate.z(), other.z(), from.z(), HORIZONTAL);
            if (x == UNKNOWN || y == UNKNOWN || z == UNKNOWN) return 0;
            int smallest = Math.min(x, Math.min(y, z)), largest = Math.max(x, Math.max(y, z));
            if (smallest < 0 && largest <= 0) return -1;
            if (largest > 0 && smallest >= 0) return 1;
            return 0;
        }

        private static <T> int axisDistance(T left, T right, T query, Comparator<T> order) {
            int leftSide = Integer.signum(order.compare(left, query));
            int rightSide = Integer.signum(order.compare(right, query));
            if (leftSide == rightSide) return leftSide * Integer.signum(order.compare(left, right));
            if (leftSide == 0) return -1;
            if (rightSide == 0) return 1;
            return UNKNOWN;
        }

        private ExactDecimal ordinary() {
            if (ordinary == null) {
                ExactDecimal dx = ExactDecimal.of(candidate.x().absoluteBlock().subtract(from.x().absoluteBlock()))
                        .add(candidate.x().fraction()).subtract(from.x().fraction());
                ExactDecimal dy = ExactDecimal.of(candidate.y().absoluteBlock().subtract(from.y().absoluteBlock()))
                        .add(candidate.y().fraction()).subtract(from.y().fraction());
                ExactDecimal dz = ExactDecimal.of(candidate.z().absoluteBlock().subtract(from.z().absoluteBlock()))
                        .add(candidate.z().fraction()).subtract(from.z().fraction());
                ordinary = dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
            }
            return ordinary;
        }
    }
}
