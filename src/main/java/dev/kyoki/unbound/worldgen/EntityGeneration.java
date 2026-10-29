package dev.kyoki.unbound.worldgen;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

/** Operation-local entity construction randomness; never active for ordinary gameplay or loading saved entities. */
public final class EntityGeneration {
    public enum Stage { FEATURES, POPULATION }
    private static final ThreadLocal<Operation> CURRENT = new ThreadLocal<>();

    private EntityGeneration() { }

    private static final class Operation {
        final GenerationContext context;
        final Stage stage;
        final int blockX, blockZ;
        long entityOrdinal;
        long modifierOrdinal;

        Operation(GenerationContext context, Stage stage, int chunkX, int chunkZ) {
            this.context = Objects.requireNonNull(context);
            this.stage = Objects.requireNonNull(stage);
            blockX = Math.multiplyExact(chunkX, 16);
            blockZ = Math.multiplyExact(chunkZ, 16);
        }

        long seed(Entity entity) {
            long creation = entityOrdinal;
            entityOrdinal = Math.incrementExact(entityOrdinal);
            return seed("entity:" + Registries.ENTITY_TYPE.getId(entity.getType()), creation);
        }

        long modifierSeed(String name) {
            long creation = modifierOrdinal;
            modifierOrdinal = Math.incrementExact(modifierOrdinal);
            return seed("attribute-modifier:" + name, creation);
        }

        private long seed(String kind, long creation) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update("unbound-entity-construction-v1".getBytes(StandardCharsets.UTF_8));
                digest.update(ByteBuffer.allocate(Integer.BYTES + Long.BYTES).putInt(stage.ordinal()).putLong(creation).array());
                digest.update(kind.getBytes(StandardCharsets.UTF_8));
                long salt = ByteBuffer.wrap(digest.digest()).getLong();
                return context.columnSeed(context.worldSeed(), salt, blockX, blockZ);
            } catch (NoSuchAlgorithmException exception) {
                throw new AssertionError("Every Java runtime provides SHA-256", exception);
            }
        }
    }

    public static boolean active() { return CURRENT.get() != null; }

    /** LivingEntity uses three global Math.random calls in its constructor; feature NBT can retain their yaw. */
    public static double constructorDouble(Random random) {
        return active() ? random.nextDouble() : Math.random();
    }

    /** Only the fresh-ID modifier constructor uses this path; explicit gameplay UUIDs remain intact. */
    public static UUID modifierUuid(Random vanilla, String name) {
        Operation operation = CURRENT.get();
        return MathHelper.randomUuid(operation == null ? vanilla : Random.create(operation.modifierSeed(name)));
    }

    public static <T> T call(GenerationContext context, Stage stage, int chunkX, int chunkZ, Supplier<T> action) {
        Operation previous = CURRENT.get();
        CURRENT.set(new Operation(context, stage, chunkX, chunkZ));
        try { return context.call(action); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }

    public static void run(GenerationContext context, Stage stage, int chunkX, int chunkZ, Runnable action) {
        call(context, stage, chunkX, chunkZ, () -> { action.run(); return null; });
    }

    /** Entity.<init> TAIL runs before subclass field initializers, including ItemEntity/Mob RNG consumers. */
    public static void initialize(Entity entity, Random random) {
        Operation operation = CURRENT.get();
        if (operation == null) return;
        random.setSeed(operation.seed(entity));
        entity.setUuid(MathHelper.randomUuid(random));
    }
}
