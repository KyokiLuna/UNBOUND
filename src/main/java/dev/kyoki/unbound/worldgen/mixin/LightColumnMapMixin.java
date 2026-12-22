package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLightColumns;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Select storage and cache writer reads on native misses. Vanilla keeps its two-slot cache and all array operations. */
@Mixin(ChunkToNibbleArrayMap.class)
abstract class LightColumnMapMixin implements GenerationLightColumns.Access {
    @Shadow @Final protected Long2ObjectOpenHashMap<ChunkNibbleArray> arrays;
    @Shadow private boolean cacheEnabled;
    @Unique private GenerationLightColumns unbound$columns;
    @Unique private GenerationLightColumns.WorkingSections unbound$working;

    @Override public void unbound$cacheWorkingSections() {
        if (cacheEnabled && unbound$working == null) unbound$working = new GenerationLightColumns.WorkingSections();
    }

    @Inject(method = "disableCache", at = @At("HEAD"))
    private void unbound$disableCache(CallbackInfo ci) {
        unbound$working = null;
    }

    @Inject(method = "clearCache", at = @At("HEAD"))
    private void unbound$clearCache(CallbackInfo ci) {
        if (unbound$working != null) unbound$working.clear();
    }

    @Redirect(method = "get", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;get(J)Ljava/lang/Object;", remap = false),
            require = 1, allow = 1)
    private Object unbound$lookup(Long2ObjectOpenHashMap<ChunkNibbleArray> map, long key) {
        return unbound$working == null ? map.get(key) : unbound$working.get(key, map);
    }

    @Override public GenerationLightColumns unbound$columns() { return unbound$columns; }

    @Override public void unbound$installColumns(GenerationLightColumns columns) {
        if (unbound$columns == null && arrays.isEmpty()) unbound$columns = columns;
    }

    @Redirect(method = {"get", "containsKey"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/ChunkToNibbleArrayMap;arrays:Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;"),
            require = 2, allow = 2)
    private Long2ObjectOpenHashMap<ChunkNibbleArray> unbound$read(ChunkToNibbleArrayMap<?> self, long pos) {
        return unbound$columns == null ? arrays : unbound$columns.read(pos, arrays);
    }

    @Redirect(method = {"removeChunk", "replaceWithCopy"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/ChunkToNibbleArrayMap;arrays:Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;"),
            require = 3, allow = 3)
    private Long2ObjectOpenHashMap<ChunkNibbleArray> unbound$change(ChunkToNibbleArrayMap<?> self, long pos) {
        if (unbound$working != null) unbound$working.invalidate(pos);
        return unbound$columns == null ? arrays : unbound$columns.write(pos);
    }

    @Redirect(method = "put", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/ChunkToNibbleArrayMap;arrays:Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;"),
            require = 1, allow = 1)
    private Long2ObjectOpenHashMap<ChunkNibbleArray> unbound$put(ChunkToNibbleArrayMap<?> self, long pos, ChunkNibbleArray data) {
        if (unbound$working != null) unbound$working.invalidate(pos);
        return unbound$columns == null ? arrays : unbound$columns.write(pos);
    }
}
