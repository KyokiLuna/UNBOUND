package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.PortalScaling;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.BlockLocating;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;
import net.minecraft.world.dimension.NetherPortal;

/** Portal routing captures exact source addresses before any asynchronous destination-window work. */
public final class PortalTravel {
    public static final RegistryKey<World> OVERWORLD = key("overworld"), NETHER = key("the_nether"), END = key("the_end");
    private static final Set<UUID> PENDING = new HashSet<>();
    private record NativeTransfer(Entity entity,TeleportTarget target) { }
    private static final ThreadLocal<NativeTransfer> NATIVE = new ThreadLocal<>();
    private PortalTravel() { }
    public static void reset() { PENDING.clear(); NATIVE.remove(); }
    private static RegistryKey<World> key(String path) { return RegistryKey.of(RegistryKeys.WORLD,new Identifier("unbound",path)); }

    /** True means the native synchronous transfer was replaced with a logical transfer. */
    public static boolean intercept(Entity entity,ServerWorld requested) {
        NativeTransfer nativeTransfer = NATIVE.get();
        if (nativeTransfer != null && nativeTransfer.entity() == entity) return false;
        if (!(entity.getWorld() instanceof ServerWorld source) || !RebaseEngine.isUnbound(source.getRegistryKey())) return false;
        RegistryKey<World> from = source.getRegistryKey(), request = requested.getRegistryKey();
        RegistryKey<World> destination;
        if (request.equals(World.NETHER)) destination = from.equals(NETHER) ? OVERWORLD : NETHER;
        else if (request.equals(World.END)) destination = from.equals(END) ? OVERWORLD : END;
        else if (request.equals(World.OVERWORLD)) destination = OVERWORLD;
        else if (request.equals(OVERWORLD) || request.equals(NETHER) || request.equals(END)) destination = request;
        else return false;
        if (!PENDING.add(entity.getUuid())) return true;
        ServerWorld world = source.getServer().getWorld(destination);
        if (world == null) { fail(entity,"The logical destination dimension is missing."); return true; }
        FrameState frame = RebaseEngine.of(source.getServer()).frameOf(source).state();
        GameplayPosition at = frame.capture(entity.getX(),entity.getY(),entity.getZ());
        GameplayPosition priorEntry = entity instanceof ServerPlayerEntity player ? GameplayAnchors.travel(player).netherEntry() : null;
        boolean enteringEnd = destination.equals(END), leavingEnd = from.equals(END);
        GameplayPosition target;
        GameplayAnchors.Anchor endReturn = null;
        if (enteringEnd) target = GameplayPosition.blocks(new SpaceId(END.getValue().toString()),BigInteger.valueOf(100),BigInteger.valueOf(49),BigInteger.ZERO);
        else if (leavingEnd) {
            GameplayAnchors.Anchor home = entity instanceof ServerPlayerEntity player ? GameplayAnchors.home(player) : null;
            endReturn = home == null ? GameplayAnchors.worldSpawn(world) : home;
            target = endReturn.position();
            ServerWorld homeWorld = source.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD,new Identifier(target.space().value())));
            if (homeWorld != null) world = homeWorld;
        } else target = destination.equals(NETHER) ? PortalScaling.toNether(at,new SpaceId(destination.getValue().toString()))
                : PortalScaling.toOverworld(at,new SpaceId(destination.getValue().toString()));
        if (leavingEnd && entity instanceof ServerPlayerEntity player) {
            GameplayAnchors.returnFromEnd(player,endReturn).whenComplete((result,error) -> source.getServer().execute(() -> {
                if (error != null || !result.ok()) fail(entity,error != null ? error.toString() : result.message());
                else { player.resetPortalCooldown(); PENDING.remove(player.getUuid()); }
            }));
            return true;
        }
        Vec3d velocity = entity.getVelocity(); float yaw = entity.getYaw(), pitch = entity.getPitch();
        BlockPos portalPos = entity.getBlockPos();
        BlockState sourceState = source.getBlockState(portalPos);
        Direction.Axis axis = sourceState.getOrEmpty(Properties.HORIZONTAL_AXIS).orElse(Direction.Axis.X);
        Vec3d offset = new Vec3d(0.5,0,0);
        if (sourceState.isOf(Blocks.NETHER_PORTAL)) {
            BlockLocating.Rectangle rectangle = BlockLocating.getLargestRectangle(portalPos,axis,21,Direction.Axis.Y,21,p -> source.getBlockState(p).equals(sourceState));
            offset = NetherPortal.entityPosInPortal(rectangle,axis,entity.getPos(),entity.getDimensions(entity.getPose()));
        }
        final ServerWorld destinationWorld = world;
        final GameplayPosition logicalTarget = target;
        final Vec3d portalOffset = offset;
        var preparation = TeleportService.prepareWindow(world,target);
        preparation.whenComplete((result,error) -> source.getServer().execute(() -> {
            if (error != null || !result.ok()) { fail(entity,error != null ? error.toString() : result.message()); return; }
            if (entity.isRemoved()) { PENDING.remove(entity.getUuid()); return; }
            if (entity.getWorld() != source) { fail(entity,"The source dimension changed while the portal exit was prepared."); return; }
            try {
                FrameState selected = RebaseEngine.of(source.getServer()).frameOf(destinationWorld).state();
                PhysicalPosition physical = selected.project(logicalTarget);
                Vec3d position = new Vec3d(physical.x(),physical.y(),physical.z());
                TeleportTarget nativeTarget;
                if (enteringEnd) {
                    makeEndPlatform(destinationWorld,BlockPos.ofFloored(position));
                    nativeTarget = new TeleportTarget(position,Vec3d.ZERO,90,0);
                } else if (leavingEnd) {
                    nativeTarget = new TeleportTarget(position,Vec3d.ZERO,yaw,pitch);
                } else {
                    BlockPos search = BlockPos.ofFloored(position);
                    Optional<BlockLocating.Rectangle> rectangle = destinationWorld.getPortalForcer().getPortalRect(search,destination.equals(NETHER),destinationWorld.getWorldBorder());
                    if (rectangle.isEmpty() && entity instanceof ServerPlayerEntity) rectangle = destinationWorld.getPortalForcer().createPortal(search,axis);
                    if (rectangle.isEmpty()) { fail(entity,"No destination portal could be found or created."); return; }
                    nativeTarget = NetherPortal.getNetherTeleportTarget(destinationWorld,rectangle.get(),axis,portalOffset,entity,velocity,yaw,pitch);
                }
                if (entity instanceof ServerPlayerEntity player) {
                    var exit = selected.capture(nativeTarget.position.x,nativeTarget.position.y,nativeTarget.position.z);
                    TeleportService.teleport(player,exit,at,priorEntry,nativeTarget.yaw,nativeTarget.pitch).whenComplete((arrived,failure) -> source.getServer().execute(() -> {
                        if (failure != null || !arrived.ok()) { fail(entity,failure != null ? failure.toString() : arrived.message()); return; }
                        player.setVelocity(nativeTarget.velocity); player.fallDistance = 0; player.resetPortalCooldown();
                        PENDING.remove(entity.getUuid());
                    }));
                    return;
                } else {
                    NATIVE.set(new NativeTransfer(entity,nativeTarget));
                    try { entity.moveToWorld(destinationWorld); } finally { NATIVE.remove(); }
                }
                PENDING.remove(entity.getUuid());
            } catch (RuntimeException failure) { fail(entity,failure.toString()); }
        }));
        return true;
    }

    public static TeleportTarget nativeTarget(Entity entity) {
        NativeTransfer transfer = NATIVE.get();
        return transfer != null && transfer.entity() == entity ? transfer.target() : null;
    }
    private static void fail(Entity entity,String message) {
        PENDING.remove(entity.getUuid());
        Unbound.LOGGER.warn("UNBOUND portal transfer for {}: {}",entity.getUuid(),message);
        if (entity instanceof ServerPlayerEntity player) player.sendMessage(Text.literal("Portal travel: " + message));
    }
    private static void makeEndPlatform(ServerWorld world,BlockPos center) {
        for (int x=-2;x<=2;x++) for(int z=-2;z<=2;z++) for(int y=-1;y<3;y++)
            world.setBlockState(center.add(x,y,z),(y == -1 ? Blocks.OBSIDIAN : Blocks.AIR).getDefaultState());
    }
}
