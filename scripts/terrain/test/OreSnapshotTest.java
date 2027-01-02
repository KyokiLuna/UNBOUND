package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OreSnapshotTest {
    @Test void retainsTagTypesAndRejectsReusedPaths(@TempDir Path root) throws IOException {
        var nbt = new NbtCompound();
        nbt.putInt("yPos", -128);
        nbt.putByteArray("light", new byte[]{-1, 0, 3});
        var saved = nbt.copy();
        OreSnapshot.write(root, "normal", nbt);
        var file = root.resolve("normal.nbt");
        assertEquals(saved, nbt);
        assertThrows(FileAlreadyExistsException.class, () -> OreSnapshot.write(root, "normal", new NbtCompound()));
        try (var in = new DataInputStream(Files.newInputStream(file))) {
            assertEquals(saved, NbtIo.read(in));
            assertEquals(-1, in.read());
        }
        assertThrows(IllegalArgumentException.class, () -> OreSnapshot.write(root, "../other", nbt));
    }

    @Test void orderedLocalPlacementsKeepAllCoordinates() {
        var a = new BlockPos(1, -2, 3);
        var b = new BlockPos(12, 2047, 4);
        var positions = OreSnapshot.positions(List.of(a, b));
        assertArrayEquals(new int[]{1, -2, 3, 12, 2047, 4}, positions.getIntArray("xyz"));
        assertNotEquals(positions, OreSnapshot.positions(List.of(b, a)));
    }
}
