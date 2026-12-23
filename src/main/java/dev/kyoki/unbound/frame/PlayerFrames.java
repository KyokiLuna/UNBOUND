package dev.kyoki.unbound.frame;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.state.PositionShifter;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.dimension.DimensionType;

/**
 * Player files are position-bearing state like chunks: they are stamped with the frame their coordinates are valid in and translated when
 * read under a different frame. That is what makes a rebase safe for players who are offline, and for a crash between steps.
 * Unstamped files (written before Phase 3, or in a vanilla dimension) are left alone.
 */
public final class PlayerFrames {
    public static final String KEY = "unbound_frames";

    private PlayerFrames() { }

    /** Looks up the live frame of an UNBOUND dimension id such as {@code unbound:overworld}. */
    public static Function<String, Optional<FrameState>> liveFrames(Path worldRoot) {
        return dim -> {
            Identifier id = Identifier.tryParse(dim);
            if (id == null || !id.toString().equals(dim)) return Optional.empty();
            Path dir = DimensionType.getSaveDirectory(RegistryKey.of(RegistryKeys.WORLD, id), worldRoot);
            LiveFrame live = FrameRegistry.existing(dir);
            return live == null || !live.space().value().equals(dim) ? Optional.empty() : Optional.of(live.state());
        };
    }

    public static void stamp(NbtCompound player, Function<String, Optional<FrameState>> now) {
        stamp(player, now, null);
    }

    public static void stamp(NbtCompound player, Function<String, Optional<FrameState>> now, Path worldRoot) {
        // Exact Phase5 anchors own the player location and resolve their frame on join.
        // Do not duplicate them in the compatibility frame stamp.
        if (player.contains(dev.kyoki.unbound.gameplay.GameplayAnchors.KEY, NbtElement.COMPOUND_TYPE)) {
            player.remove(KEY);
            return;
        }
        NbtCompound stamps = new NbtCompound();
        for (String dim : dimensionsOf(player)) now.apply(dim).ifPresent(f -> stamps.putString(dim, encode(f, worldRoot)));
        if (stamps.getKeys().isEmpty()) player.remove(KEY); else player.put(KEY, stamps);
    }

    /** Express a player file's coordinates in the current frames, in place. Removes the stamp. A failure leaves the file untouched. */
    public static void translate(NbtCompound player, Function<String, Optional<FrameState>> now) {
        translate(player, now, null);
    }

    public static void translate(NbtCompound player, Function<String, Optional<FrameState>> now, Path worldRoot) {
        if (!player.contains(KEY, NbtElement.COMPOUND_TYPE)) return;
        // Phase 5 saves carry authoritative exact axes, including the integrated-host load path.
        // The join preflight selects their frame; an arbitrary logical jump must not become an int displacement.
        if (player.contains(dev.kyoki.unbound.gameplay.GameplayAnchors.KEY, NbtElement.COMPOUND_TYPE)) {
            player.remove(KEY);
            return;
        }
        NbtCompound stamps = player.getCompound(KEY);
        try {
            String dimension = player.getString("Dimension");
            String spawnDimension = player.getString("SpawnDimension");
            NbtCompound work = player.copy();
            for (String dim : stamps.getKeys()) {
                Optional<FrameState> cur = now.apply(dim);
                if (cur.isEmpty()) continue;
                FrameState was = decode(cur.get(), stamps.getString(dim), worldRoot);
                int dx = blocks(cur.get().origin().sectorX().subtract(was.origin().sectorX()), LogicalAxis.SECTOR_BLOCKS);
                int dz = blocks(cur.get().origin().sectorZ().subtract(was.origin().sectorZ()), LogicalAxis.SECTOR_BLOCKS);
                ExactInteger yShift = was.originYBlocks().subtract(cur.get().originYBlocks());
                if (yShift.abs().compareTo(ExactInteger.of(2L * FrameConstants.Y_WINDOW_HALF_BLOCKS)) > 0)
                    throw new IllegalArgumentException("Legacy player Y lies outside the selected native window; select its logical frame first");
                int dy = yShift.intValueExact();
                if (dim.equals(dimension)) {
                    work = PositionShifter.projectDeep(work, dx, dy, dz, dim);
                    if (dim.equals(spawnDimension)) { shiftSpawnXZ(work, dx, dz); shiftSpawnY(work, dy); }
                } else if (dim.equals(spawnDimension)) {
                    if (dx != 0 || dz != 0) shiftSpawnXZ(work, dx, dz);
                    shiftSpawnY(work, dy);
                }
            }
            player.copyFrom(work);
            player.remove(KEY);
        } catch (RuntimeException e) {
            Unbound.LOGGER.error("UNBOUND: could not translate player data between frames; leaving it as stored", e);
        }
    }

    /** Physical block shift for a change of {@code sectors} whole sectors: the window moved +, so coordinates shrink. */
    private static int blocks(ExactInteger sectors, int sectorBlocks) {
        ExactInteger delta = sectors.multiply(ExactInteger.of(sectorBlocks)).negate();
        if (delta.abs().compareTo(ExactInteger.of(2L * dev.kyoki.unbound.spatial.PhysicalPosition.HORIZONTAL_LIMIT)) > 0)
            throw new IllegalArgumentException("Legacy player lies outside the selected native window; select its logical frame first");
        return delta.intValueExact();
    }

    private static java.util.List<String> dimensionsOf(NbtCompound player) {
        var out = new java.util.ArrayList<String>(2);
        String d = player.getString("Dimension");
        if (!d.isEmpty()) out.add(d);
        String s = player.getString("SpawnDimension");
        if (!s.isEmpty() && !out.contains(s)) out.add(s);
        return out;
    }

    private static String encode(FrameState f, Path worldRoot) {
        try { return worldRoot == null ? f.toJson() : f.toJson(worldRoot); }
        catch (java.io.IOException failure) { throw new java.io.UncheckedIOException("Could not persist player frame pages", failure); }
    }

    private static FrameState decode(FrameState like, String s, Path worldRoot) {
        if (s.startsWith("{")) {
            var frame = FrameState.fromJson(s, worldRoot);
            if (!frame.space().equals(like.space())) throw new IllegalArgumentException("Player frame stamp dimension mismatch");
            return frame;
        }
        String[] p = s.split(",");
        if (p.length != 3) throw new IllegalArgumentException("Bad frame stamp: " + s);
        return new FrameState(new dev.kyoki.unbound.spatial.SimulationOrigin(like.space(), ExactInteger.parse(p[0]), ExactInteger.parse(p[1])), ExactInteger.parse(p[2]));
    }

    private static void shiftSpawnY(NbtCompound player, int dy) {
        if (dy != 0 && player.contains("SpawnY", NbtElement.NUMBER_TYPE)) player.putInt("SpawnY", Math.addExact(player.getInt("SpawnY"), dy));
    }

    private static void shiftSpawnXZ(NbtCompound player, int dx, int dz) {
        if (player.contains("SpawnX", NbtElement.NUMBER_TYPE) && player.contains("SpawnZ", NbtElement.NUMBER_TYPE)) {
            player.putInt("SpawnX", Math.addExact(player.getInt("SpawnX"), dx));
            player.putInt("SpawnZ", Math.addExact(player.getInt("SpawnZ"), dz));
        }
    }
}
