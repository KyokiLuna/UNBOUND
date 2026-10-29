package dev.kyoki.unbound.gametest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructurePiece;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.poi.PointOfInterestStorage;

/**
 * An API-level picture of a square of loaded chunks, expressed RELATIVE to the square's physical base corner, so the same logical square
 * seen under two different frames compares equal. Everything is read through vanilla's own getters (loaded blocks, block entities,
 * entities, structure starts, POIs); nothing here uses UNBOUND's NBT translator, so a missed or wrong translation shows up as a difference.
 * It also keeps the raw physical coordinates, to prove the "viewed mid-way" picture is the original shifted by exactly the rebase.
 */
final class Snapshot {
    String blockDigest = "";
    long nonAirBlocks;
    /** Filled by the caller while the square is still loaded (scheduled ticks only exist in the scheduler of loaded chunks). */
    List<String> tickProblems = List.of();
    final TreeMap<String, Long> stateCounts = new TreeMap<>();   // diagnostic: which block states differ when the digest does
    final TreeMap<String, String> blockEntities = new TreeMap<>();   // relative pos -> type + normalised nbt
    final TreeMap<String, String> entities = new TreeMap<>();        // uuid -> type + normalised nbt
    final TreeMap<String, String> structures = new TreeMap<>();      // id@relative chunk -> relative bounding boxes of all pieces
    final TreeSet<String> references = new TreeSet<>();
    final TreeSet<String> pois = new TreeSet<>();
    // raw physical views, for the shifted comparison
    final TreeMap<String, int[]> blockEntityPhysical = new TreeMap<>();
    final TreeMap<String, double[]> entityPhysical = new TreeMap<>();
    final TreeMap<String, int[]> structurePhysical = new TreeMap<>();
    final TreeSet<String> poiPhysical = new TreeSet<>();

    private static final Set<String> VOLATILE = Set.of("Air", "Age", "ForcedAge", "InLove", "LoveCause", "EggLayTime", "FallDistance", "HurtTime", "HurtByTimestamp",
            "DeathTime", "PortalCooldown", "Fire", "OnGround", "Motion", "AbsorptionAmount", "ttl", "Invulnerable_ticks", "TicksSincePollination", "LastGossipDecay", "LastRestock", "LastRestockCheckDayTime", "RestocksToday");

    static Snapshot take(ServerWorld w, int baseChunkX, int baseChunkZ, int size) {
        Snapshot s = new Snapshot();
        int bx = baseChunkX << 4, bz = baseChunkZ << 4;
        MessageDigest md = sha();
        for (int cz = 0; cz < size; cz++) {
            for (int cx = 0; cx < size; cx++) {
                int chx = baseChunkX + cx, chz = baseChunkZ + cz;
                Chunk chunk = w.getChunk(chx, chz, ChunkStatus.FULL, false);
                if (chunk == null) throw new IllegalStateException("chunk " + chx + "," + chz + " is not loaded for the snapshot");
                s.blocks(md, chunk, bx, bz);
                for (Map.Entry<BlockPos, BlockEntity> e : ((net.minecraft.world.chunk.WorldChunk) chunk).getBlockEntities().entrySet()) {
                    BlockPos p = e.getKey();
                    NbtCompound nbt = e.getValue().createNbtWithIdentifyingData();
                    String id = rel(p.getX() - bx, p.getY(), p.getZ() - bz);
                    s.blockEntities.put(id, Registries.BLOCK_ENTITY_TYPE.getId(e.getValue().getType()) + "|" + normalise(nbt, bx, bz));
                    s.blockEntityPhysical.put(id, new int[]{p.getX(), p.getY(), p.getZ()});
                }
                for (Map.Entry<net.minecraft.world.gen.structure.Structure, StructureStart> e : chunk.getStructureStarts().entrySet()) {
                    StructureStart start = e.getValue();
                    if (!start.hasChildren()) continue;
                    String sid = w.getRegistryManager().get(RegistryKeys.STRUCTURE).getId(e.getKey()) + "@" + (start.getPos().x - baseChunkX) + "," + (start.getPos().z - baseChunkZ);
                    StringBuilder sb = new StringBuilder(box(start.getBoundingBox(), bx, bz));
                    for (StructurePiece piece : start.getChildren()) sb.append(';').append(net.minecraft.registry.Registries.STRUCTURE_PIECE.getId(piece.getType())).append(box(piece.getBoundingBox(), bx, bz));
                    s.structures.put(sid, sb.toString());
                    var bb = start.getBoundingBox();
                    s.structurePhysical.put(sid, new int[]{bb.getMinX(), bb.getMinY(), bb.getMinZ(), bb.getMaxX(), bb.getMaxY(), bb.getMaxZ()});
                }
                for (Map.Entry<net.minecraft.world.gen.structure.Structure, it.unimi.dsi.fastutil.longs.LongSet> e : chunk.getStructureReferences().entrySet()) {
                    String sid = w.getRegistryManager().get(RegistryKeys.STRUCTURE).getId(e.getKey()).toString();
                    for (long l : e.getValue()) {
                        ChunkPos rp = new ChunkPos(l);
                        s.references.add(sid + " from " + (chx - baseChunkX) + "," + (chz - baseChunkZ) + " -> " + (rp.x - baseChunkX) + "," + (rp.z - baseChunkZ));
                    }
                }
                w.getPointOfInterestStorage().getInChunk(t -> true, new ChunkPos(chx, chz), PointOfInterestStorage.OccupationStatus.ANY).forEach(poi -> {
                    BlockPos p = poi.getPos();
                    s.pois.add(poi.getType().getKey().map(k -> k.getValue().toString()).orElse("?") + " " + rel(p.getX() - bx, p.getY(), p.getZ() - bz) + " free=" + poi.getFreeTickets());
                    s.poiPhysical.add(p.getX() + "," + p.getY() + "," + p.getZ());
                });
            }
        }
        s.blockDigest = HexFormat.of().formatHex(md.digest());
        Box region = new Box(bx, w.getBottomY(), bz, bx + size * 16.0, w.getTopY(), bz + size * 16.0);
        // Only the sentinels (name-based UUIDs) and leash knots are part of the picture; whatever worldgen or the world itself spawned and moves on its own is not.
        for (Entity e : w.getOtherEntities(null, region, x -> !(x instanceof PlayerEntity) && (x.getUuid().version() == 3 || x instanceof net.minecraft.entity.decoration.LeashKnotEntity))) {
            NbtCompound nbt = new NbtCompound();
            e.saveSelfNbt(nbt);
            String id = e.getUuidAsString();
            s.entities.put(id, Registries.ENTITY_TYPE.getId(e.getType()) + "|" + normalise(nbt, bx, bz));
            s.entityPhysical.put(id, new double[]{e.getX(), e.getY(), e.getZ()});
        }
        return s;
    }

    private void blocks(MessageDigest md, Chunk chunk, int bx, int bz) {
        ChunkSection[] sections = chunk.getSectionArray();
        int minX = chunk.getPos().getStartX(), minZ = chunk.getPos().getStartZ();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty()) continue;
            int y0 = chunk.sectionIndexToCoord(i) << 4;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState st = section.getBlockState(x, y, z);
                if (st.isAir()) continue;
                nonAirBlocks++;
                stateCounts.merge(st.toString(), 1L, Long::sum);
                int raw = Block.getRawIdFromState(st);
                md.update(new byte[]{(byte) ((minX + x - bx) >> 16), (byte) ((minX + x - bx) >> 8), (byte) (minX + x - bx), (byte) ((y0 + y) >> 8), (byte) (y0 + y),
                        (byte) ((minZ + z - bz) >> 16), (byte) ((minZ + z - bz) >> 8), (byte) (minZ + z - bz), (byte) (raw >> 8), (byte) raw});
            }
        }
    }

    // ------------------------------------------------------------------ independent position normaliser (test oracle)

    private static final String[] INT_PREFIXES = {"Sleeping", "Tile", "Bound", "HomePos", "TravelPos", "TreasurePos", "A"};
    private static final String[] XYZ_COMPOUNDS = {"Leash", "BeamTarget", "HivePos", "FlowerPos", "PatrolTarget", "WanderTarget", "ExitPortal", "LodestonePos"};

    /** Subtract the region base from every absolute x/z the vanilla entity/block-entity formats are known to store, round doubles, drop volatile keys. */
    static String normalise(NbtCompound original, int bx, int bz) {
        NbtCompound c = original.copy();
        walk(c, bx, bz);
        return c.toString();
    }

    private static void walk(NbtElement e, int bx, int bz) {
        if (e instanceof NbtCompound c) {
            for (String k : VOLATILE) c.remove(k);
            if (c.contains("Pos", NbtElement.LIST_TYPE) && c.getList("Pos", NbtElement.DOUBLE_TYPE).size() == 3) {
                NbtList l = c.getList("Pos", NbtElement.DOUBLE_TYPE);
                l.set(0, NbtDouble.of(round(l.getDouble(0) - bx))); l.set(1, NbtDouble.of(round(l.getDouble(1)))); l.set(2, NbtDouble.of(round(l.getDouble(2) - bz)));
            }
            for (String p : INT_PREFIXES) {
                String xk = p + "X", zk = p + "Z";
                if (c.contains(xk, NbtElement.NUMBER_TYPE) && c.contains(zk, NbtElement.NUMBER_TYPE)) { c.putInt(xk, c.getInt(xk) - bx); c.putInt(zk, c.getInt(zk) - bz); }
            }
            for (String k : XYZ_COMPOUNDS) {
                if (c.contains(k, NbtElement.COMPOUND_TYPE)) {
                    NbtCompound v = c.getCompound(k);
                    if (v.contains("X", NbtElement.NUMBER_TYPE) && v.contains("Z", NbtElement.NUMBER_TYPE)) { v.putInt("X", v.getInt("X") - bx); v.putInt("Z", v.getInt("Z") - bz); }
                }
            }
            if (c.contains("id", NbtElement.STRING_TYPE) && c.contains("x", NbtElement.NUMBER_TYPE) && c.contains("z", NbtElement.NUMBER_TYPE) && c.contains("y", NbtElement.NUMBER_TYPE)) {
                c.putInt("x", c.getInt("x") - bx); c.putInt("z", c.getInt("z") - bz);
            }
            if (c.contains("pos", NbtElement.INT_ARRAY_TYPE) && c.contains("dimension", NbtElement.STRING_TYPE)) {
                int[] a = c.getIntArray("pos");
                if (a.length == 3) c.putIntArray("pos", new int[]{a[0] - bx, a[1], a[2] - bz});
            }
            for (String key : c.getKeys().toArray(new String[0])) walk(c.get(key), bx, bz);
        } else if (e instanceof NbtList l) {
            // attribute maps serialise in hash order, which differs between a live entity and one reloaded in another JVM
            if (l.size() > 1 && l.get(0) instanceof NbtCompound first && first.contains("Name", NbtElement.STRING_TYPE) && first.contains("Base", NbtElement.NUMBER_TYPE)) {
                List<NbtElement> sorted = new ArrayList<>(l);
                sorted.sort(java.util.Comparator.comparing(x -> ((NbtCompound) x).getString("Name")));
                l.clear(); l.addAll(sorted);
            }
            for (int i = 0; i < l.size(); i++) walk(l.get(i), bx, bz);
        }
    }

    private static double round(double v) { return Math.round(v * 1_000_000.0) / 1_000_000.0; }
    private static String rel(int x, int y, int z) { return x + "," + y + "," + z; }
    private static String box(net.minecraft.util.math.BlockBox b, int bx, int bz) {
        // Y is deliberately not compared (also in shiftDiff): vanilla trims the Y extent of structure pieces lazily, when a neighbouring chunk is placed, so it differs between two
        // looks that have nothing to do with a rebase. X and Z (what a horizontal rebase moves) are exact; vertical rebases are covered on blocks and entities.
        return "[" + (b.getMinX() - bx) + ",_," + (b.getMinZ() - bz) + ".." + (b.getMaxX() - bx) + ",_," + (b.getMaxZ() - bz) + "]";
    }
    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // ------------------------------------------------------------------ persistence (the kill test photographs before the crash and compares after)

    private static String b64(String v) { return Base64.getEncoder().encodeToString(v.getBytes(StandardCharsets.UTF_8)); }
    private static String unb64(String v) { return new String(Base64.getDecoder().decode(v), StandardCharsets.UTF_8); }

    void write(Path file) throws IOException {
        List<String> out = new ArrayList<>();
        out.add("D\t" + blockDigest + "\t" + nonAirBlocks);
        stateCounts.forEach((k, v) -> out.add("BC\t" + v + "\t" + b64(k)));
        blockEntities.forEach((k, v) -> out.add("BE\t" + k + "\t" + b64(v)));
        entities.forEach((k, v) -> out.add("EN\t" + k + "\t" + b64(v)));
        structures.forEach((k, v) -> out.add("ST\t" + k + "\t" + b64(v)));
        references.forEach(v -> out.add("RF\t" + b64(v)));
        pois.forEach(v -> out.add("PO\t" + b64(v)));
        blockEntityPhysical.forEach((k, v) -> out.add("BP\t" + k + "\t" + v[0] + "," + v[1] + "," + v[2]));
        entityPhysical.forEach((k, v) -> out.add("EP\t" + k + "\t" + v[0] + "," + v[1] + "," + v[2]));
        structurePhysical.forEach((k, v) -> out.add("SP\t" + k + "\t" + v[0] + "," + v[1] + "," + v[2] + "," + v[3] + "," + v[4] + "," + v[5]));
        poiPhysical.forEach(v -> out.add("PP\t" + v));
        Files.write(file, out, StandardCharsets.UTF_8);
    }

    static Snapshot read(Path file) throws IOException {
        Snapshot s = new Snapshot();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] t = line.split("\t", 3);
            switch (t[0]) {
                case "D" -> { s.blockDigest = t[1]; s.nonAirBlocks = Long.parseLong(t[2]); }
                case "BC" -> s.stateCounts.put(unb64(t[2]), Long.parseLong(t[1]));
                case "BE" -> s.blockEntities.put(t[1], unb64(t[2]));
                case "EN" -> s.entities.put(t[1], unb64(t[2]));
                case "ST" -> s.structures.put(t[1], unb64(t[2]));
                case "RF" -> s.references.add(unb64(t[1]));
                case "PO" -> s.pois.add(unb64(t[1]));
                case "BP" -> s.blockEntityPhysical.put(t[1], ints(t[2]));
                case "EP" -> s.entityPhysical.put(t[1], doubles(t[2]));
                case "SP" -> s.structurePhysical.put(t[1], ints(t[2]));
                case "PP" -> s.poiPhysical.add(t[1]);
                default -> throw new IOException("bad snapshot line: " + line);
            }
        }
        return s;
    }

    private static int[] ints(String v) { String[] p = v.split(","); int[] a = new int[p.length]; for (int i = 0; i < a.length; i++) a[i] = Integer.parseInt(p[i]); return a; }
    private static double[] doubles(String v) { String[] p = v.split(","); double[] a = new double[p.length]; for (int i = 0; i < a.length; i++) a[i] = Double.parseDouble(p[i]); return a; }

    // ------------------------------------------------------------------ comparison

    /** Differences between two snapshots of the same logical square (empty list = identical). Capped for readable failure messages. */
    /**
     * Same, tolerating two kinds of noise that vanilla produces by itself across a save/reload and that are not position state: entity health (regeneration and
     * damage keep ticking), a bee's hive/flower position (vanilla clears it when it ticks before the hive's chunk has loaded; its translation is checked strictly by the in-JVM tests) and the Y extent of structure boxes (pieces are trimmed when a neighbouring chunk is placed). X and Z of every structure box are still compared.
     */
    List<String> diffLenient(Snapshot o) {
        Snapshot a = copyForLenient(), b = o.copyForLenient();
        return a.diff(b);
    }

    private Snapshot copyForLenient() {
        Snapshot c = new Snapshot();
        c.blockDigest = blockDigest; c.nonAirBlocks = nonAirBlocks; c.stateCounts.putAll(stateCounts);
        c.references.addAll(references); c.pois.addAll(pois);
        blockEntities.forEach((k, v) -> c.blockEntities.put(k, v));
        int[] knots = {0};   // vanilla gives a leash knot a fresh random UUID every time it is loaded
        entities.forEach((k, v) -> c.entities.put(v.startsWith("minecraft:leash_knot|") ? "leash_knot#" + knots[0]++ : k, v.replaceAll("Health:[-0-9.eE]+f", "Health:_").replaceAll("(HivePos|FlowerPos):\\{[^}]*\\},?", "")));
        structures.forEach((k, v) -> c.structures.put(k, v.replaceAll("\\[(-?\\d+),-?\\d+,(-?\\d+)\\.\\.(-?\\d+),-?\\d+,(-?\\d+)\\]", "[$1,_,$2..$3,_,$4]")));
        return c;
    }

    List<String> diff(Snapshot o) {
        List<String> d = new ArrayList<>();
        if (!blockDigest.equals(o.blockDigest) || nonAirBlocks != o.nonAirBlocks) { d.add("blocks differ: " + nonAirBlocks + " vs " + o.nonAirBlocks + " non-air"); stateCounts.forEach((k, v) -> { if (!v.equals(o.stateCounts.get(k))) d.add("  state " + k + ": " + v + " vs " + o.stateCounts.get(k)); }); o.stateCounts.forEach((k, v) -> { if (!stateCounts.containsKey(k)) d.add("  state " + k + ": none vs " + v); }); }
        compare("block entity", blockEntities, o.blockEntities, d);
        compare("entity", entities, o.entities, d);
        compare("structure start", structures, o.structures, d);
        if (!references.equals(o.references)) d.add("structure references differ: " + sym(references, o.references));
        if (!pois.equals(o.pois)) d.add("points of interest differ: " + sym(pois, o.pois));
        return d;
    }

    /** The picture {@code o} took after the frame moved by (dx, dy, dz) physical blocks must be this one shifted by exactly that. */
    List<String> shiftDiff(Snapshot o, int dx, int dy, int dz) {
        List<String> d = new ArrayList<>();
        for (var e : blockEntityPhysical.entrySet()) {
            int[] a = e.getValue(), b = o.blockEntityPhysical.get(e.getKey());
            if (b == null || b[0] != a[0] + dx || b[1] != a[1] + dy || b[2] != a[2] + dz) d.add("block entity " + e.getKey() + " is not shifted by (" + dx + "," + dy + "," + dz + ")");
        }
        for (var e : entityPhysical.entrySet()) {
            double[] a = e.getValue(), b = o.entityPhysical.get(e.getKey());
            if (b == null || Math.abs(b[0] - (a[0] + dx)) > 1e-6 || Math.abs(b[1] - (a[1] + dy)) > 1e-6 || Math.abs(b[2] - (a[2] + dz)) > 1e-6) d.add("entity " + e.getKey() + " is not shifted exactly");
        }
        for (var e : structurePhysical.entrySet()) {
            int[] a = e.getValue(), b = o.structurePhysical.get(e.getKey());
            if (b == null || b[0] != a[0] + dx || b[2] != a[2] + dz || b[3] != a[3] + dx || b[5] != a[5] + dz) d.add("structure " + e.getKey() + " is not shifted exactly");
        }
        TreeSet<String> expectedPoi = new TreeSet<>();
        for (String p : poiPhysical) { String[] t = p.split(","); expectedPoi.add((Integer.parseInt(t[0]) + dx) + "," + (Integer.parseInt(t[1]) + dy) + "," + (Integer.parseInt(t[2]) + dz)); }
        if (!expectedPoi.equals(o.poiPhysical)) d.add("POI positions are not shifted exactly: " + sym(expectedPoi, o.poiPhysical));
        return d.size() > 12 ? new ArrayList<>(d.subList(0, 12)) : d;
    }

    private static void compare(String what, Map<String, String> a, Map<String, String> b, List<String> out) {
        for (var e : a.entrySet()) {
            String other = b.get(e.getKey());
            if (other == null) out.add(what + " " + e.getKey() + " disappeared: " + clip(e.getValue()).substring(0, Math.min(120, e.getValue().length())));
            else if (!other.equals(e.getValue())) out.add(what + " " + e.getKey() + " changed at char " + firstDiff(e.getValue(), other) + ":\n    before ..." + around(e.getValue(), firstDiff(e.getValue(), other)) + "\n    after  ..." + around(other, firstDiff(e.getValue(), other)));
        }
        for (String k : b.keySet()) if (!a.containsKey(k)) out.add(what + " " + k + " appeared: " + b.get(k).substring(0, Math.min(120, b.get(k).length())));
    }

    private static String sym(Set<String> a, Set<String> b) {
        TreeSet<String> onlyA = new TreeSet<>(a), onlyB = new TreeSet<>(b);
        onlyA.removeAll(b); onlyB.removeAll(a);
        return "only before " + clip(onlyA.toString()) + ", only after " + clip(onlyB.toString());
    }

    private static int firstDiff(String a, String b) { int n = Math.min(a.length(), b.length()); int i = 0; while (i < n && a.charAt(i) == b.charAt(i)) i++; return i; }
    private static String around(String s, int at) { return s.substring(Math.max(0, at - 60), Math.min(s.length(), at + 90)); }
    private static String clip(String s) { return s.length() > 400 ? s.substring(0, 400) + "..." : s; }
}
