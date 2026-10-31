package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.item.map.MapBannerMarker;
import net.minecraft.item.map.MapFrameMarker;
import net.minecraft.item.map.MapIcon;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogicalMapMarkersTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");
    @TempDir Path directory;

    @Test void signedHorizontalAndPageShiftsRekeyMarkersWithoutReplacingIconsOrNativeMaps() {
        var frame = new FrameState(new SimulationOrigin(SPACE, ExactInteger.parse("10^30"), ExactInteger.parse("-10^30")), ExactInteger.ZERO, 3);
        var fixture = new Fixture();
        var banner = new MapBannerMarker(new BlockPos(-37, -500, -19), DyeColor.PURPLE, Text.literal("Home"));
        var hanging = new MapFrameMarker(new BlockPos(-31, 400, 3), 90, 41);
        var bannerIcon = icon(MapIcon.Type.BANNER_PURPLE); var frameIcon = icon(MapIcon.Type.FRAME);
        fixture.banners.put(banner.getKey(), banner); fixture.frames.put(hanging.getKey(), hanging);
        fixture.icons.put("player", icon(MapIcon.Type.PLAYER)); fixture.icons.put(banner.getKey(), bannerIcon); fixture.icons.put("frame-41", frameIcon);
        var bannerMap = fixture.banners; var frameMap = fixture.frames; var icons = fixture.icons;
        fixture.project(frame);
        var moved = frame.moved(ExactInteger.ONE.negate(), ExactInteger.ONE, ExactInteger.ZERO).movedPages(1);
        fixture.project(moved);
        var expectedBanner = new BlockPos(-37 + LogicalAxis.SECTOR_BLOCKS, -756, -19 - LogicalAxis.SECTOR_BLOCKS);
        var expectedFrame = new BlockPos(-31 + LogicalAxis.SECTOR_BLOCKS, 144, 3 - LogicalAxis.SECTOR_BLOCKS);
        assertEquals(expectedBanner, fixture.banners.values().iterator().next().getPos());
        assertEquals(expectedFrame, fixture.frames.values().iterator().next().getPos());
        assertSame(bannerMap, fixture.banners); assertSame(frameMap, fixture.frames); assertSame(icons, fixture.icons);
        assertSame(bannerIcon, fixture.icons.get(new MapBannerMarker(expectedBanner, DyeColor.PURPLE, null).getKey()));
        assertSame(frameIcon, fixture.icons.get("frame-41"));
        assertFalse(fixture.icons.containsKey(banner.getKey()));
        assertEquals(3, fixture.icons.size());
        fixture.project(frame);
        assertEquals(banner.getPos(), fixture.banners.get(banner.getKey()).getPos());
        assertSame(bannerIcon, fixture.icons.get(banner.getKey()));
    }

    @Test void symbolicRestartKeepsParkedVerticalMarkersAndTheirExactLogicalOwnership() {
        var huge = ExactInteger.parse("2^(10^100)");
        var frame = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var fixture = new Fixture(); fixture.state.store(new PagedValueStore(directory));
        var banner = new MapBannerMarker(new BlockPos(-5, -700, -9), DyeColor.RED, null);
        fixture.banners.put(banner.getKey(), banner); fixture.icons.put(banner.getKey(), icon(MapIcon.Type.BANNER_RED));
        fixture.project(frame);
        fixture.project(frame.movedPages(1));
        assertTrue(fixture.banners.isEmpty(), "a marker outside native Y must never validate an unrelated local block");
        assertEquals(1, fixture.icons.size(), "its map-relative icon stays visible");
        var saved = new NbtCompound(); fixture.state.write(saved);
        assertEquals(1, saved.getList("banners", NbtElement.COMPOUND_TYPE).size());
        var restarted = Fixture.read(saved); restarted.state.store(new PagedValueStore(directory));
        restarted.project(frame.movedPages(1)); assertTrue(restarted.banners.isEmpty());
        restarted.project(frame);
        assertEquals(banner.getPos(), restarted.banners.get(banner.getKey()).getPos());
        assertEquals(DyeColor.RED, restarted.banners.get(banner.getKey()).getColor());
        assertEquals(1, restarted.icons.size());
    }

    @Test void nativeRemovalAndReadditionReplaceOnlyTheMatchingLogicalMarker() {
        var frame = FrameState.zero(SPACE);
        var fixture = new Fixture();
        var a = new MapBannerMarker(new BlockPos(-20, 64, -30), DyeColor.WHITE, null);
        var b = new MapBannerMarker(new BlockPos(10, 64, 12), DyeColor.BLUE, null);
        fixture.banners.put(a.getKey(), a); fixture.banners.put(b.getKey(), b);
        fixture.icons.put(a.getKey(), icon(MapIcon.Type.BANNER_WHITE)); fixture.icons.put(b.getKey(), icon(MapIcon.Type.BANNER_BLUE));
        fixture.project(frame);
        fixture.banners.remove(a.getKey()); fixture.icons.remove(a.getKey()); fixture.reconcile(frame);
        var c = new MapBannerMarker(a.getPos(), DyeColor.GREEN, Text.literal("Replacement"));
        fixture.banners.put(c.getKey(), c); fixture.icons.put(c.getKey(), icon(MapIcon.Type.BANNER_GREEN)); fixture.reconcile(frame);
        fixture.project(frame.movedPages(1)); fixture.project(frame);
        assertEquals(2, fixture.banners.size()); assertEquals(DyeColor.GREEN, fixture.banners.get(a.getKey()).getColor());
        assertEquals(DyeColor.BLUE, fixture.banners.get(b.getKey()).getColor());
    }

    @Test void legacyMarkersWithoutTrustworthyAddressesRemainViewableAndUnchanged() {
        var legacy = new NbtCompound(); var list = new NbtList();
        var banner = new MapBannerMarker(new BlockPos(-31, 64, -17), DyeColor.BLACK, Text.literal("Unknown frame"));
        list.add(banner.getNbt()); legacy.put("banners", list); legacy.put("frames", new NbtList());
        var fixture = Fixture.read(legacy);
        var before = fixture.banners.get(banner.getKey()); var beforeIcon = fixture.icons.get(banner.getKey());
        assertFalse(fixture.project(FrameState.zero(SPACE).moved(ExactInteger.ONE, ExactInteger.ONE, ExactInteger.ZERO)));
        assertSame(before, fixture.banners.get(banner.getKey())); assertSame(beforeIcon, fixture.icons.get(banner.getKey()));
        assertTrue(fixture.state.frozen());
        var saved = new NbtCompound(); fixture.state.write(saved);
        assertEquals(legacy.get("banners"), saved.get("banners")); assertFalse(saved.contains(LogicalMapMarkers.FORMAT));
    }

    @Test void aParkedMarkerAndNewMarkerAtTheReusedPhysicalSlotKeepSeparateOwnersAcrossRestart() {
        var source = FrameState.zero(SPACE); var destination = source.movedPages(8);
        var fixture = new Fixture();
        var old = new MapBannerMarker(new BlockPos(-5, 0, -9), DyeColor.RED, null);
        var oldIcon = icon(MapIcon.Type.BANNER_RED);
        fixture.banners.put(old.getKey(), old); fixture.icons.put(old.getKey(), oldIcon); fixture.project(source);
        fixture.project(destination); assertTrue(fixture.banners.isEmpty());
        var incoming = new MapBannerMarker(old.getPos(), DyeColor.GREEN, null);
        var incomingIcon = icon(MapIcon.Type.BANNER_GREEN);
        fixture.banners.put(incoming.getKey(), incoming); fixture.icons.put(incoming.getKey(), incomingIcon); fixture.reconcile(destination);
        assertEquals(2, fixture.icons.size()); assertTrue(fixture.icons.containsValue(oldIcon)); assertTrue(fixture.icons.containsValue(incomingIcon));
        var saved = new NbtCompound(); fixture.state.write(saved);
        var restarted = Fixture.read(saved); restarted.project(destination);
        assertEquals(DyeColor.GREEN, restarted.banners.get(old.getKey()).getColor()); assertEquals(2, restarted.icons.size());
        restarted.project(source);
        assertEquals(DyeColor.RED, restarted.banners.get(old.getKey()).getColor()); assertEquals(1, restarted.banners.size()); assertEquals(2, restarted.icons.size());
    }

    private static MapIcon icon(MapIcon.Type type) { return new MapIcon(type, (byte)3, (byte)-9, (byte)4, null); }

    private static final class Fixture {
        final LogicalMapMarkers.State state = new LogicalMapMarkers.State();
        final Map<String, MapBannerMarker> banners = new LinkedHashMap<>();
        final Map<String, MapFrameMarker> frames = new LinkedHashMap<>();
        final Map<String, MapIcon> icons = new LinkedHashMap<>();
        boolean project(FrameState frame) { return state.project(frame, -768, 768, banners, frames, icons); }
        void reconcile(FrameState frame) { state.reconcile(frame, banners, frames, icons); }
        static Fixture read(NbtCompound root) {
            var fixture = new Fixture();
            var banners = root.getList("banners", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < banners.size(); i++) {
                var marker = MapBannerMarker.fromNbt(banners.getCompound(i));
                fixture.banners.put(marker.getKey(), marker); fixture.icons.put(marker.getKey(), icon(marker.getIconType()));
            }
            var frames = root.getList("frames", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < frames.size(); i++) {
                var marker = MapFrameMarker.fromNbt(frames.getCompound(i));
                fixture.frames.put(marker.getKey(), marker); fixture.icons.put("frame-" + marker.getEntityId(), icon(MapIcon.Type.FRAME));
            }
            fixture.state.read(root, fixture.banners, fixture.frames, fixture.icons);
            return fixture;
        }
    }
}
