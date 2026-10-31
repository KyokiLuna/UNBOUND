package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.gameplay.LogicalEndGateways;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.feature.EndSpikeFeature;
import net.minecraft.world.gen.feature.EndSpikeFeatureConfig;
import net.minecraft.world.gen.feature.EndGatewayFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FeatureConfig;

/** The End's native finite feature descriptions are logical origin-chart data, never physical addresses. */
public final class EndFeatureProjection {
    private EndFeatureProjection() { }

    /** Null means ordinary native feature behaviour; a nonnull result replaces this single native invocation. */
    public static Boolean generate(Feature<?> feature, FeatureConfig config, StructureWorldAccess world, ChunkGenerator generator, Random random, BlockPos origin) {
        GenerationContext context = GenerationContext.current();
        if (context == null) return null;
        if (feature == Feature.END_GATEWAY && config instanceof EndGatewayFeatureConfig gateway) {
            if (!world.isValidForSetBlock(origin)) return false;
            boolean generated = Feature.END_GATEWAY.generate(new net.minecraft.world.gen.feature.util.FeatureContext<>(Optional.empty(), world, generator, random, origin, gateway));
            if (generated && gateway.getExitPos().isPresent()) {
                if (!(world.getBlockEntity(origin) instanceof net.minecraft.block.entity.EndGatewayBlockEntity blockEntity))
                    throw new IllegalStateException("Native End gateway feature did not create its block entity");
                LogicalEndGateways.setSelfExit(blockEntity, gatewayExit(context, gateway.getExitPos().orElseThrow()), gateway.isExact());
            }
            return generated;
        }
        if (feature != Feature.END_SPIKE || !(config instanceof EndSpikeFeatureConfig spikes)) return null;
        if (!world.isValidForSetBlock(origin)) return false;
        var definitions = spikes.getSpikes().isEmpty() ? EndSpikeFeature.getSpikes(world) : spikes.getSpikes();
        var projected = new ArrayList<EndSpikeFeature.Spike>();
        for (var spike : definitions) projectSpike(context, spike).ifPresent(projected::add);
        // An empty config asks native to generate its default ten spikes again. Explicitly skip when the
        // finite center lies outside this frame instead of handing native that ambiguous empty list.
        if (projected.isEmpty()) return true;
        BlockPos target = spikes.getPos();
        if (target != null) {
            var point = GameplayPosition.blocks(context.frame().space(), ExactInteger.valueOf(target.getX()), ExactInteger.valueOf(target.getY()), ExactInteger.valueOf(target.getZ()));
            try {
                var local = point.project(context.frame().origin().sectorX(), context.canonicalY() ? dev.kyoki.unbound.spatial.VerticalOrigin.zero() : context.frame().verticalOrigin(), context.frame().origin().sectorZ());
                target = BlockPos.ofFloored(local.x(), local.y(), local.z());
            } catch (IllegalArgumentException distant) { throw new IllegalStateException("End crystal beam target is outside its generation chart", distant); }
        }
        return Feature.END_SPIKE.generate(new net.minecraft.world.gen.feature.util.FeatureContext<>(Optional.empty(), world, generator, random, origin,
                new EndSpikeFeatureConfig(spikes.isCrystalInvulnerable(), projected, target)));
    }

    /** EndConfiguredFeatures.java:27 defines (100,50,0) in the finite origin chart, never in the active frame. */
    public static GameplayPosition gatewayExit(GenerationContext context, BlockPos configuredExit) {
        // This nominal generation identity makes the immutable description independent of its
        // storage chart. Persisted self-relative metadata resolves to the actual gateway world.
        return GameplayPosition.blocks(new SpaceId(context.generator().logicalDimension().toString()),
                ExactInteger.valueOf(configuredExit.getX()), ExactInteger.valueOf(configuredExit.getY()), ExactInteger.valueOf(configuredExit.getZ()));
    }

    public static Optional<EndSpikeFeature.Spike> projectSpike(GenerationContext context, EndSpikeFeature.Spike source) {
        try {
            var point = GameplayPosition.blocks(context.frame().space(), ExactInteger.valueOf(source.getCenterX()), ExactInteger.valueOf(source.getHeight()), ExactInteger.valueOf(source.getCenterZ()));
            var local = point.project(context.frame().origin().sectorX(), context.canonicalY() ? dev.kyoki.unbound.spatial.VerticalOrigin.zero() : context.frame().verticalOrigin(), context.frame().origin().sectorZ());
            return Optional.of(new EndSpikeFeature.Spike((int)local.x(), (int)local.z(), source.getRadius(), (int)local.y(), source.isGuarded()));
        } catch (IllegalArgumentException distant) { return Optional.empty(); }
    }
}
