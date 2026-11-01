package dev.kyoki.unbound.gameplay.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to vanilla's atomic level metadata publication, independently of its world-save loop. */
@Mixin(MinecraftServer.class)
public interface MinecraftServerSaveSessionAccess {
    @Accessor("session") LevelStorage.Session unbound$saveSession();
}
