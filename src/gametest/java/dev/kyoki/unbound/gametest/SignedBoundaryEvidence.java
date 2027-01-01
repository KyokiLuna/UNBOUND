package dev.kyoki.unbound.gametest;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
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
    private static final SpaceId NETHER = new SpaceId("unbound:the_nether");

    // Only the scaling consumer is under test here. No portal or teleport is used.
    void checkScale(GameplayPosition point, BigInteger x, int dx, BigInteger z, int dz) {
        var down = PortalScaling.toNether(point, NETHER);
        var up = PortalScaling.toOverworld(point, NETHER);
        context.assertTrue(down.space().equals(NETHER) && up.space().equals(NETHER)
                        && down.y().equals(point.y()) && up.y().equals(point.y())
                        && scaled(x, dx, down.x(), up.x()) && scaled(z, dz, down.z(), up.z())
                        && point.equals(PortalScaling.toOverworld(down, point.space()))
                        && point.equals(PortalScaling.toNether(up, point.space())),
                "wrong scaling at " + name + " quarters " + dx + "/" + dz);
    }

    private static boolean scaled(BigInteger block, int quarters, LogicalAxis down, LogicalAxis up) {
        var numerator = block.shiftLeft(2).add(BigInteger.valueOf(Math.floorMod(quarters, 4)));
        var remainder = numerator.mod(BigInteger.valueOf(32));
        return down.absoluteBlock().toBigIntegerExact().equals(numerator.shiftRight(5))
                && down.fraction().toBigDecimalExact().compareTo(new BigDecimal(remainder).divide(BigDecimal.valueOf(32))) == 0
                && up.absoluteBlock().toBigIntegerExact().equals(numerator.shiftLeft(1))
                && up.fraction().signum() == 0;
    }

    Path file(String suffix) { return directory.resolve(name + "." + suffix); }

    void copy(GameplayPosition point) throws IOException {
        copy("coordinates", point);
        copy("nether", PortalScaling.toNether(point, NETHER));
    }

    private void copy(String suffix, GameplayPosition point) throws IOException {
        AtomicFiles.write(file(suffix), CoordinateText.command(point) + "\n"
                + CoordinateText.quotedAxis(point, 0) + "\n" + CoordinateText.quotedAxis(point, 1)
                + "\n" + CoordinateText.quotedAxis(point, 2));
    }

    void paste(GameplayPosition expected) throws IOException {
        paste("coordinates", expected);
        paste("nether", PortalScaling.toNether(expected, NETHER));
    }

    private void paste(String suffix, GameplayPosition expected) throws IOException {
        var other = GameplayPosition.blocks(expected.space(), BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);
        var text = AtomicFiles.read(file(suffix)).split("\n", -1);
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
    void terrain(ServerWorld world, boolean upper, int start, boolean verify) throws IOException {
        var palette = new LinkedHashMap<BlockState, Integer>();
        var bytes = new ByteArrayOutputStream();
        // Separate palette keeps the original section evidence byte-comparable.
        var columnPalette = new LinkedHashMap<BlockState, Integer>();
        var columns = new ByteArrayOutputStream();
        var pos = new BlockPos.Mutable();
        var biome = upper ? BiomeKeys.THE_VOID : BiomeKeys.PLAINS;
        GenerationLightBarrier.awaitNeighborhood(world, 0, 0);
        int solid = 0, sampled = 0;
        try (var out = new DataOutputStream(bytes); var spans = new DataOutputStream(columns)) {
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
                    var state = chunk.getBlockState(pos);
                    boolean air = state.isAir();
                    if (air != column.getState(y).isAir())
                        throw new AssertionError("column occupancy mismatch at " + name + " " + pos);
                    int sky = world.getLightLevel(LightType.SKY, pos);
                    int block = world.getLightLevel(LightType.BLOCK, pos);
                    // At (0,0) below the stone floor [start-1,start+3]²,
                    // light travels sideways from the nearest open column.
                    int shade = y < 0 && cx == 0 && cz == 0 ? Math.min(2 - start, start + 4) : 0;
                    if (upper && (sky != 15 - shade || block != 0))
                        throw new AssertionError("wrong void light at " + name + " " + pos
                                + " expected " + (15 - shade) + "/0 actual " + sky + "/" + block);
                    if ((y & 3) == 0 && (!chunk.getBiomeForNoiseGen(cx * 4, y >> 2, cz * 4).matchesKey(biome)
                            || !world.getGeneratorStoredBiome(cx * 4, y >> 2, cz * 4).matchesKey(biome)))
                        throw new AssertionError("wrong column biome at " + name + " " + pos);
                    spans.writeInt(columnPalette.computeIfAbsent(state, ignored -> columnPalette.size()));
                    spans.writeByte(sky * 16 + block);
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
            for (var state : columnPalette.keySet()) spans.writeUTF(state.toString());
        }
        context.assertTrue(upper ? solid == 0 : solid > 0 && solid < sampled, "wrong extension " + name + " solids=" + solid);
        System.out.println("UNBOUND_SIGNED_TERRAIN " + name + " samples=" + sampled + " solids=" + solid);
        compare("terrain", bytes, verify);
        compare("columns", columns, verify);
    }

    private void compare(String suffix, ByteArrayOutputStream bytes, boolean verify) throws IOException {
        var path = file(suffix);
        if (verify) {
            int diff = Arrays.mismatch(java.nio.file.Files.readAllBytes(path), bytes.toByteArray());
            context.assertTrue(diff < 0, suffix + " mismatch at " + name + " byte " + diff);
        } else java.nio.file.Files.write(path, bytes.toByteArray());
    }
}
