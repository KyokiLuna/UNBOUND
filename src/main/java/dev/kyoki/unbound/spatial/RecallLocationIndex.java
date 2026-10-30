package dev.kyoki.unbound.spatial;


import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A bounded journal of known safe spots. All distance arithmetic stays exact in spatial. */
public final class RecallLocationIndex {
    public static final int CAPACITY=32;
    private final List<GameplayPosition> locations=new ArrayList<>();
    public boolean add(GameplayPosition position) {
        for(GameplayPosition old:locations) if(old.space().equals(position.space()) && squared(old,position).compareTo(ExactDecimal.of(16))<=0)return false;
        locations.add(position);
        if(locations.size()>CAPACITY)locations.remove(0);
        return true;
    }
    public List<GameplayPosition> locations() { return List.copyOf(locations); }
    public Optional<GameplayPosition> nearest(GameplayPosition from) {
        GameplayPosition nearest=null;
        ExactDecimal distance=null;
        for(GameplayPosition candidate:locations) {
            if(!candidate.space().equals(from.space()))continue;
            ExactDecimal d=squared(candidate,from);
            if(distance==null || d.compareTo(distance)<0){nearest=candidate;distance=d;}
        }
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
