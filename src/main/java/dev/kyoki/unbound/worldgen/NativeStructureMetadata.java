package dev.kyoki.unbound.worldgen;

import java.util.Objects;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;

/** Exact native decoration prefixes used only to finish independently owned structure-piece metadata. */
public final class NativeStructureMetadata {
    private record Scope(GenerationContext context, ChunkGenerator generator, StructureWorldAccess world, int end) { }
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private NativeStructureMetadata() { }

    static boolean supports(DynamicRegistryManager registries) {
        // Native configured features never mutate starts/pieces. Their extensible world-bearing
        // callbacks must also be native: checking the outer Feature class alone misses custom
        // placement modifiers, tree decorators and fossil processors. An installed extension
        // disables this optimization, preserving its complete ordinary feature recipe.
        Registry<?>[] callbacks = {Registries.FEATURE, Registries.PLACEMENT_MODIFIER_TYPE,
                Registries.BLOCK_PREDICATE_TYPE, Registries.BLOCK_STATE_PROVIDER_TYPE,
                Registries.FOLIAGE_PLACER_TYPE, Registries.TRUNK_PLACER_TYPE, Registries.ROOT_PLACER_TYPE,
                Registries.TREE_DECORATOR_TYPE, Registries.FEATURE_SIZE_TYPE, Registries.STRUCTURE_PROCESSOR,
                Registries.HEIGHT_PROVIDER_TYPE, Registries.INT_PROVIDER_TYPE, Registries.FLOAT_PROVIDER_TYPE,
                Registries.STRUCTURE_TYPE, Registries.STRUCTURE_PIECE, Registries.STRUCTURE_POOL_ELEMENT,
                Registries.BLOCK, Registries.FLUID, Registries.ENTITY_TYPE};
        for (var registry : callbacks) if (!nativeCallbacks(registry)) return false;
        var seen = new IdentityHashMap<Object, Boolean>();
        // Actual instances matter too. Native factories do not prove an inline custom decorator,
        // provider, predicate or nested PlacedFeature; inspect their finite captured data graph.
        if (!nativeGraph(registries.get(RegistryKeys.STRUCTURE), seen)) return false;
        // Template jigsaw NBT can name any registered pool, beyond the root/fallback
        // graph reachable from the Structure object itself.
        if (!nativeGraph(registries.get(RegistryKeys.TEMPLATE_POOL), seen)) return false;
        for (var biome : registries.get(RegistryKeys.BIOME))
            if (!nativeClass(biome) || !nativeGraph(biome.getGenerationSettings().getFeatures(), seen)) return false;
        return nativeGraph(registries.get(RegistryKeys.PLACED_FEATURE), seen);
    }

    /** BIOMES palettes precede raw surface/carver callbacks as well as configured features. */
    static boolean supportsRawBiomePalettes(net.minecraft.world.gen.chunk.ChunkGeneratorSettings settings, Iterable<Biome> biomes) {
        if (!nativeCallbacks(Registries.CARVER)) return false;
        var seen = new IdentityHashMap<Object, Boolean>();
        if (!nativeGraph(settings.noiseRouter(), seen) || !nativeGraph(settings.surfaceRule(), seen)) return false;
        for (var biome : biomes) {
            if (!nativeClass(biome)) return false;
            var generation = biome.getGenerationSettings();
            if (!nativeClass(generation)) return false;
            for (var step : net.minecraft.world.gen.GenerationStep.Carver.values())
                if (!nativeGraph(generation.getCarversForStep(step), seen)) return false;
        }
        return true;
    }

    private static <T> boolean nativeCallbacks(Registry<T> registry) {
        for (T value : registry) {
            var id = registry.getId(value);
            if (id == null || !id.getNamespace().equals("minecraft") || !nativeClass(value)) return false;
        }
        return true;
    }

    static boolean supportsFeatures(Iterable<PlacedFeature> features) {
        return nativeGraph(features, new IdentityHashMap<>());
    }

    static boolean supportsStructures(Iterable<net.minecraft.world.gen.structure.Structure> structures) {
        return nativeGraph(structures, new IdentityHashMap<>());
    }

    static boolean supportsPools(Iterable<net.minecraft.structure.pool.StructurePool> pools) {
        return nativeGraph(pools, new IdentityHashMap<>());
    }

    private static boolean nativeGraph(Object value, IdentityHashMap<Object, Boolean> seen) {
        if (value == null) return true;
        Class<?> type = value.getClass();
        // A custom world-bearing callback can also implement Iterable/Number/Codec. Check its
        // implementation provenance before treating an apparent container or scalar as inert.
        if (!trustedGraphClass(type)) return false;
        if (value instanceof String || value instanceof Boolean || value instanceof Character
                || value instanceof Number || value instanceof Codec<?> || value instanceof MapCodec<?>) return true;
        // Property.type is an immutable class token (e.g. Integer.class for crop age),
        // not a callback instance. Unknown represented classes still fail closed.
        if (value instanceof Class<?> literal) return literal.isPrimitive() || trustedGraphClass(literal);
        if (seen.put(value, Boolean.TRUE) != null) return true;
        if (value instanceof RegistryEntry<?> entry) return nativeClass(value) && nativeGraph(entry.value(), seen);
        if (value instanceof Iterable<?> entries) {
            for (var entry : entries) if (!nativeGraph(entry, seen)) return false;
            return true;
        }
        if (value instanceof Map<?, ?> map) {
            for (var entry : map.entrySet())
                if (!nativeGraph(entry.getKey(), seen) || !nativeGraph(entry.getValue(), seen)) return false;
            return true;
        }
        if (value instanceof Optional<?> optional) return nativeGraph(optional.orElse(null), seen);
        if (value instanceof java.util.OptionalInt || value instanceof java.util.OptionalLong || value instanceof java.util.OptionalDouble) return true;
        if (value instanceof Pair<?, ?> pair) return nativeGraph(pair.getFirst(), seen) && nativeGraph(pair.getSecond(), seen);
        if (value instanceof Either<?, ?> either) return either.map(left -> nativeGraph(left, seen), right -> nativeGraph(right, seen));
        if (type.isArray()) {
            if (type.getComponentType().isPrimitive()) return true;
            for (var entry : (Object[])value) if (!nativeGraph(entry, seen)) return false;
            return true;
        }
        if (!nativeClass(value)) return false;
        // Registry data is inert here; its world-bearing registered implementations were checked
        // above. Biome feature lists are inspected explicitly without entering runtime caches.
        if (value instanceof BlockState || value instanceof FluidState || value instanceof Block || value instanceof Fluid || value instanceof EntityType<?>
                || value instanceof Biome || value instanceof Identifier || value instanceof RegistryKey<?>
                || value instanceof TagKey<?> || value instanceof NbtElement || value instanceof Enum<?>) return true;
        try {
            for (Class<?> owner = type; owner != Object.class && owner != Record.class; owner = owner.getSuperclass()) {
                for (var field : owner.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    if (!field.trySetAccessible() || !nativeGraph(field.get(value), seen)) return false;
                }
            }
        } catch (IllegalAccessException | RuntimeException unknown) { return false; }
        return true;
    }

    private static boolean nativeClass(Object value) {
        return nativeClass(value.getClass());
    }

    private static boolean nativeClass(Class<?> type) {
        return type.getName().startsWith("net.minecraft.")
                && Objects.equals(type.getProtectionDomain().getCodeSource(), Feature.class.getProtectionDomain().getCodeSource());
    }

    private static boolean trustedGraphClass(Class<?> type) {
        if (type.isArray()) return type.getComponentType().isPrimitive() || trustedGraphClass(type.getComponentType());
        if (nativeClass(type)) return true;
        String name = type.getName();
        if (type.getClassLoader() == null && name.startsWith("java.")) return true;
        var source = type.getProtectionDomain().getCodeSource();
        if (name.startsWith("com.google.common.collect."))
            return Objects.equals(source, com.google.common.collect.ImmutableList.class.getProtectionDomain().getCodeSource());
        if (name.startsWith("it.unimi.dsi.fastutil."))
            return Objects.equals(source, it.unimi.dsi.fastutil.ints.IntList.class.getProtectionDomain().getCodeSource());
        return name.startsWith("com.mojang.")
                && Objects.equals(source, Codec.class.getProtectionDomain().getCodeSource());
    }

    static int end(Chunk owner) {
        int end = 0;
        // StructureAccessor.getStructureStarts reads exactly this reference map. A later
        // registered structure with no references cannot call place/postPlace for this owner.
        for (var entry : owner.getStructureReferences().entrySet()) if (!entry.getValue().isEmpty())
            end = Math.max(end, entry.getKey().getFeatureGenerationStep().ordinal() + 1);
        return end;
    }

    static <T> T prefix(GenerationContext context, ChunkGenerator generator, StructureWorldAccess world,
            int end, Supplier<T> action) {
        if (end < 0) throw new IllegalArgumentException("Negative native feature prefix");
        Scope previous = CURRENT.get();
        CURRENT.set(new Scope(Objects.requireNonNull(context), Objects.requireNonNull(generator),
                Objects.requireNonNull(world), end));
        try { return action.get(); }
        finally { CURRENT.set(previous); }
    }

    /** Sole hook: keep native stage order, every earlier feature, RNG reseeds and native cleanup. */
    public static int limit(ChunkGenerator generator, StructureWorldAccess world, int nativeBound) {
        Scope scope = CURRENT.get();
        return scope != null && scope.generator() == generator && scope.world() == world
                && GenerationContext.current() == scope.context() ? Math.min(nativeBound, scope.end()) : nativeBound;
    }
}
