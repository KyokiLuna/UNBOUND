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
import org.spongepowered.asm.mixin.injection.Redirect;

/** Route only the backing table selection. Vanilla keeps its two-slot cache and all array operations. */
@Mixin(ChunkToNibbleArrayMap.class)
abstract class LightColumnMapMixin implements GenerationLightColumns.Access {
    @Shadow @Final protected Long2ObjectOpenHashMap<ChunkNibbleArray> arrays;
    @Unique private GenerationLightColumns unbound$columns;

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
        return unbound$columns == null ? arrays : unbound$columns.write(pos);
    }

    @Redirect(method = "put", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/chunk/ChunkToNibbleArrayMap;arrays:Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;"),
            require = 1, allow = 1)
    private Long2ObjectOpenHashMap<ChunkNibbleArray> unbound$put(ChunkToNibbleArrayMap<?> self, long pos, ChunkNibbleArray data) {
        return unbound$columns == null ? arrays : unbound$columns.write(pos);
    }
}
