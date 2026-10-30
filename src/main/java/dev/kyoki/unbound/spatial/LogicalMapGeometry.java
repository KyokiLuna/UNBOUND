package dev.kyoki.unbound.spatial;



/** Native map zoom changes its center by a bounded local alignment, even while the logical chart is remote. */
public final class LogicalMapGeometry {
    private LogicalMapGeometry() { }
    public static GameplayPosition recenter(GameplayPosition center, int oldX, int oldZ, int newX, int newZ) {
        int dx = Math.subtractExact(newX, oldX), dz = Math.subtractExact(newZ, oldZ);
        if (Math.abs((long)dx) > 4_096 || Math.abs((long)dz) > 4_096) throw new IllegalArgumentException("Native map center moved beyond a zoom alignment");
        return new GameplayPosition(center.space(), center.x().addBlocks(ExactInteger.of(dx)), center.y(), center.z().addBlocks(ExactInteger.of(dz)));
    }
}
