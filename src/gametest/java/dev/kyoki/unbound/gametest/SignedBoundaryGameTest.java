package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.gameplay.TeleportService;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import io.netty.buffer.Unpooled;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.RedstoneLampBlock;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.tick.ChunkTickScheduler;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.TickPriority;

/** Finite, independently materialized coordinates. A frame selects the lab, never the crossing. */
public final class SignedBoundaryGameTest implements FabricGameTest {
    private record Boundary(String expression, BigInteger magnitude, int bias, Block positive, Block negative) { }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "signedBoundary", tickLimit = 100_000)
    public void logicalSignedBoundaryTravel(TestContext c) {
        if (skip(c, "logicalSignedBoundaryTravel", "single", "write", "verify")) return;
        var world = GenerationGameTest.world(c, RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound_test", "crossing")));
        var manager = world.getServer().getPlayerManager();
        var marker = RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()).resolve("signed-boundary-writer");
        boolean verify = phase().equals("verify");
        var steps = new ArrayList<Step>();
        int[] distances = {-1, -1};
        steps.add(() -> {
            if (verify) c.assertTrue(Long.parseLong(AtomicFiles.read(marker)) != ProcessHandle.current().pid(),
                    "the boundary reader requires a fresh JVM");
            distances[0] = manager.getViewDistance();
            distances[1] = manager.getSimulationDistance();
            manager.setViewDistance(2);
            manager.setSimulationDistance(2);
            calm(world.getServer());
            return true;
        });
        var initial = state(world);
        int index = 0;
        for (var edge : List.of(
                new Boundary("2^63", BigInteger.ONE.shiftLeft(63), 0, Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK),
                new Boundary("2^4096", BigInteger.ONE.shiftLeft(4096), 0, Blocks.DIAMOND_BLOCK, Blocks.EMERALD_BLOCK),
                new Boundary("10^4120", BigInteger.TEN.pow(4120), 0, Blocks.REDSTONE_BLOCK, Blocks.LAPIS_BLOCK),
                // L4 = 4 * 2^65536 - 1. Its aligned sector origin is one block above the positive boundary.
                new Boundary("2^65538", BigInteger.ONE.shiftLeft(65536).multiply(BigInteger.valueOf(4)), -1,
                        Blocks.COPPER_BLOCK, Blocks.AMETHYST_BLOCK))) {
            for (int sign : new int[]{1, -1}) {
                var route = new Route(c, world, edge, sign, "Crossing" + index++, verify);
                route.append(steps);
            }
        }
        // Retire the last window too. Otherwise its short deadlines could run in
        // the writer while unrelated GameTests are finishing in other worlds.
        steps.add(lazy(() -> {
            var exit = engine(world).requestUnoccupied(world, initial);
            return List.of(() -> {
                if (!exit.isDone()) DimensionTicketProbe.pumpNativeTick(world, exit::isDone);
                if (!exit.isDone()) return false;
                c.assertTrue(exit.join().ok() && state(world).equals(initial), "retire final signed route");
                return true;
            });
        }));
        steps.add(() -> {
            if (!verify) AtomicFiles.write(marker, Long.toString(ProcessHandle.current().pid()));
            return true;
        });
        Runnable restore = () -> {
            if (distances[0] >= 0) {
                manager.setViewDistance(distances[0]);
                manager.setSimulationDistance(distances[1]);
            }
        };
        steps.add(once(restore));
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) { restore.run(); throw failure; }
        }).toList());
    }

    private static final class Route {
        // Schedule in deliberately different order from priority. Keep the original four-way tie.
        private static final List<TickPriority> PRIORITIES = List.of(
                TickPriority.EXTREMELY_LOW, TickPriority.HIGH, TickPriority.EXTREMELY_HIGH, TickPriority.LOW);
        final TestContext c;
        final ServerWorld world;
        final BigInteger base;
        final String name;
        final boolean verify;
        final Block edit;
        final int start;
        final FrameState frame;
        final List<BlockPos> edits = new ArrayList<>();
        final SignedBoundaryEvidence evidence;
        final long[] ready = {-1, -1, -1, -1};
        long due;
        long lastOrder;
        long observing = -1;
        CompletableFuture<RebaseEngine.Result> selection;
        ServerPlayerEntity player;
        long joined;
        int steps;
        BoatEntity boat;
        double seat;

        Route(TestContext c, ServerWorld world, Boundary edge, int sign, String name, boolean verify) {
            this.c = c;
            this.world = world;
            this.name = name;
            this.verify = verify;
            evidence = new SignedBoundaryEvidence(c, RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey()), name);
            this.base = sign > 0 ? edge.magnitude : edge.magnitude.negate();
            this.start = sign * edge.bias - 1;
            this.edit = sign > 0 ? edge.positive : edge.negative;
            var n = verify ? ExactInteger.parse((sign < 0 ? "-" : "") + edge.expression) : ExactInteger.of(base);
            this.frame = TeleportService.centeredFrame(GameplayPosition.blocks(
                    state(world).space(), n, n, n));
            c.assertTrue(frame.usesCompactDecimal() == (verify && edge.expression.equals("10^4120")),
                    "the radix writer and compact decimal reader must actually use different encodings");
        }

        void append(List<Step> script) {
            script.add(once(() -> selection = engine(world).requestUnoccupied(world, frame)));
            script.add(() -> {
                if (!selection.isDone()) DimensionTicketProbe.pumpNativeTick(world, selection::isDone);
                return selection.isDone();
            });
            script.add(once(() -> {
                var result = selection.join();
                c.assertTrue(result.ok() && state(world).equals(frame) && state(world).usesCompactDecimal() == frame.usesCompactDecimal(),
                        "select " + name + " in requested representation: " + result.message());
                for (int x : new int[]{-1, 0}) for (int z : new int[]{-1, 0}) {
                    // Different Y for each corner detects exchanged columns on restart.
                    var pos = new BlockPos(x, 5 + (x + 1) * 2 + z + 1, z);
                    edits.add(pos);
                    var chunk = world.getChunk(x, z);
                    // Nonempty Superflat extends its authored biome downward. Above the band is void.
                    var biome = base.signum() > 0 ? BiomeKeys.THE_VOID : BiomeKeys.PLAINS;
                    c.assertTrue(chunk.isLightOn(), "unlit chunk at " + name + " " + pos);
                    c.assertTrue(world.getBiome(pos).matchesKey(biome)
                                    && chunk.getBiomeForNoiseGen(x >> 2, pos.getY() >> 2, z >> 2).matchesKey(biome)
                                    && world.getGeneratorStoredBiome(x >> 2, pos.getY() >> 2, z >> 2).matchesKey(biome),
                            "unexpected biome at " + name + " " + pos + " " + world.getBiome(pos).getKey());
                    if (verify) {
                        c.assertTrue(world.getBlockState(pos).isOf(edit), "wrong persisted owner at " + name + " " + pos);
                        c.assertTrue(world.getBlockTickScheduler().isQueued(pos, edit), "lost block tick at " + name + " " + pos);
                        lamp(pos.up(12), true);
                    } else {
                        c.assertTrue(!world.getBlockState(pos).isOf(edit), "unexpected existing edit at " + name);
                        if (base.signum() > 0) c.assertTrue(world.getBlockState(pos).isAir(), "occupied upper void");
                        world.setBlockState(pos, edit.getDefaultState());
                        world.scheduleBlockTick(pos, edit, 10_000_000);
                        c.assertTrue(world.getBlockTickScheduler().isQueued(pos, edit), "missing scheduled edit at " + name);
                    }
                }
                for (int i = 0; i < edits.size(); i++) {
                    var pos = edits.get(i).up(4);
                    if (!verify) {
                        world.setBlockState(pos, edit.getDefaultState());
                        world.scheduleBlockTick(pos, edit, 10_000_000, PRIORITIES.get(i));
                    }
                    c.assertTrue(world.getBlockState(pos).isOf(edit) && world.getBlockTickScheduler().isQueued(pos, edit),
                            "missing priority edit at " + name + " " + pos);
                }
                if (!verify) {
                    for (int x = start - 1; x <= start + 3; x++) for (int z = start - 1; z <= start + 3; z++) {
                        world.setBlockState(new BlockPos(x, start - 1, z), Blocks.STONE.getDefaultState());
                        for (int y = start; y < start + 4; y++)
                            world.setBlockState(new BlockPos(x, y, z), Blocks.AIR.getDefaultState());
                    }
                }
                var receiver = new TerrainPacketConnection();
                player = verify ? player(world.getServer(), world, name, Double.NaN, 0, 0, receiver)
                        : player(world.getServer(), world, name, start, start, start, receiver);
                joined = c.getTick();
            }));
            script.add(until(() -> c.getTick() > joined && player.getServerWorld() == world && !TeleportService.hasPending(player)));
            script.add(() -> {
                player.changeGameMode(GameMode.SURVIVAL);
                player.setNoGravity(true);
                check(verify ? 1 : 0, 0, 0);
                if (verify) {
                    var login = TeleportService.position(player);
                    advance(0, -1, 0);
                    evidence.paste(login);
                    var times = AtomicFiles.read(evidence.file("lamps")).split(" ");
                    due = Long.parseLong(times[0]);
                    lastOrder = Long.parseLong(times[1]);
                }
                return true;
            });
            if (verify) {
                script.add(this::observeLamps);
                script.add(once(() -> {
                    long previous = lastOrder;
                    armLamps();
                    c.assertTrue(queued(edits.get(0).up(12), Blocks.REDSTONE_LAMP).subTickOrder() > previous,
                            "new work reused restored order at " + name);
                }));
                script.add(this::observeLamps);
            }
            // Quarter-block endpoints give an exact, independent oracle including negative floors.
            for (int axis : new int[]{0, 2, 1}) {
                int[] distance = {0};
                script.add(() -> {
                    if (axis == 1 && distance[0] == 0) {
                        player.changeGameMode(GameMode.CREATIVE);
                        player.getAbilities().flying = true;
                    }
                    int tick = ++distance[0];
                    advance(axis, tick <= 8 ? 1 : -1, tick <= 8 ? tick : 16 - tick);
                    return tick == 16;
                });
            }
            script.add(once(() -> player.changeGameMode(GameMode.SURVIVAL)));
            if (verify) appendBoat(script);
            script.add(() -> {
                if (!verify) {
                    advance(0, 1, 1);
                    TeleportService.persistPlayer(player, TeleportService.position(player));
                    evidence.copy(TeleportService.position(player));
                    armLamps();
                    AtomicFiles.write(evidence.file("lamps"), due + " " + lastOrder);
                }
                c.assertTrue(steps == (verify ? 97 : 49), "incomplete signed movement at " + name);
                evidence.terrain(world, base.signum() > 0, start, verify);
                var receipt = evidence.file("ticks");
                var actual = new StringBuilder(name).append("\n");
                long deadline = queued(edits.get(0), edit).triggerTick();
                long previous = Long.MIN_VALUE;
                for (int i = 0; i < 2 * edits.size(); i++) {
                    int corner = i % edits.size();
                    boolean tie = i < edits.size();
                    var pos = edits.get(corner).up(tie ? 0 : 4);
                    var tick = queued(pos, edit);
                    c.assertTrue(tick.triggerTick() == deadline && tick.subTickOrder() > previous
                                    && tick.priority() == (tie ? TickPriority.NORMAL : PRIORITIES.get(corner)),
                            "wrong deadline, insertion order or priority at " + name + " " + pos);
                    previous = tick.subTickOrder();
                    actual.append(pos.asLong()).append(" ").append(tick.triggerTick()).append(" ")
                            .append(tick.priority()).append(" ").append(tick.subTickOrder()).append("\n");
                }
                if (verify) {
                    AtomicFiles.write(evidence.file("reopened-ticks"), actual.toString());
                    var expected = AtomicFiles.read(receipt);
                    c.assertTrue(expected.contentEquals(actual), "wrong restored tick identity at " + name
                            + " expected " + expected + " actual " + actual);
                } else AtomicFiles.write(receipt, actual.toString());
                disconnect(world.getServer(), player);
                world.save(null, true, false);
                ((PhysicalCache)world).unbound$flushPhysical();
                System.out.println("UNBOUND_SIGNED_BOUNDARY " + phase() + " " + name + " steps=" + steps
                        + " compact=" + frame.usesCompactDecimal());
                return true;
            });
        }

        void armLamps() {
            due = world.getTime() + 16;
            for (int i = 0; i < edits.size(); i++) {
                var pos = edits.get(i).up(12);
                world.setBlockState(pos, Blocks.REDSTONE_LAMP.getDefaultState().with(RedstoneLampBlock.LIT, true),
                        Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                world.scheduleBlockTick(pos, Blocks.REDSTONE_LAMP, 16 + i);
                var tick = queued(pos, Blocks.REDSTONE_LAMP);
                c.assertTrue(tick.triggerTick() == due + i, "wrong initial deadline " + name + " " + pos);
                lastOrder = tick.subTickOrder();
                lamp(pos, true);
            }
        }

        void lamp(BlockPos pos, boolean lit) {
            var block = world.getBlockState(pos);
            boolean pending = world.getBlockTickScheduler().isQueued(pos, Blocks.REDSTONE_LAMP);
            c.assertTrue(block.isOf(Blocks.REDSTONE_LAMP) && block.get(RedstoneLampBlock.LIT) == lit && pending == lit,
                    name + " " + pos + " at " + world.getTime() + " expected lit=" + lit + " got " + block + " queued=" + pending);
        }

        // TestManager runs after all worlds. A holder can become ready after this
        // tick's scheduler pass. By the next pass an overdue lamp must be off.
        boolean observeLamps() {
            long now = world.getTime();
            if (observing < 0) observing = now;
            boolean done = true;
            for (int i = 0; i < edits.size(); i++) {
                var pos = edits.get(i).up(12);
                long key = ChunkPos.toLong(pos);
                boolean active = world.isChunkLoaded(key) && world.getChunkManager().isTickingFutureReady(key);
                if (active && ready[i] < 0) ready[i] = now;
                if (ready[i] >= 0) c.assertTrue(active, "lost ticking corner " + name + " " + pos);
                if (now < due + i) {
                    lamp(pos, true);
                    done = false;
                } else if (ready[i] < 0 || now == ready[i]) done = false;
                else lamp(pos, false);
            }
            if (!done && now - Math.max(due, observing) > 400) throw new AssertionError("lamp activation timeout " + name);
            return done;
        }

        OrderedTick<Block> queued(BlockPos pos, Block type) {
            var chunk = world.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            var scheduler = (ChunkTickScheduler<Block>)chunk.getBlockTickScheduler();
            var matches = scheduler.getQueueAsStream().filter(t -> t.type() == type && t.pos().equals(pos)).toList();
            c.assertTrue(matches.size() == 1, "wrong active queue at " + name + " " + pos + " " + matches);
            return matches.get(0);
        }

        /** Submit real serverbound vehicle packets from the last accepted position.
         * Vanilla owns collision, acceptance and the passenger's physical offset. */
        void appendBoat(List<Step> script) {
            script.add(once(() -> {
                boat = new BoatEntity(world, start, start, start);
                // BoatEntity rounds the combined seat displacement to float before adding it to Y.
                seat = (float)(boat.getMountedHeightOffset() + player.getHeightOffset());
                boat.setPosition(start, start - seat, start);
                boat.setNoGravity(true);
                c.assertTrue(world.spawnEntity(boat) && player.startRiding(boat, true), "mount at " + name);
                check(0, 0, 0);
            }));
            for (int axis : new int[]{0, 2, 1}) {
                int[] distance = {0};
                script.add(() -> {
                    int tick = ++distance[0];
                    double v = tick <= 8 ? .25 : -.25;
                    // The fixture has no socket transport to tick the handler for us.
                    player.networkHandler.tick();
                    var buf = new PacketByteBuf(Unpooled.buffer());
                    try {
                        buf.writeDouble(boat.getX() + (axis == 0 ? v : 0));
                        buf.writeDouble(boat.getY() + (axis == 1 ? v : 0));
                        buf.writeDouble(boat.getZ() + (axis == 2 ? v : 0));
                        buf.writeFloat(boat.getYaw());
                        buf.writeFloat(boat.getPitch());
                        new VehicleMoveC2SPacket(buf).apply(player.networkHandler);
                    } finally { buf.release(); }
                    boat.updatePassengerPosition(player);
                    int offset = tick <= 8 ? tick : 16 - tick;
                    c.assertTrue(boat.getControllingPassenger() == player && player.getVehicle() == boat
                                    && boat.getY() + seat == player.getY(), "rider detached at " + name);
                    steps++;
                    check(axis == 0 ? offset : 0, axis == 1 ? offset : 0, axis == 2 ? offset : 0);
                    return tick == 16;
                });
            }
            script.add(once(() -> {
                player.stopRiding();
                boat.discard();
            }));
        }

        void advance(int axis, int direction, int expected) {
            double v = direction * .25;
            // Supply the downward component of a grounded step so the collision path
            // has to find the saved floor. Flight crosses the same boundary vertically.
            player.setVelocity(axis == 0 ? v : 0, axis == 1 ? v : -.0625, axis == 2 ? v : 0);
            player.travel(Vec3d.ZERO);
            player.setVelocity(Vec3d.ZERO);
            c.assertTrue(axis == 1 ? player.getAbilities().flying : player.isOnGround(),
                    "expected " + (axis == 1 ? "flight" : "floor collision") + " at " + name);
            steps++;
            check(axis == 0 ? expected : 0, axis == 1 ? expected : 0, axis == 2 ? expected : 0);
        }

        void check(int dx, int dy, int dz) {
            c.assertTrue(player.getServerWorld() == world && !engine(world).busy(world)
                            && state(world).equals(frame) && !TeleportService.hasPending(player),
                    "no teleport or rebase during movement at " + name);
            var point = TeleportService.position(player);
            c.assertTrue(player.getPos().equals(new Vec3d(start + dx * .25, start + dy * .25, start + dz * .25)),
                    name + " physical pose at step " + steps + " " + player.getPos());
            BigInteger x = floor(dx), y = floor(dy), z = floor(dz);
            c.assertTrue(point.x().absoluteBlock().toBigIntegerExact().equals(x)
                            && point.y().absoluteBlock().toBigIntegerExact().equals(y)
                            && point.z().absoluteBlock().toBigIntegerExact().equals(z)
                            && point.x().fraction().equals(fraction(dx)) && point.y().fraction().equals(fraction(dy))
                            && point.z().fraction().equals(fraction(dz)), name + " logical pose at step " + steps);
            evidence.checkScale(point, x, dx, z, dz);
            var pos = player.getBlockPos();
            var section = LogicalSectionKey.inFrame(state(world).origin(), state(world).verticalOrigin(),
                    pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            var region = section.column().regionAddress();
            c.assertTrue(section.equals(LogicalSectionKey.containing(point))
                            && section.x().toBigIntegerExact().equals(x.shiftRight(4))
                            && section.y().toBigIntegerExact().equals(y.shiftRight(4))
                            && section.z().toBigIntegerExact().equals(z.shiftRight(4))
                            && region.region().x().toBigIntegerExact().equals(x.shiftRight(9))
                            && region.region().z().toBigIntegerExact().equals(z.shiftRight(9)),
                    name + " logical owner at step " + steps);
            c.assertTrue(point.equals(CoordinateText.paste(CoordinateText.command(point), point, -1)),
                    name + " exact copy at step " + steps);
        }

        BigInteger floor(int quarters) {
            return base.add(BigInteger.valueOf(start + Math.floorDiv(quarters, 4)));
        }

        ExactDecimal fraction(int quarters) {
            return ExactDecimal.of(BigDecimal.valueOf(Math.floorMod(quarters, 4) * 25L, 2));
        }
    }
}
