package dev.kyoki.unbound.pager.mc.mixin;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import dev.kyoki.unbound.pager.mc.RegionStorageAccess;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.scanner.NbtScanner;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.RegionBasedStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The single hook: vanilla's region IO funnel. For UNBOUND dimension directories every operation is answered by the
 * pager and vanilla's {@code RegionFile}s are never opened. Everything else is untouched. No logic lives here.
 */
@Mixin(RegionBasedStorage.class)
public abstract class RegionBasedStorageMixin implements RegionStorageAccess {
    @Unique private UnboundStorage unbound$storage;
    @Override public UnboundStorage unbound$storage() { return unbound$storage; }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void unbound$route(Path directory, boolean dsync, CallbackInfo ci) {
        try {
            Optional<UnboundStorage> storage = UnboundStorage.forDirectory(directory, dsync);
            this.unbound$storage = storage.orElse(null);
        } catch (IOException e) {
            // Refuse to fall back to vanilla files: that would silently put UNBOUND data in the wrong format.
            throw new IllegalStateException("Cannot open UNBOUND pager store for " + directory, e);
        }
    }

    @Inject(method = "getTagAt", at = @At("HEAD"), cancellable = true)
    private void unbound$read(ChunkPos pos, CallbackInfoReturnable<NbtCompound> cir) throws IOException {
        if (unbound$storage != null) cir.setReturnValue(unbound$storage.read(pos));
    }

    @Inject(method = "scanChunk", at = @At("HEAD"), cancellable = true)
    private void unbound$scan(ChunkPos pos, NbtScanner scanner, CallbackInfo ci) throws IOException {
        if (unbound$storage != null) { unbound$storage.scan(pos, scanner); ci.cancel(); }
    }

    @Inject(method = "write", at = @At("HEAD"), cancellable = true)
    private void unbound$write(ChunkPos pos, NbtCompound nbt, CallbackInfo ci) throws IOException {
        if (unbound$storage != null) { unbound$storage.write(pos, nbt); ci.cancel(); }
    }

    @Inject(method = "sync", at = @At("HEAD"), cancellable = true)
    private void unbound$sync(CallbackInfo ci) {
        if (unbound$storage != null) { unbound$storage.sync(); ci.cancel(); }
    }

    @Inject(method = "close", at = @At("HEAD"), cancellable = true)
    private void unbound$close(CallbackInfo ci) throws IOException {
        if (unbound$storage != null) { unbound$storage.close(); ci.cancel(); }
    }
}
