package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.LiveFrame;
import dev.kyoki.unbound.frame.StorageTranslation;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.Stratum;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

/**
 * Conservative proof of regenerable VOID data. NBT shapes come from ChunkSerializer.java:207-296,
 * EntityChunkDataAccess.java:105-108 and SerializingRegionBasedStorage.java:160-180 (Yarn 1.20.1+build.10).
 * Unknown data always persists. Ordinary terrain is deliberately outside this proof.
 */
public final class PristineVoidChunk {
    private static final Map<LiveFrame, GeneratorInfo> GENERATORS = new WeakHashMap<>();
    private static final Set<String> ROOT = Set.of("DataVersion", "xPos", "yPos", "zPos", "LastUpdate", "InhabitedTime", "Status",
            "sections", "isLightOn", "block_entities", "entities", "block_ticks", "fluid_ticks", "PostProcessing", "Heightmaps", "structures", "CarvingMasks", StorageTranslation.STAMP);
    private static final Set<String> SECTION = Set.of("Y", "block_states", "biomes", "BlockLight", "SkyLight");
    private static final Set<String> HEIGHTMAPS = Set.of("OCEAN_FLOOR", "WORLD_SURFACE", "MOTION_BLOCKING", "MOTION_BLOCKING_NO_LEAVES");

    private PristineVoidChunk() { }

    public record GeneratorInfo(int version, int bottomY, int topY, Stratum stratum) {
        public GeneratorInfo(int version, int bottomY, int topY) { this(version, bottomY, topY, Stratum.VANILLA); }
        public GeneratorInfo {
            if (version < 0 || bottomY < -FrameConstants.Y_WINDOW_HALF_BLOCKS || topY > FrameConstants.Y_WINDOW_HALF_BLOCKS
                    || bottomY >= topY || Math.floorMod(bottomY, 16) != 0 || Math.floorMod(topY, 16) != 0)
                throw new IllegalArgumentException("Invalid logical generator window");
        }
    }

    /** Only the real logical generator's bind path registers a live frame; another server lifetime has another frame identity. */
    public static synchronized void registerGenerator(LiveFrame frame, int version, int bottomY, int topY) {
        if (frame == null) throw new IllegalArgumentException("Frame must be open before generator binding");
        registerGenerator(frame, version, bottomY, topY, Stratum.VANILLA);
    }

    public static synchronized void registerGenerator(LiveFrame frame, int version, int bottomY, int topY, Stratum stratum) {
        if (frame == null) throw new IllegalArgumentException("Frame must be open before generator binding");
        GENERATORS.put(frame, new GeneratorInfo(version, bottomY, topY, java.util.Objects.requireNonNull(stratum)));
    }

    static synchronized GeneratorInfo generator(LiveFrame frame) { return GENERATORS.get(frame); }

    public static boolean canElide(StorageTranslation.Kind kind, NbtCompound nbt, FrameState frame, int payloadVersion, GeneratorInfo generator) {
        if (frame.yPageOffset() != 0 || generator == null || generator.version() != UnboundStorage.WORLDGEN_VERSION || payloadVersion != generator.version()
                || generator.stratum().physicalBand(frame.ySector(), generator.bottomY(), generator.topY()).isPresent()
                || !nbt.contains("DataVersion", NbtElement.INT_TYPE)
                || nbt.getInt("DataVersion") != SharedConstants.getGameVersion().getSaveVersion().getId()
                || !validStamp(nbt)) return false;
        return switch (kind) {
            case REGION -> region(nbt, generator);
            case ENTITIES -> only(nbt, Set.of("DataVersion", "Position", "Entities", StorageTranslation.STAMP))
                    && nbt.contains("Position", NbtElement.INT_ARRAY_TYPE) && nbt.getIntArray("Position").length == 2
                    && emptyList(nbt, "Entities", NbtElement.COMPOUND_TYPE, true);
            case POI -> poi(nbt, generator);
        };
    }

    private static boolean region(NbtCompound nbt, GeneratorInfo generator) {
        if (!only(nbt, ROOT) || !nbt.contains("xPos", NbtElement.INT_TYPE) || !nbt.contains("zPos", NbtElement.INT_TYPE)
                || !nbt.contains("yPos", NbtElement.INT_TYPE) || nbt.getInt("yPos") != generator.bottomY() / 16
                || !nbt.contains("LastUpdate", NbtElement.LONG_TYPE) || !nbt.contains("InhabitedTime", NbtElement.LONG_TYPE)
                || nbt.getLong("InhabitedTime") != 0 || !nbt.contains("Status", NbtElement.STRING_TYPE) || !nbt.getString("Status").equals("minecraft:full")
                || !nbt.contains("isLightOn", NbtElement.BYTE_TYPE) || !nbt.getBoolean("isLightOn")
                || !emptyList(nbt, "block_entities", NbtElement.COMPOUND_TYPE, true) || !emptyList(nbt, "entities", NbtElement.COMPOUND_TYPE, false)
                || !emptyList(nbt, "block_ticks", NbtElement.COMPOUND_TYPE, true) || !emptyList(nbt, "fluid_ticks", NbtElement.COMPOUND_TYPE, true)
                || (nbt.contains("CarvingMasks") && (!(nbt.get("CarvingMasks") instanceof NbtCompound masks) || !masks.isEmpty()))) return false;
        if (!(nbt.get("structures") instanceof NbtCompound structures) || !structures.getKeys().equals(Set.of("starts", "References"))
                || !(structures.get("starts") instanceof NbtCompound starts) || !starts.isEmpty()
                || !(structures.get("References") instanceof NbtCompound references) || !references.isEmpty()) return false;
        if (!(nbt.get("Heightmaps") instanceof NbtCompound maps) || !maps.getKeys().equals(HEIGHTMAPS)) return false;
        int height = generator.topY() - generator.bottomY(), bits = 32 - Integer.numberOfLeadingZeros(height);
        int expectedLongs = (256 + 64 / bits - 1) / (64 / bits);
        for (String key : maps.getKeys()) {
            if (!maps.contains(key, NbtElement.LONG_ARRAY_TYPE) || maps.getLongArray(key).length != expectedLongs || !zero(maps.getLongArray(key))) return false;
        }
        int sectionCount = height / 16;
        if (!(nbt.get("PostProcessing") instanceof NbtList post) || post.size() != sectionCount) return false;
        for (NbtElement e : post) if (!(e instanceof NbtList list) || !list.isEmpty()) return false;
        if (!(nbt.get("sections") instanceof NbtList sections) || sections.isEmpty()) return false;
        boolean[] seen = new boolean[sectionCount];
        for (NbtElement e : sections) {
            if (!(e instanceof NbtCompound section) || !only(section, SECTION) || !section.contains("Y", NbtElement.BYTE_TYPE)) return false;
            int index = section.getByte("Y") - generator.bottomY() / 16;
            boolean content = index >= 0 && index < sectionCount;
            if (!content && (index < -1 || index > sectionCount || section.contains("block_states") || section.contains("biomes"))) return false;
            if (!light(section, "BlockLight", (byte) 0) || !skyLight(section, content)) return false;
            if (!content) continue;
            if (seen[index] || !air(section.get("block_states")) || !voidBiome(section.get("biomes"))) return false;
            seen[index] = true;
        }
        for (boolean present : seen) if (!present) return false;
        return true;
    }

    private static boolean air(NbtElement e) {
        if (!(e instanceof NbtCompound states) || !paletteContainer(states)
                || !(states.get("palette") instanceof NbtList palette) || palette.size() != 1
                || !(palette.get(0) instanceof NbtCompound block)) return false;
        return block.getKeys().equals(Set.of("Name")) && block.contains("Name", NbtElement.STRING_TYPE) && block.getString("Name").equals("minecraft:air");
    }

    private static boolean voidBiome(NbtElement e) {
        return e instanceof NbtCompound biomes && paletteContainer(biomes) && biomes.get("palette") instanceof NbtList palette
                && palette.size() == 1 && palette.get(0).getType() == NbtElement.STRING_TYPE && palette.getString(0).equals("minecraft:the_void");
    }

    private static boolean paletteContainer(NbtCompound nbt) {
        return only(nbt, Set.of("palette", "data")) && (!nbt.contains("data")
                || nbt.contains("data", NbtElement.LONG_ARRAY_TYPE) && nbt.getLongArray("data").length == 0);
    }

    private static boolean poi(NbtCompound nbt, GeneratorInfo generator) {
        if (!only(nbt, Set.of("DataVersion", "Sections", StorageTranslation.STAMP)) || !(nbt.get("Sections") instanceof NbtCompound sections)) return false;
        for (String key : sections.getKeys()) {
            int y;
            try { y = Integer.parseInt(key); } catch (NumberFormatException e) { return false; }
            if (!Integer.toString(y).equals(key) || y < generator.bottomY() / 16 || y >= generator.topY() / 16
                    || !(sections.get(key) instanceof NbtCompound section) || !only(section, Set.of("Valid", "Records"))
                    || section.contains("Valid") && !section.contains("Valid", NbtElement.BYTE_TYPE)
                    || !emptyList(section, "Records", NbtElement.COMPOUND_TYPE, true)) return false;
        }
        return true;
    }

    private static boolean validStamp(NbtCompound nbt) {
        return !nbt.contains(StorageTranslation.STAMP) || nbt.contains(StorageTranslation.STAMP, NbtElement.INT_ARRAY_TYPE)
                && nbt.getIntArray(StorageTranslation.STAMP).length == 2;
    }

    private static boolean emptyList(NbtCompound nbt, String key, byte heldType, boolean required) {
        if (!nbt.contains(key)) return !required;
        return nbt.get(key) instanceof NbtList list && list.isEmpty() && (list.getHeldType() == NbtElement.END_TYPE || list.getHeldType() == heldType);
    }

    private static boolean skyLight(NbtCompound section, boolean content) {
        if (!section.contains("SkyLight")) return true;
        return light(section, "SkyLight", (byte) -1) || !content && light(section, "SkyLight", (byte) 0);
    }

    private static boolean light(NbtCompound section, String key, byte value) {
        if (!section.contains(key)) return true;
        if (!section.contains(key, NbtElement.BYTE_ARRAY_TYPE)) return false;
        byte[] data = section.getByteArray(key);
        if (data.length != 2048) return false;
        for (byte b : data) if (b != value) return false;
        return true;
    }

    private static boolean only(NbtCompound nbt, Set<String> keys) { return keys.containsAll(nbt.getKeys()); }
    private static boolean zero(long[] data) { for (long l : data) if (l != 0) return false; return true; }
}
