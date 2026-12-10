package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.util.Objects;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;

/** Completed native-Y stages shared by vertical projections of one exact horizontal frame. */
final class GenerationSourceRepository {
    private static final int CACHE_ENTRIES = 4096;
    private static final long CACHE_BYTES = 32L << 20;
    private static final ConcurrentHashMap<MinecraftServer, Set<WeakReference<DerivedGenerationStore>>> OWNED = new ConcurrentHashMap<>();
    private final LogicalChunkGenerator generator;
    private final GenerationContext context;
    private final GenerationStageWork stages = new GenerationStageWork();
    private final GenerationDemandPins demand = new GenerationDemandPins();
    private final FeatureIsolation.RecipeCache recipes = new FeatureIsolation.RecipeCache(CACHE_ENTRIES, CACHE_BYTES, stages);
    private volatile DerivedGenerationStore store;
    private volatile GenerationRawSource source;
    private final FeatureIsolation.CompletedCache completed = new FeatureIsolation.CompletedCache(
            CACHE_ENTRIES, CACHE_BYTES, stages, () -> store, this::provenDemand);

    GenerationSourceRepository(LogicalChunkGenerator generator, GenerationContext target) {
        this.generator = Objects.requireNonNull(generator);
        if (target.generator() != generator || target.samplingIdentity() != generator.samplingIdentity())
            throw new IllegalArgumentException("Source repository belongs to another generator or sampling lifetime");
        context = generator.context(new FrameState(target.frame().origin(), ExactInteger.ZERO));
    }

    boolean matches(GenerationContext target) {
        return target.generator() == generator && target.samplingIdentity() == context.samplingIdentity()
                && target.frame().origin().equals(context.frame().origin());
    }

    void requireCompatible(GenerationContext target) {
        if (!matches(target)) throw new IllegalArgumentException("Source repository belongs to another exact horizontal frame");
    }

    GenerationContext context() { return context; }
    GenerationStageWork stages() { return stages; }
    GenerationDemandPins demand() { return demand; }
    FeatureIsolation.RecipeCache recipes() { return recipes; }
    FeatureIsolation.CompletedCache completed() { return completed; }

    private GenerationDemandPins provenDemand() {
        var present = source;
        return present == null ? null : present.provenDemand();
    }

    GenerationRawSource source(ServerWorld world) {
        if (!generator.owns(Objects.requireNonNull(world)))
            throw new IllegalArgumentException("Source repository belongs to another live world");
        GenerationRawSource present = source;
        if (present != null) return present;
        synchronized (this) {
            present = source;
            if (present == null) {
                try {
                    var created = new DerivedGenerationStore(context,
                            world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME),
                            net.minecraft.structure.StructureContext.from(world));
                    var owned = OWNED.computeIfAbsent(world.getServer(), ignored -> ConcurrentHashMap.newKeySet());
                    owned.removeIf(reference -> reference.get() == null);
                    owned.add(new WeakReference<>(created));
                    store = created;
                    var band = generator.generationBand();
                    boolean rememberedNativeInputs = world.getBottomY() == band.getBottomY() && world.getHeight() == band.getHeight();
                    // Native-height carve admission can remember unspilled inputs. Projected snapshots
                    // have independent admission and must not promote feature recipes on CARVERS cache misses.
                    source = present = new GenerationRawSource(generator, world, context, stages,
                            rememberedNativeInputs ? recipes::center : ignored -> null, created, rememberedNativeInputs ? null : demand);
                } catch (IOException failed) { throw new UncheckedIOException("Cannot create private generation stage store", failed); }
            }
        }
        return present;
    }

    /** Native chunk shutdown has drained its futures before SERVER_STOPPED retires derived data. */
    static void close(MinecraftServer server) {
        var stores = OWNED.remove(server);
        if (stores == null) return;
        for (var reference : stores) {
            var owned = reference.get();
            if (owned == null) continue;
            try { owned.close(); }
            catch (IOException failed) {
                dev.kyoki.unbound.Unbound.LOGGER.error("Cannot retire disposable generation stage store", failed);
            }
        }
    }
}
