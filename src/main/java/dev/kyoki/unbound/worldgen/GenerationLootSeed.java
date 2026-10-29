package dev.kyoki.unbound.worldgen;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Stable logical identity for the known fresh-generation loot call sites whose vanilla seed is a packed position. */
public final class GenerationLootSeed {
    private GenerationLootSeed() { }

    public static long position(Identifier table, BlockPos pos, long vanillaSeed) {
        GenerationContext context = GenerationContext.current();
        if (context == null || !EntityGeneration.active()) return vanillaSeed;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("unbound-generation-position-loot-v1:".getBytes(StandardCharsets.UTF_8));
            long salt = ByteBuffer.wrap(digest.digest(table.toString().getBytes(StandardCharsets.UTF_8))).getLong();
            return context.seed(context.worldSeed(), salt, pos.getX(), pos.getY(), pos.getZ());
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("Every Java runtime provides SHA-256", exception);
        }
    }
}
