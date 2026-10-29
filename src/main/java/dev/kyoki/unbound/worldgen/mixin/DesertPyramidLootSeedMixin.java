package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationLootSeed;
import net.minecraft.block.entity.BrushableBlockEntity;
import net.minecraft.util.Identifier;
import net.minecraft.world.gen.structure.DesertPyramidStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** DesertPyramidStructure.java:64's lambda method_51182 seeds archaeology loot with physical pos.asLong(). */
@Mixin(DesertPyramidStructure.class)
public abstract class DesertPyramidLootSeedMixin {
    @Redirect(method = "method_51182", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/entity/BrushableBlockEntity;setLootTable(Lnet/minecraft/util/Identifier;J)V"))
    private static void unbound$logicalArchaeologySeed(BrushableBlockEntity blockEntity, Identifier table, long vanillaSeed) {
        blockEntity.setLootTable(table, GenerationLootSeed.position(table, blockEntity.getPos(), vanillaSeed));
    }
}
