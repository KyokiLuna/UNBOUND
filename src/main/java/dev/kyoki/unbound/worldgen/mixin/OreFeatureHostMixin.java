package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kyoki.unbound.worldgen.GenerationWrites;
import net.minecraft.block.BlockState;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(OreFeature.class)
abstract class OreFeatureHostMixin {
    @WrapOperation(method = "generateVeinPart",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/ChunkSection;setBlockState(IIILnet/minecraft/block/BlockState;Z)Lnet/minecraft/block/BlockState;"),
            require = 1, expect = 1, allow = 1)
    private BlockState unbound$recordOreHost(ChunkSection section, int x, int y, int z, BlockState state, boolean lock,
            Operation<BlockState> original, @Local BlockState observed, @Local OreFeatureConfig.Target target) {
        var recorder = GenerationWrites.checkingHosts();
        if (recorder == null) return original.call(section, x, y, z, state, lock);
        var previous = recorder.enterOre(target.target, observed);
        try { return original.call(section, x, y, z, state, lock); }
        finally { recorder.leaveOre(previous); }
    }
}
