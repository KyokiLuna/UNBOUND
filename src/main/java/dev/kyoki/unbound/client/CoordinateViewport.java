package dev.kyoki.unbound.client;

import dev.kyoki.unbound.spatial.ExactInteger;

/** A viewport work budget, independent of the magnitude and index of the coordinate being inspected. */
public final class CoordinateViewport {
    public static final int VISIBLE_BITS=192;
    private CoordinateViewport() { }
    public static String bits(ExactInteger value,ExactInteger firstBit) {
        if(firstBit.signum()<0)throw new IllegalArgumentException("Negative viewport bit index");
        ExactInteger magnitude=value.abs();StringBuilder visible=new StringBuilder(VISIBLE_BITS);
        for(int i=VISIBLE_BITS-1;i>=0;i--)visible.append(magnitude.testBit(firstBit.add(ExactInteger.of(i)))?'1':'0');
        return visible.toString();
    }
}
