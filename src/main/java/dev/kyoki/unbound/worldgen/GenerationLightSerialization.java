package dev.kyoki.unbound.worldgen;

import java.util.TreeMap;
import java.util.Arrays;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.chunk.light.LightingProvider;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import net.minecraft.world.chunk.light.ChunkBlockLightProvider;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.SkyLightStorage;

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
            if (hasSkyLight) section.putByteArray("SkyLight", effectiveSection(sky, LightType.SKY, chunk.getPos(), y));
        }
        NbtList ordered = new NbtList(); sections.values().forEach(ordered::add); nbt.put("sections", ordered);
    }

    /** Independently owned effective published values; queued arrays never substitute for the current field. */
    public static byte[] effectiveSection(ChunkLightingView view, LightType type, ChunkPos chunk, int section) {
        if (type == LightType.BLOCK && view.getClass() == ChunkBlockLightProvider.class) {
            var nativeBlock = (ChunkBlockLightProvider)view;
            ChunkToNibbleArrayMap<?> published = nativeBlock.lightStorage.uncachedStorage;
            var data = published.get(ChunkSectionPos.asLong(chunk.x, section, chunk.z));
            return data == null ? new byte[2048] : data.copy().asByteArray();
        }
        if (type == LightType.SKY) return effectiveSky(view, chunk, section);
        return sampled(view, chunk, section);
    }

    private static byte[] effectiveSky(ChunkLightingView sky, ChunkPos chunk, int section) {
        if (sky instanceof ChunkSkyLightProvider nativeSky) {
            long at = ChunkSectionPos.asLong(chunk.x, section, chunk.z);
            if (!dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.allowsSection(nativeSky.lightStorage, at)) return new byte[2048];
            // SkyLightStorage:28-50 reads this published map, never queued getLightSection data.
            var published = nativeSky.lightStorage.uncachedStorage;
            int top = published.columnToTopSection.get(ChunkSectionPos.withZeroY(at));
            if (top == published.minSectionY || section >= top) return fullSky();
            var layer = published.get(at);
            if (layer != null) return layer.copy().asByteArray();
            // Missing sections inherit only the first Y row of the first published layer above.
            while (++section < top) {
                layer = published.get(ChunkSectionPos.asLong(chunk.x, section, chunk.z));
                if (layer != null) {
                    byte[] row = layer.copy().asByteArray(), result = new byte[2048];
                    for (int y = 0; y < 16; y++) System.arraycopy(row, 0, result, y * 128, 128);
                    return result;
                }
            }
            return fullSky();
        }
        return sampled(sky, chunk, section);
    }

    private static byte[] sampled(ChunkLightingView light, ChunkPos chunk, int section) {
        byte[] result = new byte[2048];
        var position = new BlockPos.Mutable();
        // SkyLightStorage.getLight:28-50 checks its upper-column override BEFORE any stored array.
        // Even a present array may contain stale bytes hidden by that native effective-light rule.
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            position.set(chunk.getStartX() + x, section * 16 + y, chunk.getStartZ() + z);
            int value = light.getLightLevel(position), index = y * 256 + z * 16 + x;
            result[index / 2] |= (byte) (value << ((index & 1) * 4));
        }
        return result;
    }

    private static byte[] fullSky() {
        byte[] result = new byte[2048];
        Arrays.fill(result, (byte)0xff);
        return result;
    }
}
