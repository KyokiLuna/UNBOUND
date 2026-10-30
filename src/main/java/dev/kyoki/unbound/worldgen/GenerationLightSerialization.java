package dev.kyoki.unbound.worldgen;

import java.util.TreeMap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.chunk.light.LightingProvider;

/** Persist native effective light independently of sparse section allocation. Does not change live light storage. */
public final class GenerationLightSerialization {
    private GenerationLightSerialization() { }

    public static void canonicalize(boolean logical, boolean hasSkyLight, LightingProvider lighting, Chunk chunk, NbtCompound nbt) {
        if (!logical || !chunk.isLightOn() || !nbt.getBoolean("isLightOn")) return;
        var sections = new TreeMap<Integer, NbtCompound>();
        for (NbtElement element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            NbtCompound section = (NbtCompound) element;
            if (sections.putIfAbsent((int) section.getByte("Y"), section) != null)
                throw new IllegalStateException("Native serializer emitted duplicate section coordinates");
        }
        ChunkLightingView sky = lighting.get(LightType.SKY);
        var position = new BlockPos.Mutable();
        for (int y = lighting.getBottomY(); y < lighting.getTopY(); y++) {
            if (y < Byte.MIN_VALUE || y > Byte.MAX_VALUE)
                throw new IllegalStateException("Native light section does not fit its serialized coordinate");
            NbtCompound section = sections.get(y);
            if (section == null) {
                section = new NbtCompound(); section.putByte("Y", (byte) y); sections.put(y, section);
            }
            // ChunkSerializer:247-251 omits null or uniform-default-zero layers. BlockLightStorage:23-28
            // returns zero for null; ChunkNibbleArray:67-74,167-168 supplies zero for the other omission case.
            if (!section.contains("BlockLight")) section.putByteArray("BlockLight", new byte[2048]);
            if (hasSkyLight && !section.contains("SkyLight"))
                section.putByteArray("SkyLight", sparseSky(sky, chunk, y, position));
        }
        NbtList ordered = new NbtList(); sections.values().forEach(ordered::add); nbt.put("sections", ordered);
    }

    private static byte[] sparseSky(ChunkLightingView sky, Chunk chunk, int section, BlockPos.Mutable position) {
        byte[] result = new byte[2048];
        // SkyLightStorage.getLight:28-50 removes local Y before seeking the next upper layer.
        // A missing/omitted layer therefore has one actual native XZ row repeated through its sixteen Ys.
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            position.set(chunk.getPos().getStartX() + x, section * 16, chunk.getPos().getStartZ() + z);
            int value = sky.getLightLevel(position), index = z * 16 + x;
            result[index / 2] |= (byte) (value << ((index & 1) * 4));
        }
        for (int y = 1; y < 16; y++) System.arraycopy(result, 0, result, y * 128, 128);
        return result;
    }
}
