package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.GenerationTemplateBlockIndex;
import java.util.HashMap;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.structure.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Native templates are shared by concurrent independent private FEATURES owners. */
@Mixin(StructureTemplate.PalettedBlockInfoList.class)
public abstract class TemplateBlockIndexMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/google/common/collect/Maps;newHashMap()Ljava/util/HashMap;"))
    private HashMap<Block, List<StructureTemplate.StructureBlockInfo>> unbound$sharedIndex() {
        return new GenerationTemplateBlockIndex();
    }
}
