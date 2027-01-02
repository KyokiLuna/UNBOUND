package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.InitializedDarkSky;
import dev.kyoki.unbound.pager.mc.NbtPayload;
import dev.kyoki.unbound.worldgen.mixin.LightByteArrayAccess;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.TreeMap;
import net.minecraft.nbt.NbtByte;
import net.minecraft.nbt.NbtByteArray;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.scanner.NbtScanner;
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
import net.minecraft.world.chunk.ChunkNibbleArray;

/** Persist native effective light independently of sparse section allocation. Does not change live light storage. */
public final class GenerationLightSerialization {
    private static final byte[] DARK_BYTES = new byte[ChunkNibbleArray.BYTES_LENGTH];
    private static final byte[] FULL_BYTES = new byte[ChunkNibbleArray.BYTES_LENGTH];
    static { Arrays.fill(FULL_BYTES, (byte)0xff); }

    private GenerationLightSerialization() { }

    /**
     * After the serializer has excluded native zero layers, avoid expanding the
     * queued or published layer in place. Return true only after writing its tag.
     * Keep the raw value here. Canonicalization still resolves effective sky later.
     */
    public static boolean writeUniform(NbtCompound section, String key, ChunkNibbleArray layer) {
        // Explicit black SKY must be serialized, unlike vanilla's missing zero layer.
        // Asking for the backing bytes here would also expand the live column.
        if (layer instanceof InitializedDarkSky dark && dark.isCompactDark()) {
            section.put(key, new UniformTag(DARK_BYTES));
            return true;
        }
        if (layer.getClass() != ChunkNibbleArray.class || !layer.isArrayUninitialized() || layer.isUninitialized())
            return false;
        if (layer.isUninitialized(15)) section.put(key, new UniformTag(FULL_BYTES));
        else section.putByteArray(key, layer.copy().asByteArray());
        return true;
    }

    /** Queue the same layer in vanilla's uniform format, including zeros replacing older light. */
    public static ChunkNibbleArray compactImported(ChunkNibbleArray layer) {
        if (layer.getClass() != ChunkNibbleArray.class || layer.isArrayUninitialized()) return layer;
        byte[] bytes = layer.asByteArray();
        if (bytes[0] == 0 && Arrays.equals(bytes, DARK_BYTES)) return new ChunkNibbleArray();
        if (bytes[0] == (byte)0xff && Arrays.equals(bytes, FULL_BYTES)) return new ChunkNibbleArray(15);
        return layer;
    }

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
            if (!section.contains("BlockLight")) section.put("BlockLight", new UniformTag(DARK_BYTES));
            if (hasSkyLight) section.put("SkyLight", skyTag(sky, chunk.getPos(), y));
        }
        NbtList ordered = new NbtList(); sections.values().forEach(ordered::add); nbt.put("sections", ordered);
    }

    private static NbtByteArray skyTag(ChunkLightingView sky, ChunkPos chunk, int section) {
        if (!(sky instanceof ChunkSkyLightProvider nativeSky))
            return new NbtByteArray(sampled(sky, chunk, section));
        var published = publishedSky(nativeSky, chunk, section);
        if (published.uniform(15)) return new UniformTag(FULL_BYTES);
        if (published.uniform(0)) return new UniformTag(DARK_BYTES);
        return new NbtByteArray(published.copyBytes());
    }

    /** Only this private array subclass has known copy-on-write behavior. */
    public static boolean isUniformLightTag(NbtElement tag) {
        return tag instanceof UniformTag;
    }

    /**
     * Each section owns its tag. While queued, constant layers share the read-only bytes.
     * In 1.20.1 add/remove/clear replace the array. The two in-place setters, the raw
     * accessor, the scanner and arbitrary DataOutput sinks must detach before use.
     */
    private static final class UniformTag extends NbtByteArray {
        UniformTag(byte[] constant) { super(constant); }

        private static boolean shared(byte[] bytes) {
            return bytes == DARK_BYTES || bytes == FULL_BYTES;
        }

        private synchronized void detach() {
            byte[] bytes = super.getByteArray();
            if (shared(bytes)) ((LightByteArrayAccess)(Object)this).unbound$ownLightBytes(bytes.clone());
        }

        @Override public NbtElement copy() {
            byte[] bytes = super.getByteArray();
            return shared(bytes) ? new UniformTag(bytes) : super.copy();
        }
        @Override public byte[] getByteArray() { detach(); return super.getByteArray(); }
        @Override public NbtByte set(int i, NbtByte value) { detach(); return super.set(i, value); }
        @Override public boolean setElement(int i, NbtElement value) { detach(); return super.setElement(i, value); }
        @Override public NbtScanner.Result doAccept(NbtScanner scanner) { detach(); return super.doAccept(scanner); }
        @Override public void write(DataOutput output) throws IOException {
            // A general DataOutput may mutate or retain the array. Only the
            // pager's closed compression path can borrow the shared bytes.
            if (!NbtPayload.ownsOutput(output)) detach();
            super.write(output);
        }
    }

    private static ChunkNibbleArray publishedBlock(ChunkBlockLightProvider block, ChunkPos chunk, int section) {
        ChunkToNibbleArrayMap<?> published = block.lightStorage.uncachedStorage;
        return published.get(ChunkSectionPos.asLong(chunk.x, section, chunk.z));
    }

    /** Independently owned effective published values; queued arrays never substitute for the current field. */
    public static byte[] effectiveSection(ChunkLightingView view, LightType type, ChunkPos chunk, int section) {
        if (type == LightType.BLOCK && view.getClass() == ChunkBlockLightProvider.class) {
            var data = publishedBlock((ChunkBlockLightProvider)view, chunk, section);
            return data == null ? new byte[2048] : data.copy().asByteArray();
        }
        if (type == LightType.SKY && view instanceof ChunkSkyLightProvider sky)
            return publishedSky(sky, chunk, section).copyBytes();
        return sampled(view, chunk, section);
    }

    /** Private snapshot only. Uniform values need no byte storage until they enter a live provider. */
    static ChunkNibbleArray snapshotSection(ChunkLightingView view, LightType type, ChunkPos chunk, int section) {
        if (type == LightType.BLOCK && view.getClass() == ChunkBlockLightProvider.class) {
            var data = publishedBlock((ChunkBlockLightProvider)view, chunk, section);
            if (data == null) return new ChunkNibbleArray();
            if (data.getClass() == ChunkNibbleArray.class) return snapshotCopy(data);
            return new ChunkNibbleArray(data.copy().asByteArray());
        }
        if (type == LightType.SKY && view instanceof ChunkSkyLightProvider sky) {
            var data = publishedSky(sky, chunk, section);
            if (data.layer.getClass() == ChunkNibbleArray.class && (!data.repeatedBottom || data.layer.isArrayUninitialized()))
                return snapshotCopy(data.layer);
            return new ChunkNibbleArray(data.copyBytes());
        }
        return new ChunkNibbleArray(sampled(view, chunk, section));
    }

    private static ChunkNibbleArray snapshotCopy(ChunkNibbleArray data) {
        var compact = compactImported(data);
        return compact == data ? data.copy() : compact;
    }

    private static final PublishedSky FULL_SKY = new PublishedSky(new ChunkNibbleArray(15), false);
    private static final PublishedSky DARK_SKY = new PublishedSky(new ChunkNibbleArray(), false);

    /** A borrowed read view of one published section, independent of native queued imports. */
    static final class PublishedSky {
        private final ChunkNibbleArray layer;
        private final boolean repeatedBottom;

        private PublishedSky(ChunkNibbleArray layer, boolean repeatedBottom) {
            this.layer = layer;
            this.repeatedBottom = repeatedBottom;
        }

        int get(int x, int y, int z) {
            return layer.get(x, repeatedBottom ? 0 : y, z);
        }

        boolean uniform(int level) {
            return layer.getClass() == ChunkNibbleArray.class && layer.isUninitialized(level);
        }

        byte[] copyBytes() {
            byte[] owned = layer.copy().asByteArray();
            if (repeatedBottom) {
                for (int y = 1; y < 16; y++) System.arraycopy(owned, 0, owned, y * 128, 128);
            }
            return owned;
        }
    }

    static PublishedSky publishedSky(ChunkSkyLightProvider sky, ChunkPos chunk, int section) {
        long at = ChunkSectionPos.asLong(chunk.x, section, chunk.z);
        if (!dev.kyoki.unbound.pager.mc.CanonicalSkyDomain.allowsSection(sky.lightStorage, at)) return DARK_SKY;
        // Resolve the effective native field once. SkyLightStorage#getLight checks its upper
        // column override before the array and inherits the first Y row across sparse gaps.
        var published = sky.lightStorage.uncachedStorage;
        int top = published.columnToTopSection.get(ChunkSectionPos.withZeroY(at));
        if (top == published.minSectionY || section >= top) return FULL_SKY;
        var layer = published.get(at);
        if (layer != null) return new PublishedSky(layer, false);
        while (++section < top) {
            layer = published.get(ChunkSectionPos.asLong(chunk.x, section, chunk.z));
            if (layer != null) return new PublishedSky(layer, true);
        }
        return FULL_SKY;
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
}
