package dev.kyoki.unbound.pager.mc;

import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.worldgen.GenerationContext;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WrapperProtoChunk;

/** The one excluded upper section is prepared asynchronously and then travels with its native chunk. */
public final class CanonicalSkyBoundary {
    public static final String TAG = "unbound_sky_boundary";
    static final String OWNER = "owner";
    static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.createPalettedContainerCodec(
            Block.STATE_IDS, BlockState.CODEC, PalettedContainer.PaletteProvider.BLOCK_STATE, Blocks.AIR.getDefaultState());
    private CanonicalSkyBoundary() { }

    public interface Tracked {
        Proof unbound$skyBoundary();
        void unbound$skyBoundary(Proof proof);
    }
    public static final class Proof {
        private final LogicalSectionKey owner;
        private final NbtCompound blocks;
        public Proof(LogicalSectionKey owner, NbtCompound blocks) { this.owner = owner; this.blocks = blocks.copy(); }
        public LogicalSectionKey owner() { return owner; }
        public NbtCompound blocks() { return blocks.copy(); }
        public boolean matches(FrameState frame, ChunkPos pos, int sectionY) { return owner.equals(CanonicalSkyBoundary.owner(frame, pos, sectionY)); }
    }

    /** Called by the existing asynchronous FEATURES barrier, never by the native save serializer. */
    public static void prepare(ServerWorld world, GenerationContext context, Chunk target) {
        if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
        var upper = context.generator().unpublishedGeometry(context.frame(), target.getPos(), HeightLimitView.create(target.getTopY(), 16));
        attach(target, fromSection(context.frame(), target.getPos(), target.getTopSectionCoord(), upper.getSection(0)));
    }

    public static Proof fromSection(FrameState frame, ChunkPos pos, int sectionY, ChunkSection section) {
        NbtElement encoded = BLOCKS.encodeStart(NbtOps.INSTANCE, section.getBlockStateContainer()).result()
                .orElseThrow(() -> new IllegalStateException("Could not encode prepared SKY boundary geometry"));
        if (!(encoded instanceof NbtCompound compound)) throw new IllegalStateException("Native block palette is not a compound");
        return new Proof(owner(frame, pos, sectionY), compound);
    }

    public static LogicalSectionKey owner(FrameState frame, ChunkPos pos, int sectionY) {
        return LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, sectionY, pos.z);
    }

    public static NbtCompound encode(int sectionY, NbtCompound blocks) {
        var data = new NbtCompound(); data.putInt("Y", sectionY); data.put("block_states", blocks.copy()); return data;
    }

    public static void attach(Chunk chunk, Proof proof) { ((Tracked)unwrap(chunk)).unbound$skyBoundary(proof); }
    public static Proof attached(Chunk chunk) { return ((Tracked)unwrap(chunk)).unbound$skyBoundary(); }
    public static void transfer(Chunk from, Chunk to) { attach(to, attached(from)); }
    private static Chunk unwrap(Chunk chunk) { return chunk instanceof WrapperProtoChunk wrapper ? wrapper.getWrappedChunk() : chunk; }

    /** Only cached immutable data is consulted here; a missing proof cannot trigger source generation. */
    public static void serialize(ServerWorld world, Chunk chunk, NbtCompound nbt) {
        if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
        Proof proof = attached(chunk);
        if (proof == null) {
            if (chunk.getStatus() == ChunkStatus.FULL) throw new IllegalStateException("FULL canonical chunk has no prepared SKY boundary");
            return;
        }
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        if (!proof.matches(frame, chunk.getPos(), chunk.getTopSectionCoord()))
            throw new IllegalStateException("Prepared SKY boundary belongs to another exact logical owner");
        nbt.put(TAG, encode(chunk.getTopSectionCoord(), proof.blocks()));
    }

    public static void restore(ServerWorld world, Chunk chunk, NbtCompound nbt) {
        if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
        if (!nbt.contains(TAG, NbtElement.COMPOUND_TYPE)) {
            if (chunk.getStatus() == ChunkStatus.FULL) throw new IllegalStateException("Saved FULL canonical chunk has no SKY boundary proof");
            return;
        }
        var data = nbt.getCompound(TAG);
        if (data.getInt("Y") != chunk.getTopSectionCoord() || !data.contains("block_states", NbtElement.COMPOUND_TYPE))
            throw new IllegalStateException("Saved SKY boundary does not match its native window");
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        attach(chunk, new Proof(owner(frame, chunk.getPos(), chunk.getTopSectionCoord()), data.getCompound("block_states")));
    }
}
