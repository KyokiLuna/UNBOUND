package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.NetherSimplePatch;
import net.minecraft.block.Block;
import net.minecraft.registry.entry.RegistryEntryList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.gen.blockpredicate.MatchingBlocksBlockPredicate")
interface MatchingBlocksAccess extends NetherSimplePatch.BlocksList {
    @Override @Accessor("blocks") RegistryEntryList<Block> unbound$blocks();
}
