package dev.kyoki.unbound.gametest;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import net.minecraft.world.biome.BiomeKeys;

/** Independent evidence files in the disposable dimension, never read by the pager. */
record SignedBoundaryEvidence(TestContext context, Path directory, String name) {
    Path file(String suffix) { return directory.resolve(name + "." + suffix); }

    void copy(GameplayPosition point) throws IOException {
        AtomicFiles.write(file("coordinates"), CoordinateText.command(point) + "\n"
                + CoordinateText.quotedAxis(point, 0) + "\n" + CoordinateText.quotedAxis(point, 1)
                + "\n" + CoordinateText.quotedAxis(point, 2));
    }

    void paste(GameplayPosition expected, GameplayPosition other) throws IOException {
        var text = AtomicFiles.read(file("coordinates")).split("\n", -1);
        context.assertTrue(text.length == 4 && !expected.equals(other), "missing independent paste base " + name);
        var restored = other;
        for (int i = 0; i < text.length; i++) {
            var value = CoordinateText.paste(text[i], restored, i - 1);
            if (i == 0) context.assertTrue(expected.equals(value), "wrong XYZ paste " + name);
            else restored = value;
            try {
                CoordinateText.paste(text[i].substring(0, text[i].length() - 1), other, i - 1);
                throw new AssertionError("accepted a clipped copy " + name + "/" + i);
            } catch (IllegalArgumentException incomplete) { /* Required rejection. */ }
        }
        context.assertTrue(expected.equals(restored), "wrong axis pastes " + name);
    }

    /** Compare full states and both light channels above the fixtures' light radius.
     * Palette entries use registry names and properties, never process-local raw IDs. */
    void terrain(ServerWorld world, boolean upper, boolean verify) throws IOException {
        var palette = new LinkedHashMap<BlockState, Integer>();
        var bytes = new ByteArrayOutputStream();
        var pos = new BlockPos.Mutable();
        var biome = upper ? BiomeKeys.THE_VOID : BiomeKeys.PLAINS;
        GenerationLightBarrier.awaitNeighborhood(world, 0, 0);
        int solid = 0, sampled = 0;
        try (var out = new DataOutputStream(bytes)) {
            for (int cx = -1; cx <= 0; cx++) for (int cz = -1; cz <= 0; cz++) {
                var chunk = world.getChunk(cx, cz);
                // A whole section can legitimately be inside a cave. Check the
                // aligned column against the generator across both untouched
                // vertical spans, including every air/rock transition.
                var manager = world.getChunkManager();
                var column = manager.getChunkGenerator().getColumnSample(cx * 16, cz * 16, world, manager.getNoiseConfig());
                for (int y = world.getBottomY(); y < world.getTopY(); y++) {
                    if (y >= -48 && y < 48) continue;
                    pos.set(cx * 16, y, cz * 16);
                    boolean air = chunk.getBlockState(pos).isAir();
                    if (air != column.getState(y).isAir())
                        throw new AssertionError("column occupancy mismatch at " + name + " " + pos);
                    if (!air) solid++;
                    sampled++;
                    out.writeBoolean(air);
                }
                for (int x = cx * 16; x < cx * 16 + 16; x++) for (int z = cz * 16; z < cz * 16 + 16; z++) {
                    for (int y = 48; y < 64; y++) {
                        pos.set(x, y, z);
                        var state = chunk.getBlockState(pos);
                        int sky = world.getLightLevel(LightType.SKY, pos);
                        int block = world.getLightLevel(LightType.BLOCK, pos);
                        if (upper && (!state.isAir() || sky != 15 || block != 0))
                            throw new AssertionError("unexpected lit void at " + name + " " + pos + " " + state + " " + sky + "/" + block);
                        out.writeShort(palette.computeIfAbsent(state, ignored -> palette.size()));
                        out.writeByte(sky * 16 + block);
                        if (((x | y | z) & 3) == 0) {
                            context.assertTrue(chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2).matchesKey(biome)
                                    && world.getGeneratorStoredBiome(x >> 2, y >> 2, z >> 2).matchesKey(biome),
                                    "wrong stored or generated biome " + name + " " + pos);
                        }
                    }
                }
            }
            for (var state : palette.keySet()) out.writeUTF(state.toString());
        }
        context.assertTrue(upper ? solid == 0 : solid > 0 && solid < sampled, "wrong extension " + name + " solids=" + solid);
        System.out.println("UNBOUND_SIGNED_TERRAIN " + name + " samples=" + sampled + " solids=" + solid);
        var path = file("terrain");
        if (verify) {
            int diff = Arrays.mismatch(java.nio.file.Files.readAllBytes(path), bytes.toByteArray());
            context.assertTrue(diff < 0, "terrain/light mismatch at " + name + " byte " + diff);
        } else java.nio.file.Files.write(path, bytes.toByteArray());
    }
}
