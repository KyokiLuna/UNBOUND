package dev.kyoki.unbound.gametest;

import dev.kyoki.unbound.state.PositionShifter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.chunk.Chunk;

/** Test-only stage evidence. Inactive except for the bounded diagnostic fixture. */
public final class GenerationStageProbe {
    private record Target(ServerWorld world, int x, int z, String label) { }
    private static volatile Target[] targets = new Target[0];
    private GenerationStageProbe() { }
    static void arm(ServerWorld a, int ax, int az, ServerWorld b, int bx, int bz) {
        targets = new Target[]{new Target(a, ax, az, "a"), new Target(b, bx, bz, "b")};
    }
    static void stop() { targets = new Target[0]; }
    public static void capture(String stage, ServerWorld world, Chunk chunk) {
        if (dev.kyoki.unbound.worldgen.GenerationRawSource.active()) return;
        for (Target target : targets) {
            int x = chunk.getPos().x, z = chunk.getPos().z;
            if (target.world() != world || Math.abs(x - target.x()) > 1 || Math.abs(z - target.z()) > 1) continue;
            NbtCompound nbt = ChunkSerializer.serialize(world, chunk);
            PositionShifter.shiftChunk(nbt, Math.multiplyExact(-x, 16), Math.multiplyExact(-z, 16));
            nbt.remove("LastUpdate"); nbt.remove("InhabitedTime");
            try {
                Path directory = Path.of("generation-probe", stage, (x - target.x()) + "," + (z - target.z()));
                Files.createDirectories(directory);
                Files.writeString(directory.resolve(target.label() + ".snbt"), nbt.toString());
                synchronized (GenerationStageProbe.class) {
                    Files.writeString(Path.of("generation-probe", "order.txt"), target.label() + " " + stage + " "
                            + (x - target.x()) + "," + (z - target.z()) + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                }
                if (stage.equals("carvers") && x == target.x() && z == target.z()) {
                    var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                    var source = new dev.kyoki.unbound.worldgen.GenerationRawSource(generator, world, generator.capture());
                    Chunk independent = source.snapshot(x, z).instantiate();
                    NbtCompound expected = ChunkSerializer.serialize(world, independent);
                    PositionShifter.shiftChunk(expected, Math.multiplyExact(-x, 16), Math.multiplyExact(-z, 16));
                    expected.remove("LastUpdate"); expected.remove("InhabitedTime");
                    Path oracle = Path.of("generation-probe", "canonical-source", "0,0");
                    Files.createDirectories(oracle);
                    Files.writeString(oracle.resolve(target.label() + ".snbt"), expected.toString());
                    // Both clone paths repack palettes in cell order. Compare the native input through that same
                    // lossless clone representation, retaining all blocks/biomes/queues/structures and entity NBT.
                    var nativeCopy = dev.kyoki.unbound.worldgen.GenerationChunkSnapshot.capture((net.minecraft.world.chunk.ProtoChunk)chunk,
                            world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME), net.minecraft.structure.StructureContext.from(world)).instantiate();
                    NbtCompound canonicalNative = ChunkSerializer.serialize(world, nativeCopy);
                    PositionShifter.shiftChunk(canonicalNative, Math.multiplyExact(-x, 16), Math.multiplyExact(-z, 16));
                    canonicalNative.remove("LastUpdate"); canonicalNative.remove("InhabitedTime");
                    Path nativeDir = Path.of("generation-probe", "canonical-native", "0,0");
                    Files.createDirectories(nativeDir);
                    Files.writeString(nativeDir.resolve(target.label() + ".snbt"), canonicalNative.toString());
                    if (!canonicalNative.equals(expected)) {
                        var different = new java.util.ArrayList<String>();
                        for (String key : canonicalNative.getKeys()) if (!java.util.Objects.equals(canonicalNative.get(key), expected.get(key))) different.add(key);
                        throw new IllegalStateException("Independent CARVERS factory differs from native generation for " + target.label() + ": " + different);
                    }
                }
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
    }
}
