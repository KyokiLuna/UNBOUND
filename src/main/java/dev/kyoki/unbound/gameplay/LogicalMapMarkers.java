package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalPosition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.item.map.MapBannerMarker;
import net.minecraft.item.map.MapFrameMarker;
import net.minecraft.item.map.MapIcon;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Exact owners for vanilla map landmarks; physical marker maps are only their currently valid view. */
public final class LogicalMapMarkers {
    public static final String FORMAT = "unbound_map_markers";
    private static final String ADDRESS = "unbound_address", ID = "unbound_marker_id";
    private static final String ICON = "unbound_marker_icon", ICON_KEY = "unbound_icon_key", ACTIVE = "unbound_active";
    private LogicalMapMarkers() { }

    public interface Access {
        State unbound$markers();
        Map<String, MapBannerMarker> unbound$banners();
        Map<String, MapFrameMarker> unbound$frames();
        Map<String, MapIcon> unbound$icons();
        void unbound$refreshMarkerIconCount();
    }

    public static void owner(MapState map, MinecraftServer server) {
        var markers = ((Access)map).unbound$markers();
        if (markers.initialized || RebaseEngine.isUnbound(server.getWorld(map.dimension))) markers.owner(server);
    }

    private static boolean logical(MapState map) {
        var markers = ((Access)map).unbound$markers();
        return markers.initialized || markers.owner != null || RebaseEngine.legacyDimension(map.dimension);
    }

    public static boolean frozen(MapState map) { return ((Access)map).unbound$markers().frozen(); }

    public static boolean project(ServerWorld world, MapState map, FrameState frame) {
        var access = (Access)map;
        return access.unbound$markers().project(frame, world.getBottomY(), world.getTopY(), access.unbound$banners(), access.unbound$frames(), access.unbound$icons());
    }

    /** Direct native landmark entrypoints also acquire the owning chart, including item-frame removal. */
    public static boolean beforeMutation(MapState map) {
        if (!logical(map)) return true;
        var server = ((LogicalMap)map).unbound$owner();
        if (server == null) return !frozen(map);
        var world = server.getWorld(map.dimension);
        if (!RebaseEngine.isUnbound(world)) return false;
        LogicalMaps.project(world, map);
        return ((LogicalMap)map).unbound$active() && !frozen(map);
    }

    public static void afterMutation(MapState map) {
        if (!logical(map) || frozen(map)) return;
        var server = ((LogicalMap)map).unbound$owner();
        if (server == null) return;
        var world = server.getWorld(map.dimension);
        if (!RebaseEngine.isUnbound(world)) return;
        var live = RebaseEngine.of(server).frameOf(world);
        if (live == null) return;
        var access = (Access)map;
        access.unbound$markers().reconcile(live.state(), access.unbound$banners(), access.unbound$frames(), access.unbound$icons());
    }

    public static void read(MapState map, NbtCompound nbt) {
        // Deserialization precedes server attachment. The persisted format owns the markers.
        if (!RebaseEngine.legacyDimension(map.dimension) && !nbt.contains(FORMAT) && !nbt.contains("unbound_center")) return;
        var access = (Access)map;
        access.unbound$markers().read(nbt, access.unbound$banners(), access.unbound$frames(), access.unbound$icons());
        access.unbound$refreshMarkerIconCount();
    }

    public static void write(MapState map, NbtCompound nbt) {
        if (!logical(map)) return;
        ((Access)map).unbound$markers().write(nbt);
    }

    public static void copy(MapState source, MapState copy) {
        if (!logical(source)) return;
        var access = (Access)copy;
        ((Access)source).unbound$markers().copyBannersTo(access.unbound$markers(), access.unbound$icons());
    }

    private abstract static class Marker {
        final String id;
        final DeferredGameplayAddress address = new DeferredGameplayAddress();
        String iconKey;
        boolean active;
        Marker(String id, String iconKey, boolean active) { this.id = id; this.iconKey = iconKey; this.active = active; }
        String parkedKey() { return "unbound-map-marker-" + id; }
    }
    private static final class Banner extends Marker {
        MapBannerMarker view;
        Banner(String id, MapBannerMarker view, String iconKey, boolean active) { super(id, iconKey, active); this.view = view; }
    }
    private static final class Frame extends Marker {
        MapFrameMarker view;
        Frame(String id, MapFrameMarker view, String iconKey, boolean active) { super(id, iconKey, active); this.view = view; }
    }

    /** Ordinary state logic is testable without a live world or Mixin runtime. */
    public static final class State {
        private final List<Banner> banners = new ArrayList<>();
        private final List<Frame> frames = new ArrayList<>();
        private PagedValueStore store;
        private MinecraftServer owner;
        private FrameState lastFrame;
        private boolean initialized, frozen;
        private NbtCompound frozenData;
        private Map<String, MapIcon> icons = Map.of();

        public boolean frozen() { return frozen; }
        public void owner(MinecraftServer server) {
            if (owner == server) return;
            owner = server; store(server == null ? null : GameplayAddressPersistence.store(server));
        }
        public void store(PagedValueStore context) {
            store = context;
            banners.forEach(marker -> marker.address.store(context)); frames.forEach(marker -> marker.address.store(context));
        }

        public boolean project(FrameState frame, int bottom, int top, Map<String, MapBannerMarker> nativeBanners,
                Map<String, MapFrameMarker> nativeFrames, Map<String, MapIcon> nativeIcons) {
            icons = nativeIcons;
            if (frozen) return false;
            if (!initialized) { initialized = true; reconcile(frame, nativeBanners, nativeFrames, nativeIcons); }
            else if (lastFrame != null) reconcile(lastFrame, nativeBanners, nativeFrames, nativeIcons);
            var bannerView = new LinkedHashMap<String, MapBannerMarker>();
            var frameView = new LinkedHashMap<String, MapFrameMarker>();
            var renamed = new HashMap<String, String>();
            for (Banner marker : banners) {
                var at = projectMarker(frame, marker.address.value(), marker.view.getPos(), bottom, top);
                marker.view = new MapBannerMarker(at.position(), marker.view.getColor(), marker.view.getName()); marker.active = at.active();
                String nextKey = marker.active ? marker.view.getKey() : marker.parkedKey();
                renamed.put(marker.iconKey, nextKey); marker.iconKey = nextKey;
                if (marker.active) bannerView.put(marker.view.getKey(), marker.view);
            }
            for (Frame marker : frames) {
                var at = projectMarker(frame, marker.address.value(), marker.view.getPos(), bottom, top);
                marker.view = new MapFrameMarker(at.position(), marker.view.getRotation(), marker.view.getEntityId()); marker.active = at.active();
                String nextKey = marker.active ? "frame-" + marker.view.getEntityId() : marker.parkedKey();
                renamed.put(marker.iconKey, nextKey); marker.iconKey = nextKey;
                if (marker.active) frameView.put(marker.view.getKey(), marker.view);
            }
            // Preserve native collection and MapIcon identities, insertion order, trackers, and icon count.
            var rekeyedIcons = new LinkedHashMap<String, MapIcon>();
            nativeIcons.forEach((key, icon) -> rekeyedIcons.put(renamed.getOrDefault(key, key), icon));
            nativeIcons.clear(); nativeIcons.putAll(rekeyedIcons);
            nativeBanners.clear(); nativeBanners.putAll(bannerView); nativeFrames.clear(); nativeFrames.putAll(frameView);
            lastFrame = frame;
            return true;
        }

        public void reconcile(FrameState frame, Map<String, MapBannerMarker> nativeBanners,
                Map<String, MapFrameMarker> nativeFrames, Map<String, MapIcon> nativeIcons) {
            if (frozen) return;
            initialized = true; icons = nativeIcons;
            banners.removeIf(marker -> marker.active && !nativeBanners.containsKey(marker.view.getKey()));
            frames.removeIf(marker -> marker.active && !nativeFrames.containsKey(marker.view.getKey()));
            var knownBanners = new HashMap<String, Banner>(); var knownFrames = new HashMap<String, Frame>();
            banners.stream().filter(marker -> marker.active).forEach(marker -> knownBanners.put(marker.view.getKey(), marker));
            frames.stream().filter(marker -> marker.active).forEach(marker -> knownFrames.put(marker.view.getKey(), marker));
            nativeBanners.forEach((key, view) -> {
                Banner marker = knownBanners.get(key);
                if (marker == null) { marker = new Banner(UUID.randomUUID().toString(), view, key, true); capture(marker, frame, view.getPos()); banners.add(marker); }
                else marker.view = view;
            });
            nativeFrames.forEach((key, view) -> {
                Frame marker = knownFrames.get(key);
                if (marker == null) { marker = new Frame(UUID.randomUUID().toString(), view, "frame-" + view.getEntityId(), true); capture(marker, frame, view.getPos()); frames.add(marker); }
                else marker.view = view;
            });
        }

        private void capture(Marker marker, FrameState frame, BlockPos position) {
            marker.address.store(store); marker.address.value(frame.capture(position.getX(), position.getY(), position.getZ()));
        }

        public void read(NbtCompound root, Map<String, MapBannerMarker> nativeBanners,
                Map<String, MapFrameMarker> nativeFrames, Map<String, MapIcon> nativeIcons) {
            initialized = true; icons = nativeIcons;
            var savedBanners = root.getList("banners", NbtElement.COMPOUND_TYPE); var savedFrames = root.getList("frames", NbtElement.COMPOUND_TYPE);
            if (!root.contains(FORMAT) && savedBanners.isEmpty() && savedFrames.isEmpty()) return;
            if (root.getInt(FORMAT) != 1) { freeze(root); return; }
            var decodedBanners = new ArrayList<Banner>(); var decodedFrames = new ArrayList<Frame>();
            try {
                for (int i = 0; i < savedBanners.size(); i++) {
                    var nbt = savedBanners.getCompound(i); requireAddress(nbt);
                    var marker = new Banner(nbt.getString(ID), MapBannerMarker.fromNbt(nbt), nbt.getString(ICON_KEY), nbt.getBoolean(ACTIVE));
                    marker.address.store(store); marker.address.load(nbt.getByteArray(ADDRESS)); decodedBanners.add(marker);
                }
                for (int i = 0; i < savedFrames.size(); i++) {
                    var nbt = savedFrames.getCompound(i); requireAddress(nbt);
                    var marker = new Frame(nbt.getString(ID), MapFrameMarker.fromNbt(nbt), nbt.getString(ICON_KEY), nbt.getBoolean(ACTIVE));
                    marker.address.store(store); marker.address.load(nbt.getByteArray(ADDRESS)); decodedFrames.add(marker);
                }
            } catch (IllegalArgumentException malformed) { freeze(root); return; }
            banners.addAll(decodedBanners); frames.addAll(decodedFrames);
            nativeBanners.values().forEach(marker -> nativeIcons.remove(marker.getKey()));
            nativeFrames.values().forEach(marker -> nativeIcons.remove("frame-" + marker.getEntityId()));
            nativeBanners.clear(); nativeFrames.clear();
            for (int i = 0; i < banners.size(); i++) {
                var marker = banners.get(i); if (marker.active) nativeBanners.put(marker.view.getKey(), marker.view);
                readIcon(savedBanners.getCompound(i), marker.iconKey, nativeIcons);
            }
            for (int i = 0; i < frames.size(); i++) {
                var marker = frames.get(i); if (marker.active) nativeFrames.put(marker.view.getKey(), marker.view);
                readIcon(savedFrames.getCompound(i), marker.iconKey, nativeIcons);
            }
        }

        private static void requireAddress(NbtCompound nbt) {
            if (!nbt.contains(ADDRESS, NbtElement.BYTE_ARRAY_TYPE) || nbt.getByteArray(ADDRESS).length == 0 || nbt.getString(ID).isEmpty() || nbt.getString(ICON_KEY).isEmpty())
                throw new IllegalArgumentException("Missing logical map marker identity");
        }
        private void freeze(NbtCompound root) {
            frozen = true; frozenData = new NbtCompound();
            frozenData.put("banners", root.getList("banners", NbtElement.COMPOUND_TYPE).copy());
            frozenData.put("frames", root.getList("frames", NbtElement.COMPOUND_TYPE).copy());
            if (root.contains(FORMAT)) frozenData.put(FORMAT, root.get(FORMAT).copy());
        }

        public void write(NbtCompound root) {
            if (frozen) { frozenData.getKeys().forEach(key -> root.put(key, frozenData.get(key).copy())); return; }
            root.putInt(FORMAT, 1);
            var savedBanners = new NbtList(); var savedFrames = new NbtList();
            for (Banner marker : banners) { var nbt = marker.view.getNbt(); stamp(marker, nbt); savedBanners.add(nbt); }
            for (Frame marker : frames) { var nbt = marker.view.toNbt(); stamp(marker, nbt); savedFrames.add(nbt); }
            root.put("banners", savedBanners); root.put("frames", savedFrames);
        }
        private void stamp(Marker marker, NbtCompound nbt) {
            nbt.putByteArray(ADDRESS, marker.address.save()); nbt.putString(ID, marker.id);
            nbt.putString(ICON_KEY, marker.iconKey); nbt.putBoolean(ACTIVE, marker.active);
            var icon = icons.get(marker.iconKey);
            if (icon != null) {
                var data = new NbtCompound(); data.putByte("type", icon.getTypeId()); data.putByte("x", icon.getX());
                data.putByte("z", icon.getZ()); data.putByte("rotation", icon.getRotation());
                if (icon.getText() != null) data.putString("text", Text.Serializer.toJson(icon.getText())); nbt.put(ICON, data);
            }
        }
        private static void readIcon(NbtCompound root, String key, Map<String, MapIcon> icons) {
            if (!root.contains(ICON, NbtElement.COMPOUND_TYPE)) return;
            var nbt = root.getCompound(ICON);
            icons.put(key, new MapIcon(MapIcon.Type.byId(nbt.getByte("type")), nbt.getByte("x"), nbt.getByte("z"), nbt.getByte("rotation"),
                    nbt.contains("text", NbtElement.STRING_TYPE) ? Text.Serializer.fromJson(nbt.getString("text")) : null));
        }

        private void copyBannersTo(State copy, Map<String, MapIcon> copiedIcons) {
            copy.initialized = initialized; copy.store = store; copy.owner = owner; copy.lastFrame = lastFrame; copy.icons = copiedIcons;
            if (frozen) { copy.frozen = true; copy.frozenData = frozenData.copy(); copy.frozenData.put("frames", new NbtList()); return; }
            for (Banner source : banners) {
                var marker = new Banner(source.id, source.view, source.iconKey, source.active); source.address.copyTo(marker.address); copy.banners.add(marker);
            }
        }
    }

    private record Projection(BlockPos position, boolean active) { }
    private static Projection projectMarker(FrameState frame, GameplayPosition logical, BlockPos previous, int bottom, int top) {
        if (logical == null) return new Projection(previous, false);
        try {
            // A chart is two-dimensional. Its logical Y never limits horizontal icon projection.
            var horizontal = frame.origin().toPhysical(new LogicalPosition(logical.space(), logical.x(), 0, logical.z()));
            try {
                double y = frame.verticalOrigin().toPhysical(logical.y());
                if (y >= bottom && y < top) return new Projection(BlockPos.ofFloored(horizontal.x(), y, horizontal.z()), true);
            } catch (IllegalArgumentException outsideY) { /* Retain the icon, without exposing a false native block owner. */ }
            return new Projection(BlockPos.ofFloored(horizontal.x(), 0, horizontal.z()), false);
        } catch (IllegalArgumentException outsideChart) { return new Projection(previous, false); }
    }
}
