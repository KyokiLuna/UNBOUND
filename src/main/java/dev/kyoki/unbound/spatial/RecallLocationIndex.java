package dev.kyoki.unbound.spatial;


import java.util.ArrayList;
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
        ExactDecimal distance=null;
        for(GameplayPosition candidate:locations) {
            if(!candidate.space().equals(from.space()))continue;
            latestInSpace = candidate;
            // A shared chart cancels each named term. Across charts, use recency if
            // there is no safe spot whose distance can be ranked in the current chart.
            if (!candidate.x().sector().sharesChart(from.x().sector())
                    || !candidate.y().sector().sharesChart(from.y().sector())
                    || !candidate.z().sector().sharesChart(from.z().sector())) continue;
            ExactDecimal d=squared(candidate,from);
            if(distance==null || d.compareTo(distance)<0){nearest=candidate;distance=d;}
        }
        if(nearest==null)nearest=latestInSpace;
        if(nearest==null && !locations.isEmpty())nearest=locations.get(locations.size()-1);
        return Optional.ofNullable(nearest);
    }
    private static ExactDecimal squared(GameplayPosition a,GameplayPosition b) {
        ExactDecimal dx=ExactDecimal.of(a.x().absoluteBlock().subtract(b.x().absoluteBlock())).add(a.x().fraction()).subtract(b.x().fraction());
        ExactDecimal dy=ExactDecimal.of(a.y().absoluteBlock().subtract(b.y().absoluteBlock())).add(a.y().fraction()).subtract(b.y().fraction());
        ExactDecimal dz=ExactDecimal.of(a.z().absoluteBlock().subtract(b.z().absoluteBlock())).add(a.z().fraction()).subtract(b.z().fraction());
        return dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
    }
}
