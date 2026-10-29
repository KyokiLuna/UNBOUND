package dev.kyoki.unbound.worldgen;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.registry.Registries;
import net.minecraft.structure.ShiftableStructurePiece;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.Vec3i;

/** Stable complete-footprint geometry for independent private feature owners. */
public final class GenerationStructureGeometry {
    private GenerationStructureGeometry() { }

    /**
     * ShiftableStructurePiece.java:54-66 already loops over its complete X/Z footprint, but line57 clips the
     * average to whichever chunk owns this FEATURES call. Private owners must all derive the same HPos/BB.
     * Its minimum-height variant (77-88) already samples the complete footprint; its owner-local jitter is handled below.
     */
    public static boolean acceptsColumn(BlockBox ownerBox, Vec3i column) {
        return EntityGeneration.active() || ownerBox.contains(column);
    }

    /**
     * DesertTempleGenerator.java:59 is the sole source caller, passing -random.nextInt(3). Keep that draw's
     * consumption and native [-2,0] range, but derive its value from this piece rather than its feature owner.
     */
    public static int minimumOffset(ShiftableStructurePiece piece, int original) {
        GenerationContext context = GenerationContext.current();
        if (!EntityGeneration.active() || context == null) return original;
        if (original < -2 || original > 0) throw new IllegalArgumentException("Unknown generation minimum-height offset");
        try {
            String type = Registries.STRUCTURE_PIECE.getId(piece.getType()).toString();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("unbound-structure-height-v1:".getBytes(StandardCharsets.UTF_8));
            long salt = ByteBuffer.wrap(digest.digest(type.getBytes(StandardCharsets.UTF_8))).getLong();
            BlockBox bounds = piece.getBoundingBox();
            return -Random.create(context.columnSeed(context.worldSeed(), salt, bounds.getMinX(), bounds.getMinZ())).nextInt(3);
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("Every Java runtime provides SHA-256", exception);
        }
    }
}
