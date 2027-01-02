package dev.kyoki.unbound.worldgen;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.math.BlockPos;

/** Opt-in GameTest evidence. Capture the same normalized FULL compound already compared across frames. */
public final class OreSnapshot {
    private static final boolean ENABLED = Boolean.getBoolean("unbound.test.oreSnapshots");

    private OreSnapshot() {}

    public static void scattered(List<BlockPos> local) {
        if (ENABLED) capture("scattered", positions(local));
    }

    static NbtCompound positions(List<BlockPos> local) {
        int[] xyz = new int[Math.multiplyExact(local.size(), 3)];
        int i = 0;
        for (var pos : local) {
            xyz[i++] = pos.getX();
            xyz[i++] = pos.getY();
            xyz[i++] = pos.getZ();
        }
        var nbt = new NbtCompound();
        nbt.putIntArray("xyz", xyz);
        return nbt;
    }

    public static void capture(String profile, NbtCompound nbt) {
        if (!ENABLED) return;
        try {
            write(Path.of("ore-snapshots"), profile, nbt);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void write(Path root, String profile, NbtCompound nbt) throws IOException {
        switch (profile) {
            case "overworld", "nether", "amplified", "normal", "end", "scattered" -> { }
            default -> throw new IllegalArgumentException("Unknown ore fixture " + profile);
        }
        Files.createDirectories(root);
        try (var output = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(root.resolve(profile + ".nbt"), StandardOpenOption.CREATE_NEW)))) {
            NbtIo.write(nbt, output);
        }
    }
}
