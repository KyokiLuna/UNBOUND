package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationShuffle;
import java.util.List;
import net.minecraft.world.gen.treedecorator.BeehiveTreeDecorator;
import net.minecraft.world.gen.treedecorator.TreeDecorator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** BeehiveTreeDecorator.java:56 otherwise shuffles nest candidates with Java's global random stream. */
@Mixin(BeehiveTreeDecorator.class)
public abstract class DecoratorRandomMixin {
    @Redirect(method = "generate", at = @At(value = "INVOKE", target = "Ljava/util/Collections;shuffle(Ljava/util/List;)V"))
    private void unbound$capturedShuffle(List<?> positions, TreeDecorator.Generator generator) {
        GenerationShuffle.shuffle(positions, generator.getRandom());
    }
}
