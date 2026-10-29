package dev.kyoki.unbound.frame.mixin;

import dev.kyoki.unbound.frame.PlayerFrames;
import java.io.File;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.WorldSaveHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Stamps player files with the frame their coordinates are valid in and translates them on load. No logic lives here. */
@Mixin(WorldSaveHandler.class)
public abstract class WorldSaveHandlerMixin {
    @Shadow @Final private File playerDataDir;

    @Redirect(method = "savePlayerData", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/player/PlayerEntity;writeNbt(Lnet/minecraft/nbt/NbtCompound;)Lnet/minecraft/nbt/NbtCompound;"))
    private NbtCompound unbound$stamp(PlayerEntity player, NbtCompound nbt) {
        NbtCompound written = player.writeNbt(nbt);
        PlayerFrames.stamp(written, PlayerFrames.liveFrames(this.playerDataDir.getParentFile().toPath().toAbsolutePath().normalize()));
        return written;
    }

    @Redirect(method = "loadPlayerData", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;readCompressed(Ljava/io/File;)Lnet/minecraft/nbt/NbtCompound;"))
    private NbtCompound unbound$translate(File file) throws java.io.IOException {
        NbtCompound nbt = NbtIo.readCompressed(file);
        if (nbt != null) PlayerFrames.translate(nbt, PlayerFrames.liveFrames(this.playerDataDir.getParentFile().toPath().toAbsolutePath().normalize()));
        return nbt;
    }
}
