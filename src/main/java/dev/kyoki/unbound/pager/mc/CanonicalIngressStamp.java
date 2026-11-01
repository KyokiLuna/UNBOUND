package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.FrameState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

/** Only a canonical serializer's root NBT carries this immutable, nonserialized ingress receipt. */
public final class CanonicalIngressStamp extends NbtCompound {
    private record Receipt(FrameState frame, String stamp) { }
    private final Receipt receipt;
    private CanonicalIngressStamp(NbtCompound owned, Receipt receipt) {
        this.receipt = receipt;
        for (String key : owned.getKeys()) put(key, owned.get(key));
    }
    public static CanonicalIngressStamp capture(NbtCompound owned, FrameState frame) {
        return new CanonicalIngressStamp(owned, new Receipt(frame, owned.getString(CanonicalTickMetadata.STORAGE_FRAME)));
    }
    @Override public CanonicalIngressStamp copy() { return new CanonicalIngressStamp(super.copy(), receipt); }

    /** No coordinate pages are opened at ingress. Unknown external paged stamps have no trusted receipt. */
    static FrameState source(FrameState captured, NbtCompound nbt) {
        if (nbt == null || !nbt.contains(CanonicalTickMetadata.STORAGE_FRAME, NbtElement.STRING_TYPE)) return captured;
        String stamp = nbt.getString(CanonicalTickMetadata.STORAGE_FRAME);
        if (nbt instanceof CanonicalIngressStamp stamped && stamped.receipt.stamp().equals(stamp)) return stamped.receipt.frame();
        try { return FrameState.fromJson(stamp); }
        catch (RuntimeException needsPagesOrInvalid) { return null; }
    }
}
