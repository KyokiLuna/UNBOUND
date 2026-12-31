package dev.kyoki.unbound.pager.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kyoki.unbound.pager.mc.PrimaryCreation;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.world.SaveProperties;
import net.minecraft.world.World;
import net.minecraft.world.level.storage.LevelStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelStorage.Session.class)
abstract class PrimaryCreationMixin implements PrimaryCreation.Session {
    @Unique private PrimaryCreation unbound$creation;
    @Unique private SaveProperties unbound$logicalPrimary;

    @Override public void unbound$setLogicalPrimary(SaveProperties properties) {
        unbound$logicalPrimary = properties;
    }

    @Override public boolean unbound$hasLogicalPrimary(SaveProperties properties) {
        return properties != null && unbound$logicalPrimary == properties;
    }

    @WrapOperation(method = "backupLevelDataFile(Lnet/minecraft/registry/DynamicRegistryManager;Lnet/minecraft/world/SaveProperties;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/storage/LevelStorage$Session;backupLevelDataFile(Lnet/minecraft/registry/DynamicRegistryManager;Lnet/minecraft/world/SaveProperties;Lnet/minecraft/nbt/NbtCompound;)V"),
            require = 1, allow = 1)
    private void unbound$firstWrite(LevelStorage.Session session, DynamicRegistryManager manager,
            SaveProperties properties, NbtCompound nbt, Operation<Void> original) {
        unbound$creation = null;
        var candidate = PrimaryCreation.before(session.getWorldDirectory(World.OVERWORLD), properties);
        original.call(session, manager, properties, nbt);
        if (candidate != null) unbound$creation = candidate.published();
    }

    @Override public PrimaryCreation unbound$takeCreation() {
        var creation = unbound$creation;
        unbound$creation = null;
        return creation;
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void unbound$discardCreation(CallbackInfo ci) {
        unbound$logicalPrimary = null;
        unbound$creation = null;
    }
}
