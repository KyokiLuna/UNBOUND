package dev.kyoki.unbound.frame.mixin;

import java.util.function.BooleanSupplier;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Run the native POI and chunk unload pass without advancing gameplay or ticket ages. */
@Mixin(ThreadedAnvilChunkStorage.class)
public interface ChunkUnloadAccess {
    @Invoker("tick") void unbound$progressUnloads(BooleanSupplier shouldKeepTicking);
}
