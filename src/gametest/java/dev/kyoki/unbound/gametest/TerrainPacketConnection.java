package dev.kyoki.unbound.gametest;

import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.ChunkPos;

/** Terrain receiver for channel-less travel actors. Dedicated packet probes use their own connections. */
final class TerrainPacketConnection extends ClientConnection {
    private int chunks;
    private int lights;

    TerrainPacketConnection() {
        super(NetworkSide.SERVERBOUND);
    }

    // A channel-less ClientConnection otherwise queues each packet for a future channel
    // that never arrives. Leave callback ownership and unrelated traffic with vanilla.
    @Override public void send(Packet<?> packet, PacketCallbacks callbacks) {
        if (callbacks != null || (packet.getClass() != ChunkDataS2CPacket.class
                && packet.getClass() != LightUpdateS2CPacket.class)) {
            super.send(packet, callbacks);
            return;
        }
        var wire = new PacketByteBuf(Unpooled.buffer());
        try {
            packet.write(wire);
            if (packet instanceof ChunkDataS2CPacket chunk) {
                var decoded = new ChunkDataS2CPacket(wire);
                require(decoded.getX() == chunk.getX() && decoded.getZ() == chunk.getZ(), "chunk position");
                require(decoded.getChunkData().getHeightmap().equals(chunk.getChunkData().getHeightmap()), "heightmap");
                var source = chunk.getChunkData().getSectionsDataBuf();
                try {
                    var received = decoded.getChunkData().getSectionsDataBuf();
                    try { require(source.equals(received), "section bytes"); }
                    finally { received.release(); }
                } finally { source.release(); }
                checkLight(chunk.getLightData(), decoded.getLightData());
                chunks++;
            } else {
                var update = (LightUpdateS2CPacket) packet;
                var decoded = new LightUpdateS2CPacket(wire);
                require(decoded.getChunkX() == update.getChunkX() && decoded.getChunkZ() == update.getChunkZ(), "light position");
                checkLight(update.getData(), decoded.getData());
                lights++;
            }
            require(!wire.isReadable(), "trailing packet data");
        } finally { wire.release(); }
    }

    private static void checkLight(LightData expected, LightData actual) {
        require(expected.getInitedSky().equals(actual.getInitedSky())
                && expected.getUninitedSky().equals(actual.getUninitedSky())
                && expected.getInitedBlock().equals(actual.getInitedBlock())
                && expected.getUninitedBlock().equals(actual.getUninitedBlock()), "light masks");
        checkLayers(expected.getSkyNibbles(), actual.getSkyNibbles(), expected.getInitedSky().cardinality());
        checkLayers(expected.getBlockNibbles(), actual.getBlockNibbles(), expected.getInitedBlock().cardinality());
    }

    private static void checkLayers(List<byte[]> expected, List<byte[]> actual, int count) {
        require(expected.size() == count && actual.size() == count, "light layer count");
        for (int i = 0; i < count; i++) {
            require(actual.get(i).length == ChunkNibbleArray.BYTES_LENGTH
                    && Arrays.equals(expected.get(i), actual.get(i)), "light layer bytes");
        }
    }

    private static void require(boolean matches, String field) {
        if (!matches) throw new AssertionError("Terrain packet mismatch in " + field);
    }

    void checkDelivery(TestContext context, ServerWorld world, ChunkPos pos) {
        var lighting = world.getChunkManager().getLightingProvider();
        int beforeChunks = chunks, beforeLights = lights;
        send(new ChunkDataS2CPacket(world.getChunk(pos.x, pos.z), lighting, null, null));
        send(new LightUpdateS2CPacket(pos, lighting, null, null));
        context.assertTrue(chunks == beforeChunks + 1 && lights == beforeLights + 1,
                "the simulated player must receive both terrain packets before returning");
    }
}
