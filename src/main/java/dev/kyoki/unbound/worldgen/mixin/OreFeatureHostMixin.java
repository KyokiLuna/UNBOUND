package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.kyoki.unbound.worldgen.GenerationWrites;
import dev.kyoki.unbound.worldgen.OreTargetCursor;
import dev.kyoki.unbound.worldgen.PrivatePatchRegion;
import java.util.Iterator;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.world.StructureWorldAccess;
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

    @WrapOperation(method = "generateVeinPart", at = @At(value = "INVOKE",
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;", remap = false), require = 1, expect = 1, allow = 1)
    private Iterator<OreFeatureConfig.Target> unbound$targets(List<OreFeatureConfig.Target> targets,
            Operation<Iterator<OreFeatureConfig.Target>> original, StructureWorldAccess world,
            @Share("unbound$oreTargets") LocalRef<OreTargetCursor> local) {
        if (world instanceof PrivatePatchRegion && ((Object)this).getClass() == OreFeature.class) {
            var cursor = local.get();
            if (cursor != null && cursor.owns(targets)) return cursor.reset();
            cursor = OreTargetCursor.start(targets);
            if (cursor != null) {
                local.set(cursor);
                return cursor;
            }
        }
        return original.call(targets);
    }
}
