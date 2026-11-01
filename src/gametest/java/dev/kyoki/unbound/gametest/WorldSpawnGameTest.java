package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.authlib.GameProfile;
import dev.kyoki.unbound.gameplay.GameplayAnchors;
import dev.kyoki.unbound.gameplay.LogicalWorldSpawn;
import dev.kyoki.unbound.spatial.ExactInteger;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicket;
import net.minecraft.server.world.ChunkTicketManager;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;

/** Native spawn getters, setters, packet send/decode and mob-exclusion predicate share exact authority. */
public final class WorldSpawnGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void nativeWorldSpawnViewAndPacketAgree(TestContext c) {
        if (skip(c, "nativeWorldSpawnViewAndPacketAgree", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections")));
        c.assertTrue(world != null, "canonical logical world exists");
        run(c, List.of(once(() -> {
            var previous = GameplayAnchors.worldSpawn(world); int starts = startTickets(world);
            var nativeWorld = server.getOverworld(); BlockPos nativeSpawn = nativeWorld.getSpawnPos(); float nativeAngle = nativeWorld.getSpawnAngle();
            // A detached native network handler receives real server packets without adding a live
            // entity, loading logical terrain or interfering with another fixture's login state.
            var connection = new CapturedConnection();
            var viewer = new ServerPlayerEntity(server, nativeWorld, new GameProfile(UUID.randomUUID(), "spawn_view_fixture"));
            new ServerPlayNetworkHandler(server, connection, viewer); viewer.setServerWorld(world); world.getPlayers().add(viewer);
            try {
                var position = new BlockPos(37, 300, 41); var frame = state(world);
                int loaded = world.getChunkManager().getLoadedChunkCount();
                world.setSpawnPos(position, 13);
                c.assertTrue(world.getSpawnPos().equals(position) && world.getSpawnAngle() == 13,
                        "actual native getter and angle reflect the native setter");
                c.assertTrue(GameplayAnchors.worldSpawn(world).position().equals(frame.capture(37, 300, 41)),
                        "setter keeps its exact logical authority");
                assertPacket(c, connection, position, 13);
                c.assertTrue(!acceptable(world, position), "actual native natural-spawn predicate excludes the true nearby spawn");
                c.assertTrue(starts == startTickets(world), "logical setter retains the accepted no-START-ticket policy");

                viewer.setServerWorld(nativeWorld); int count = connection.packets.size();
                world.setSpawnPos(position.east(), 17);
                c.assertTrue(connection.packets.size() == count, "logical spawn packets never reach a recipient in another dimension");
                viewer.setServerWorld(world);
                var far = frame.moved(ExactInteger.parse("2^(10^100)"), ExactInteger.ZERO, ExactInteger.ZERO).movedPages(1000000);
                var remote = new GameplayAnchors.Anchor(far.capture(11, 300, 13), 41, true);
                LogicalWorldSpawn.set(world, remote);
                var view = LogicalWorldSpawn.view(world);
                c.assertTrue(!view.exact() && LogicalWorldSpawn.projected(world).isEmpty(),
                        "remote spawn exposes an explicitly inexact bounded constructor view");
                c.assertTrue(GameplayAnchors.worldSpawn(world).position().equals(remote.position()),
                        "native fallback never replaces the exact remote respawn/compass destination");
                c.assertTrue(world.getSpawnPos().equals(view.position()) && world.getSpawnAngle() == 41,
                        "remote native getter/angle and wire packet use the same bounded view");
                assertPacket(c, connection, view.position(), 41);
                c.assertTrue(acceptable(world, view.position()),
                        "actual native natural spawning does not exclude an unrelated reused fallback slot");
                c.assertTrue(starts == startTickets(world), "remote exact setter neither pins nor loads a remote spawn region");
                c.assertTrue(loaded == world.getChunkManager().getLoadedChunkCount(),
                        "native spawn getters, exclusion and packets never generate logical terrain");

                nativeWorld.setSpawnPos(nativeSpawn, nativeAngle + 7);
                c.assertTrue(nativeWorld.getSpawnPos().equals(nativeSpawn) && nativeWorld.getSpawnAngle() == nativeAngle + 7
                                && !LogicalWorldSpawn.handles(nativeWorld),
                        "native primary world keeps its original setter/getter behavior");
            } finally {
                LogicalWorldSpawn.set(world, previous); world.getPlayers().remove(viewer); viewer.setServerWorld(nativeWorld);
                nativeWorld.setSpawnPos(nativeSpawn, nativeAngle);
            }
        })));
    }

    private static void assertPacket(TestContext c, CapturedConnection connection, BlockPos position, float angle) {
        c.assertTrue(!connection.packets.isEmpty(), "actual setter sent a native spawn packet");
        var packet = connection.packets.get(connection.packets.size() - 1);
        var wire = new PacketByteBuf(Unpooled.buffer());
        try {
            packet.write(wire); var decoded = new PlayerSpawnPositionS2CPacket(wire);
            c.assertTrue(decoded.getPos().equals(position) && decoded.getAngle() == angle && !wire.isReadable(),
                    "actual native packet decodes the getter's exact bounded position and angle");
        } finally { wire.release(); }
    }

    private static boolean acceptable(ServerWorld world, BlockPos candidate) {
        var column = new ProtoChunk(new ChunkPos(candidate), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16),
                world.getRegistryManager().get(RegistryKeys.BIOME), null);
        try {
            var predicate = SpawnHelper.class.getDeclaredMethod("isAcceptableSpawnPosition", ServerWorld.class, Chunk.class, BlockPos.Mutable.class, double.class);
            predicate.setAccessible(true); return (boolean)predicate.invoke(null, world, column, candidate.mutableCopy(), 10000.0);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot exercise actual native spawn exclusion", failure); }
    }

    private static int startTickets(ServerWorld world) {
        try {
            var owner = ServerChunkManager.class.getDeclaredField("ticketManager"); owner.setAccessible(true);
            var field = ChunkTicketManager.class.getDeclaredField("ticketsByPosition"); field.setAccessible(true);
            int count = 0;
            for (Object values : ((Map<?, ?>)field.get(owner.get(world.getChunkManager()))).values())
                for (Object value : (Iterable<?>)values) if (((ChunkTicket<?>)value).getType() == ChunkTicketType.START) count++;
            return count;
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot observe native spawn-region tickets", failure); }
    }

    private static final class CapturedConnection extends ClientConnection {
        final List<PlayerSpawnPositionS2CPacket> packets = new ArrayList<>();
        CapturedConnection() { super(NetworkSide.SERVERBOUND); }
        @Override public void send(Packet<?> packet, PacketCallbacks callbacks) {
            if (packet instanceof PlayerSpawnPositionS2CPacket spawn) packets.add(spawn);
        }
    }
}
