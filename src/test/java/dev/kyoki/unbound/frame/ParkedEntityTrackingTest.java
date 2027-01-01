package dev.kyoki.unbound.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.entity.EntityChangeListener;
import net.minecraft.world.entity.EntityHandler;
import net.minecraft.world.entity.EntityLike;
import net.minecraft.world.entity.EntityTrackingStatus;
import net.minecraft.world.storage.ChunkDataAccess;
import net.minecraft.world.storage.ChunkDataList;
import org.junit.jupiter.api.Test;

class ParkedEntityTrackingTest {
    private static final ChunkPos POS = new ChunkPos(-3, 7);

    @Test void latePromotionAfterDemotionDoesNotStrandAnEntityOrDiscardItsSave() throws Exception {
        var io = new Store();
        var handler = new Handler();
        try (var manager = new ServerEntityManager<>(Member.class, handler, io)) {
            var member = new Member();
            manager.updateTrackingStatus(POS, EntityTrackingStatus.TRACKED);
            io.read.complete(new ChunkDataList<>(POS, List.of(member)));
            manager.tick();
            manager.updateTrackingStatus(POS, EntityTrackingStatus.HIDDEN);
            // A previously completed promotion callback runs after the demotion.
            manager.updateTrackingStatus(POS, EntityTrackingStatus.TICKING);
            for (int i = 0; i < 3; i++) manager.tick();
            assertSame(member, manager.getLookup().get(member.uuid));
            assertTrue(io.saved.isEmpty());
            assertEquals(0, EntityStorageCache.retireTracking(manager, false));
            assertSame(member, manager.getLookup().get(member.uuid));
            assertEquals(1, EntityStorageCache.retireTracking(manager, true));
            assertNull(manager.getLookup().get(member.uuid));
            assertNull(member.removed);
            manager.tick();
            assertEquals(List.of(member), io.saved);
            assertEquals(Entity.RemovalReason.UNLOADED_TO_CHUNK, member.removed);
            assertFalse(manager.has(member.uuid));
            assertEquals(0, EntityStorageCache.retireTracking(manager, true));
            assertEquals(0, handler.ticking);
            assertEquals(0, handler.tracked);
        }
        assertEquals(1, io.saved.size());
    }

    @Test void lateEntityReadStillSavesThroughTheNativeManager() throws Exception {
        var io = new Store();
        var handler = new Handler();
        try (var manager = new ServerEntityManager<>(Member.class, handler, io)) {
            manager.updateTrackingStatus(POS, EntityTrackingStatus.TRACKED);
            assertEquals(1, EntityStorageCache.retireTracking(manager, true));
            manager.tick();
            assertFalse(io.read.isCancelled());
            assertTrue(io.saved.isEmpty());
            var member = new Member();
            io.read.complete(new ChunkDataList<>(POS, List.of(member)));
            manager.tick();
            assertEquals(List.of(member), io.saved);
            assertEquals(Entity.RemovalReason.UNLOADED_TO_CHUNK, member.removed);
            assertFalse(manager.has(member.uuid));
            assertEquals(0, handler.tracked);
        }
    }

    private static final class Store implements ChunkDataAccess<Member> {
        final CompletableFuture<ChunkDataList<Member>> read = new CompletableFuture<>();
        final List<Member> saved = new ArrayList<>();
        public CompletableFuture<ChunkDataList<Member>> readChunkData(ChunkPos pos) {
            assertEquals(POS, pos);
            return read;
        }
        public void writeChunkData(ChunkDataList<Member> batch) {
            assertEquals(POS, batch.getChunkPos());
            batch.stream().forEach(saved::add);
        }
        public void awaitAll(boolean sync) { assertTrue(read.isDone()); }
    }

    private static final class Handler implements EntityHandler<Member> {
        int tracked, ticking;
        public void create(Member entity) { fail("existing entity created"); }
        public void destroy(Member entity) { fail("saved entity destroyed"); }
        public void startTicking(Member entity) { ticking++; }
        public void stopTicking(Member entity) { ticking--; }
        public void startTracking(Member entity) { tracked++; }
        public void stopTracking(Member entity) { tracked--; }
        public void updateLoadStatus(Member entity) { }
    }

    private static final class Member implements EntityLike {
        final UUID uuid = UUID.randomUUID();
        EntityChangeListener listener;
        Entity.RemovalReason removed;
        public int getId() { return 1; }
        public UUID getUuid() { return uuid; }
        public BlockPos getBlockPos() { return new BlockPos(-47, 70, 113); }
        public Box getBoundingBox() { return new Box(getBlockPos()); }
        public void setChangeListener(EntityChangeListener listener) { this.listener = listener; }
        public Stream<Member> streamSelfAndPassengers() { return Stream.of(this); }
        public Stream<Member> streamPassengersAndSelf() { return Stream.of(this); }
        public void setRemoved(Entity.RemovalReason reason) { removed = reason; listener.remove(reason); }
        public boolean shouldSave() { return true; }
        public boolean isPlayer() { return false; }
    }
}
