package dev.kyoki.unbound.gametest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ChunkTicket;
import net.minecraft.server.world.ChunkTicketManager;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.util.math.ChunkPos;

/** Test-only diagnostics: native CSV plus every actual ticket; never mutates native lifecycle or priorities. */
final class DimensionTicketProbe {
    private DimensionTicketProbe() { }

    /** Native ticket ownership, including an entry before it has fanned out into holders. */
    static boolean drivesGeneration(ServerWorld world, net.minecraft.server.network.ServerPlayerEntity player) {
        try {
            var field = ChunkTicketManager.class.getDeclaredField("playersByChunkPos");
            field.setAccessible(true);
            var manager = world.getChunkManager().threadedAnvilChunkStorage.getTicketManager();
            var owners = (Map<?, ?>)field.get(manager);
            for (Object group : owners.values()) {
                for (Object member : (Iterable<?>)group) if (member == player) return true;
            }
            return false;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot verify native player ticket ownership", failure);
        }
    }

    /** Await completed native work, rather than the ticket-level classification of an unfinished chunk. */
    static boolean playerClusterReady(ServerWorld world, int centerX, int centerZ) throws Exception {
        world.getChunkManager().executeQueuedTasks();
        // ServerChunkManager:105-108 delegates to the current native holder map. No getChunk call
        // here: a readiness observation must not manufacture tickets or force unfinished work.
        Method lookup = ServerChunkManager.class.getDeclaredMethod("getChunkHolder", long.class);
        lookup.setAccessible(true);
        if (clusterReady(world, centerX, centerZ, lookup)) return true;
        pumpNativeTick(world, () -> false);
        return clusterReady(world, centerX, centerZ, lookup);
    }

    private static boolean clusterReady(ServerWorld world, int centerX, int centerZ, Method lookup) throws Exception {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            ChunkHolder holder = (ChunkHolder)lookup.invoke(world.getChunkManager(), ChunkPos.toLong(centerX + dx, centerZ + dz));
            if (holder == null) return false;
            var ready = holder.getEntityTickingFuture().getNow(null);
            if (ready == null || ready.left().isEmpty()) return false;
        }
        return true;
    }

    /** Give native asynchronous tasks the normal 50 ms server-tick window in accelerated TestServer. */
    static void pumpNativeTick(ServerWorld world, java.util.function.BooleanSupplier completed) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(50);
        // TestServer:148-150 omits MinecraftServer:721-723's wait window. In ordinary play that
        // window drives chunk-main tasks (MinecraftServer:747-750), which dispatch real native
        // lighting PRE/POST work (ServerChunkManager:554-559). Preserve that scheduling here.
        world.getServer().runTasks(() -> {
            if (completed.getAsBoolean() || System.nanoTime() >= deadline) return true;
            world.getChunkManager().executeQueuedTasks();
            return completed.getAsBoolean();
        });
    }

    static void capture(ServerWorld world, String name) throws Exception {
        var storage = world.getChunkManager().threadedAnvilChunkStorage;
        Path directory = Path.of("dimension-ticket-diagnostics", world.getRegistryKey().getValue().getPath(), name);
        Files.createDirectories(directory);
        Method dump = ThreadedAnvilChunkStorage.class.getDeclaredMethod("dump", java.io.Writer.class);
        dump.setAccessible(true);
        try (var writer = Files.newBufferedWriter(directory.resolve("native-holders.csv"))) { dump.invoke(storage, writer); }
        var entities=((dev.kyoki.unbound.pager.mc.ServerEntityAccess)world).unbound$entityManager();
        try (var writer=Files.newBufferedWriter(directory.resolve("native-entities.csv"))) { entities.dump(writer); }
        var manager = storage.getTicketManager();
        Field ticketsField = ChunkTicketManager.class.getDeclaredField("ticketsByPosition"); ticketsField.setAccessible(true);
        Map<?, ?> tickets = (Map<?, ?>)ticketsField.get(manager);
        Map<String, Integer> counts = new TreeMap<>();
        try (var writer = Files.newBufferedWriter(directory.resolve("all-tickets.txt"))) {
            for (var entry : tickets.entrySet()) for (Object value : (Iterable<?>)entry.getValue()) {
                ChunkTicket<?> ticket = (ChunkTicket<?>)value;
                counts.merge(ticket.getType().toString(), 1, Integer::sum);
                writer.write(entry.getKey() + " " + ticket + " expiry=" + ticket.getType().getExpiryTicks() + "\n");
            }
        }
        Field ageField = ChunkTicketManager.class.getDeclaredField("age"); ageField.setAccessible(true);
        String summary = "tickAge=" + ageField.getLong(manager) + " currentHolders=" + world.getChunkManager().getLoadedChunkCount()
                + " pendingMainTasks=" + world.getChunkManager().getPendingTasks() + " worldPlayers=" + world.getPlayers().size()
                + " view=" + world.getServer().getPlayerManager().getViewDistance() + " simulation=" + world.getServer().getPlayerManager().getSimulationDistance()
                + " tickets=" + counts;
        Files.writeString(directory.resolve("summary.txt"), summary);
        dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 ticket diagnostic {} {}", name, summary);
    }

    static void captureTarget(ServerWorld world,String name,ChunkPos target,java.util.UUID sentinel)throws Exception {
        capture(world,name);
        Method lookup=ServerChunkManager.class.getDeclaredMethod("getChunkHolder",long.class);lookup.setAccessible(true);
        ChunkHolder holder=(ChunkHolder)lookup.invoke(world.getChunkManager(),target.toLong());
        var entities=((dev.kyoki.unbound.pager.mc.ServerEntityAccess)world).unbound$entityManager();
        Field managed=net.minecraft.server.world.ServerEntityManager.class.getDeclaredField("managedStatuses");managed.setAccessible(true);
        Field tracking=net.minecraft.server.world.ServerEntityManager.class.getDeclaredField("trackingStatuses");tracking.setAccessible(true);
        String summary="target="+target+" holder="+(holder==null?"absent":holder.getLevel())
                +" current="+(holder==null||holder.getCurrentChunk()==null?"absent":holder.getCurrentChunk().getStatus())
                +" accessible="+(holder==null?"absent":futureState(holder.getAccessibleFuture()))
                +" ticking="+(holder==null?"absent":futureState(holder.getTickingFuture()))
                +" entityTicking="+(holder==null?"absent":futureState(holder.getEntityTickingFuture()))
                +" residentFull="+(world.getChunkManager().getWorldChunk(target.x,target.z)!=null)
                +" entityLoad="+((Map<?,?>)managed.get(entities)).get(target.toLong())
                +" entityTracking="+((Map<?,?>)tracking.get(entities)).get(target.toLong())
                +" sentinel="+sentinel+" visible="+(sentinel!=null&&world.getEntity(sentinel)!=null)
                +" entityManager="+entities.getDebugString();
        Path directory=Path.of("dimension-ticket-diagnostics",world.getRegistryKey().getValue().getPath(),name);
        Files.writeString(directory.resolve("target.txt"),summary);
        dev.kyoki.unbound.Unbound.LOGGER.info("P5.6 stage diagnostic {} {}",name,summary);
    }

    private static String futureState(CompletableFuture<? extends com.mojang.datafixers.util.Either<?,?>> future) {
        if(!future.isDone())return "pending";
        if(future.isCompletedExceptionally())return "exceptional";
        var result=future.getNow(null);return result!=null&&result.left().isPresent()?"loaded":"unloaded";
    }
}
