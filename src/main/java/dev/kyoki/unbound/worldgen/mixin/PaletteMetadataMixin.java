package dev.kyoki.unbound.worldgen.mixin;

import dev.kyoki.unbound.worldgen.PaletteMetadata;
import dev.kyoki.unbound.worldgen.SectionWordStorage;
import net.minecraft.util.collection.PaletteStorage;
import net.minecraft.world.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/** One construction boundary for generation, resize, copies, packets and saves. */
@Mixin(PalettedContainer.Data.class)
public abstract class PaletteMetadataMixin {
    // Yarn Data.getPacketSize only consumes arraylength. Never pass this placeholder to a writer.
    @Unique private static final long[] unbound$fourBitLength = new long[256];

    @Redirect(method = "getPacketSize", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/collection/PaletteStorage;getData()[J"), require = 1)
    private long[] unbound$packetSizeWords(PaletteStorage storage) {
        return storage instanceof SectionWordStorage ? unbound$fourBitLength : storage.getData();
    }

    @Redirect(method = "writePacket", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/collection/PaletteStorage;getData()[J"), require = 1)
    private long[] unbound$packetWords(PaletteStorage storage) {
        return storage instanceof SectionWordStorage words ? words.packetWords() : storage.getData();
    }

    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static PalettedContainer.DataProvider<?> unbound$localDescriptor(PalettedContainer.DataProvider<?> config) {
        return PaletteMetadata.configuration(config);
    }

    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static PaletteStorage unbound$emptyIndices(PaletteStorage storage) {
        return PaletteMetadata.storage(storage);
    }
}
