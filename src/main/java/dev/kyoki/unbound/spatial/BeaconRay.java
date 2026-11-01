package dev.kyoki.unbound.spatial;

/** Exact beacon row planning; only a checked section offset inside one 256-block page is primitive. */
public final class BeaconRay {
    private BeaconRay() { }
    public record Row(VerticalOrigin vertical, int bottomY) { }
    public static Row row(ExactInteger sectionY) {
        var page = GridMath.split(sectionY, VerticalOrigin.PAGE_BLOCKS / 16);
        return new Row(VerticalOrigin.zero().shiftedPages(page.index()), page.offset() * 16);
    }
    public static ExactInteger first(VerticalTerrain.Profile profile, int sourceBottom, ExactInteger sectionY) {
        var bottom = GridMath.split(ExactInteger.of(sourceBottom), 16).index();
        return profile == VerticalTerrain.Profile.END ? sectionY.max(bottom) : sectionY;
    }
    public static boolean openAbove(VerticalTerrain.Profile profile, int sourceTop, ExactInteger sectionY) {
        return (profile == VerticalTerrain.Profile.OVERWORLD || profile == VerticalTerrain.Profile.END)
                && sectionY.multiply(ExactInteger.of(16)).compareTo(ExactInteger.of(sourceTop)) >= 0;
    }
}
