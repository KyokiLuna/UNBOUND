package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PlayerFrames;
import java.io.File;
import java.io.IOException;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.WorldSaveHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Translate the original player file before a data fix can copy it; PlayerManager also reads its RootVehicle. */
@Mixin(WorldSaveHandler.class)
public abstract class WorldSaveHandlerMixin {
    @Shadow @Final private File playerDataDir;

    @Redirect(method = "loadPlayerData", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;readCompressed(Ljava/io/File;)Lnet/minecraft/nbt/NbtCompound;"))
    private NbtCompound unbound$translateOriginal(File file) throws IOException {
        NbtCompound nbt = NbtIo.readCompressed(file);
        var worldRoot = playerDataDir.getParentFile().toPath().toAbsolutePath().normalize();
        if (nbt != null) PlayerFrames.translate(nbt, PlayerFrames.liveFrames(worldRoot), worldRoot);
        return nbt;
    }
}
