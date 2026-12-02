package dev.kyoki.unbound.pager.mc;

import com.mojang.serialization.Codec;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.GenerationPaletteAccess;
import java.util.function.Supplier;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.chunk.light.LightSourceView;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;

/** The two excluded geometry sections travel with their native chunk; no save or light query generates them. */
public final class CanonicalSkyBoundary {
    public static final String TAG = "unbound_sky_boundary";
    static final String OWNER = "owner";
    static final String LOWER_OWNER = "lower_owner";
    public static final String LOWER_Y = "lower_y";
    public static final String LOWER_BLOCKS = "lower_block_states";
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
        private final int upperSection, lowerSection;
        private final LogicalSectionKey lowerOwner;
        private final NbtCompound lowerBlocks;
        private final PalettedContainer<BlockState> upperStates, lowerStates;
        private Proof(LogicalSectionKey owner, int upperSection, NbtCompound blocks,
                LogicalSectionKey lowerOwner, int lowerSection, NbtCompound lowerBlocks) {
            this.owner = owner; this.upperSection = upperSection; this.blocks = blocks.copy();
            this.lowerOwner = lowerOwner; this.lowerSection = lowerSection;
            this.lowerBlocks = lowerBlocks == null ? null : lowerBlocks.copy();
            upperStates = decode(this.blocks);
            lowerStates = this.lowerBlocks == null ? null : decode(this.lowerBlocks);
        }
        public LogicalSectionKey owner() { return owner; }
        public NbtCompound blocks() { return blocks.copy(); }
        public NbtCompound lowerBlocks() { return lowerBlocks == null ? null : lowerBlocks.copy(); }
        public boolean matches(FrameState frame, ChunkPos pos, int sectionY) { return owner.equals(CanonicalSkyBoundary.owner(frame, pos, sectionY)); }
        public boolean matchesWindow(FrameState frame, ChunkPos pos, int bottomSection, int topSection) {
            return matches(frame, pos, topSection) && lowerOwner != null
                    && lowerOwner.equals(CanonicalSkyBoundary.owner(frame, pos, bottomSection - 1));
        }
        private BlockState state(BlockPos position) {
            int section = Math.floorDiv(position.getY(), 16);
            var states = section == upperSection ? upperStates : section == lowerSection ? lowerStates : null;
            return states == null ? null : states.get(position.getX() & 15, position.getY() & 15, position.getZ() & 15);
        }
    }

    /** Called by the existing asynchronous FEATURES barrier, never by the native save serializer. */
    public static void prepare(ServerWorld world, GenerationContext context, Chunk target) {
        boolean canonical = UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()));
        if (!canonical && !dev.kyoki.unbound.worldgen.CanonicalLighting.layeredSky(context, target)) return;
        var upper = SkyIslandLight.upperGeometry(context, target);
        if (!canonical) return;
        var lower = context.generator().unpublishedGeometry(context.frame(), target.getPos(), HeightLimitView.create(target.getBottomY() - 16, 16));
        attach(target, fromPalettes(context.frame(), target.getPos(), target.getBottomSectionCoord() - 1,
                lower.getSection(0).getBlockStateContainer(), target.getTopSectionCoord(), upper.getSection(0).getBlockStateContainer()));
    }

    public static Proof fromSection(FrameState frame, ChunkPos pos, int sectionY, ChunkSection section) {
        return new Proof(owner(frame, pos, sectionY), sectionY, encodeBlocks(section.getBlockStateContainer()), null, 0, null);
    }

    public static Proof fromPalettes(FrameState frame, ChunkPos pos, int lowerSection, PalettedContainer<BlockState> lower,
            int upperSection, PalettedContainer<BlockState> upper) {
        return new Proof(owner(frame, pos, upperSection), upperSection, encodeBlocks(upper),
                owner(frame, pos, lowerSection), lowerSection, encodeBlocks(lower));
    }

    private static NbtCompound encodeBlocks(PalettedContainer<BlockState> states) {
        // Native serialize enters LockHelper's exclusive-access detector. Immutable source
        // palettes may have parallel readers, so encode only an independently owned packed copy.
        var privateStates = ((GenerationPaletteAccess<BlockState>)states).unbound$independentCopy();
        NbtElement encoded = BLOCKS.encodeStart(NbtOps.INSTANCE, privateStates).result()
                .orElseThrow(() -> new IllegalStateException("Could not encode prepared boundary geometry"));
        if (!(encoded instanceof NbtCompound compound)) throw new IllegalStateException("Native block palette is not a compound");
        return compound;
    }

    private static PalettedContainer<BlockState> decode(NbtCompound blocks) {
        return BLOCKS.parse(NbtOps.INSTANCE, blocks).result()
                .orElseThrow(() -> new IllegalStateException("Invalid prepared boundary geometry"));
    }

    public static LogicalSectionKey owner(FrameState frame, ChunkPos pos, int sectionY) {
        return LogicalSectionKey.inFrame(frame.origin(), frame.verticalOrigin(), pos.x, sectionY, pos.z);
    }

    public static NbtCompound encode(int sectionY, NbtCompound blocks) {
        var data = new NbtCompound(); data.putInt("Y", sectionY); data.put("block_states", blocks.copy()); return data;
    }
    public static NbtCompound encode(int upperSection, NbtCompound upper, int lowerSection, NbtCompound lower) {
        var data = encode(upperSection, upper); data.putInt(LOWER_Y, lowerSection); data.put(LOWER_BLOCKS, lower.copy()); return data;
    }

    /** SKY's native state and dynamic opacity/face queries share the same immutable excluded rows. */
    public static BlockState state(LightSourceView source, BlockPos position) {
        if (source == null) return Blocks.BEDROCK.getDefaultState();
        var known = boundaryState(source, position);
        return known != null ? known : source.getBlockState(position);
    }

    private static BlockState boundaryState(LightSourceView source, BlockPos position) {
        if (source instanceof Chunk original) {
            var chunk = unwrap(original);
            var proof = attached(chunk);
            if (proof == null) return null;
            var state = proof.state(position);
            if (state == null) return null;
            // Almost all native light queries address ordinary body sections. Only an
            // actual prepared row needs the height lookup, and an interior proof must
            // still never override the chunk's live blocks.
            if (position.getY() < chunk.getBottomY() || position.getY() >= chunk.getTopY()) return state;
        }
        return null;
    }

    public static BlockView view(ChunkProvider provider, Supplier<CanonicalSkyDomain.Domain> domain) {
        var original = provider.getWorld();
        return new BlockView() {
            @Override public int getBottomY() { return original.getBottomY(); }
            @Override public int getHeight() { return original.getHeight(); }
            @Override public BlockEntity getBlockEntity(BlockPos position) {
                var policy = domain.get();
                return policy == null || policy.geometry(position.getY()) ? original.getBlockEntity(position) : null;
            }
            @Override public BlockState getBlockState(BlockPos position) {
                var policy = domain.get();
                if (policy != null && !policy.geometry(position.getY())) return Blocks.AIR.getDefaultState();
                // Preserve vanilla's actual BlockView for body/dynamic queries and for all
                // ordinary providers. Only a known excluded owner overrides its native AIR.
                if (position.getY() < original.getBottomY() || position.getY() >= original.getTopY()) {
                    var known = boundaryState(provider.getChunk(position.getX() >> 4, position.getZ() >> 4), position);
                    if (known != null) return known;
                }
                return original.getBlockState(position);
            }
            @Override public FluidState getFluidState(BlockPos position) { return getBlockState(position).getFluidState(); }
        };
    }

    /** ChunkSkyLight uses chunk-local X/Z; the immutable palettes use the same local addressing. */
    public static BlockView geometry(BlockView original, CanonicalSkyDomain.Domain domain) {
        if (domain == null && (!(original instanceof Chunk chunk) || attached(chunk) == null)) return original;
        if (!(original instanceof LightSourceView source)) return CanonicalSkyDomain.geometry(original, domain);
        return CanonicalSkyDomain.geometry(new BlockView() {
            @Override public int getBottomY() { return original.getBottomY() - 16; }
            @Override public int getHeight() { return original.getHeight() + 32; }
            @Override public BlockEntity getBlockEntity(BlockPos position) { return original.getBlockEntity(position); }
            @Override public BlockState getBlockState(BlockPos position) { return state(source, position); }
            @Override public FluidState getFluidState(BlockPos position) { return getBlockState(position).getFluidState(); }
        }, domain);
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
        if (!proof.matchesWindow(frame, chunk.getPos(), chunk.getBottomSectionCoord(), chunk.getTopSectionCoord()))
            throw new IllegalStateException("Prepared SKY boundary belongs to another exact logical owner");
        nbt.put(TAG, encode(chunk.getTopSectionCoord(), proof.blocks(), chunk.getBottomSectionCoord() - 1, proof.lowerBlocks()));
    }

    public static void restore(ServerWorld world, Chunk chunk, NbtCompound nbt) {
        if (!UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()))) return;
        if (!nbt.contains(TAG, NbtElement.COMPOUND_TYPE)) {
            if (chunk.getStatus() == ChunkStatus.FULL) throw new IllegalStateException("Saved FULL canonical chunk has no SKY boundary proof");
            return;
        }
        var data = nbt.getCompound(TAG);
        if (data.getInt("Y") != chunk.getTopSectionCoord() || !data.contains("block_states", NbtElement.COMPOUND_TYPE)
                || !data.contains(LOWER_Y, NbtElement.INT_TYPE) || data.getInt(LOWER_Y) != chunk.getBottomSectionCoord() - 1
                || !data.contains(LOWER_BLOCKS, NbtElement.COMPOUND_TYPE))
            throw new IllegalStateException("Saved SKY boundary does not match its native window");
        FrameState frame = RebaseEngine.of(world.getServer()).frameOf(world).state();
        attach(chunk, new Proof(owner(frame, chunk.getPos(), chunk.getTopSectionCoord()), chunk.getTopSectionCoord(), data.getCompound("block_states"),
                owner(frame, chunk.getPos(), chunk.getBottomSectionCoord() - 1), chunk.getBottomSectionCoord() - 1, data.getCompound(LOWER_BLOCKS)));
    }
}
