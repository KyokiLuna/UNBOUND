package dev.kyoki.unbound.worldgen.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.kyoki.unbound.worldgen.NativeStructureWeights;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.structure.JigsawJunction;
import net.minecraft.structure.StructureStart;
import net.minecraft.world.gen.StructureWeightSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(StructureWeightSampler.class)
abstract class NativeStructureWeightsMixin implements NativeStructureWeights.FactoryResult {
    @Shadow @Final private ObjectListIterator<StructureWeightSampler.Piece> pieceIterator;
    @Shadow @Final private ObjectListIterator<JigsawJunction> junctionIterator;
    @Unique private boolean unbound$emptyFactoryWeights;

    @Override public boolean unbound$emptyFactoryWeights() { return unbound$emptyFactoryWeights; }

    @WrapOperation(method = "createStructureWeightSampler", at = @At(value = "INVOKE", target =
            "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V", remap = false),
            require = 1, expect = 1, allow = 1)
    private static void unbound$startsTraversal(List<StructureStart> starts, Consumer<StructureStart> consumer,
            Operation<Void> original, @Share("unbound$startsTraversal") LocalBooleanRef completed) {
        original.call(starts, consumer);
        completed.set(NativeStructureWeights.nativeStartsTraversal(starts));
    }

    @WrapOperation(method = "createStructureWeightSampler", at = @At(value = "NEW",
            target = "net/minecraft/world/gen/StructureWeightSampler"), require = 1, expect = 1, allow = 1)
    private static StructureWeightSampler unbound$certifyFactoryAllocation(ObjectListIterator<StructureWeightSampler.Piece> pieces,
            ObjectListIterator<JigsawJunction> junctions, Operation<StructureWeightSampler> original,
            @Share("unbound$startsTraversal") LocalBooleanRef completed) {
        var result = original.call(pieces, junctions);
        if (completed.get() && result != null && result.getClass() == StructureWeightSampler.class) {
            var nativeResult = (NativeStructureWeightsMixin)(Object)result;
            // The pinned factory owns both lists and never publishes them outside these iterators.
            nativeResult.unbound$emptyFactoryWeights = nativeResult.pieceIterator == pieces
                    && nativeResult.junctionIterator == junctions
                    && NativeStructureWeights.emptyFactoryInputs(pieces, junctions);
        }
        return result;
    }
}
