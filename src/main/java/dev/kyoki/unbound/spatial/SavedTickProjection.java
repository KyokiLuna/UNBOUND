package dev.kyoki.unbound.spatial;

import java.math.BigInteger;

/** Exact bounded block projection for absolute scheduled-tick rows. No live frame authority. */
public final class SavedTickProjection {
    public record Block(int x,int y,int z) { }
    private SavedTickProjection(){ }
    public static Block project(SimulationOrigin frame,LogicalBlockKey logical) {
        if(!frame.space().equals(logical.space()))throw new IllegalArgumentException("Pending tick projection crosses logical spaces");
        var size=BigInteger.valueOf(LogicalAxis.SECTOR_BLOCKS);
        var key=new LogicalChunkKey(logical.space(),logical.x().shiftRight(4),logical.z().shiftRight(4));
        frame.physicalChunk(key);
        return new Block(logical.x().subtract(frame.sectorX().multiply(size)).intValueExact(),logical.y(),
                logical.z().subtract(frame.sectorZ().multiply(size)).intValueExact());
    }
}
