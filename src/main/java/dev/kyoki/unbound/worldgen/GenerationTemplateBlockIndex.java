package dev.kyoki.unbound.worldgen;

import java.util.HashMap;
import java.util.List;
import java.util.function.Function;
import net.minecraft.block.Block;
import net.minecraft.structure.StructureTemplate;

/** Only one shared template palette's lazy index is synchronized; feature generation stays independent. */
public final class GenerationTemplateBlockIndex extends HashMap<Block, List<StructureTemplate.StructureBlockInfo>> {
    @Override public synchronized List<StructureTemplate.StructureBlockInfo> computeIfAbsent(Block block,
            Function<? super Block, ? extends List<StructureTemplate.StructureBlockInfo>> build) {
        // Native HashMap retains null keys, callback/reentry behavior, encounter order,
        // mutable result lists and each cached list identity. Do not eagerly index getAll().
        return super.computeIfAbsent(block, build);
    }
}
