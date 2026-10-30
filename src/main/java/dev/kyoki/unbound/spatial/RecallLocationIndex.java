package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A bounded journal of known safe spots. All distance arithmetic stays exact in spatial. */
public final class RecallLocationIndex {
    public static final int CAPACITY=32;
    private final List<GameplayPosition> locations=new ArrayList<>();
    public boolean add(GameplayPosition position) {
        for(GameplayPosition old:locations) if(old.space().equals(position.space()) && squared(old,position).compareTo(BigDecimal.valueOf(16))<=0)return false;
        locations.add(position);
        if(locations.size()>CAPACITY)locations.remove(0);
        return true;
    }
    public List<GameplayPosition> locations() { return List.copyOf(locations); }
    public Optional<GameplayPosition> nearest(GameplayPosition from) {
        GameplayPosition nearest=null;
        BigDecimal distance=null;
        for(GameplayPosition candidate:locations) {
            if(!candidate.space().equals(from.space()))continue;
            BigDecimal d=squared(candidate,from);
            if(distance==null || d.compareTo(distance)<0){nearest=candidate;distance=d;}
        }
        if(nearest==null && !locations.isEmpty())nearest=locations.get(locations.size()-1);
        return Optional.ofNullable(nearest);
    }
    private static BigDecimal squared(GameplayPosition a,GameplayPosition b) {
        BigDecimal dx=new BigDecimal(a.displayX()).subtract(new BigDecimal(b.displayX()));
        BigDecimal dy=new BigDecimal(a.displayY()).subtract(new BigDecimal(b.displayY()));
        BigDecimal dz=new BigDecimal(a.displayZ()).subtract(new BigDecimal(b.displayZ()));
        return dx.multiply(dx).add(dy.multiply(dy)).add(dz.multiply(dz));
    }
}
