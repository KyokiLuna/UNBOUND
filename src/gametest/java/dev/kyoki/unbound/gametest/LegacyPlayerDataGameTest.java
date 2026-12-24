package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Dynamic;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.PlayerFrames;
import dev.kyoki.unbound.spatial.ExactInteger;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtFloat;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.WorldSavePath;
import net.minecraft.world.WorldSaveHandler;
import net.minecraft.world.level.storage.LevelStorage;

/** Native file loading must translate the original returned NBT before a data fix makes a copy. */
public class LegacyPlayerDataGameTest implements FabricGameTest {
    // This short fixture must start its native deadline after the shared rebase batch releases the world.
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "legacyPlayerData", tickLimit = 2000)
    public void legacyPlayerReturnedVehicleUsesCurrentFrame(TestContext c) {
        if (skip(c, "legacyPlayerReturnedVehicleUsesCurrentFrame", "single", "verify")) return;
        var world = flat(c);
        run(c, List.of(lazy(() -> {
            var inherited = state(world);
            var historical = FrameState.zero(inherited.space()).moved(ExactInteger.of(7), ExactInteger.of(-3), ExactInteger.ZERO);
            return List.of(once(() -> checkLoadedPlayer(c, world, false)),
                    select(c, world, historical), once(() -> checkLoadedPlayer(c, world, true)),
                    select(c, world, inherited));
        })));
    }

    private static Step select(TestContext c, ServerWorld world, FrameState target) {
        return lazy(() -> {
            var move = engine(world).requestUnoccupied(world, target);
            return List.of(() -> {
                DimensionTicketProbe.pumpNativeTick(world, move::isDone);
                if (!move.isDone()) return false;
                c.assertTrue(move.join().ok() && state(world).equals(target), "player fixture frame selection: " + move.join().message());
                return true;
            });
        });
    }

    private static void checkLoadedPlayer(TestContext c, ServerWorld world, boolean legacy) {
        var server = world.getServer();
        UUID playerId = UUID.nameUUIDFromBytes("unbound-legacy-copied-datafix".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var file = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(playerId + ".dat");
        boolean created = false;
        try {
            c.assertTrue(!Files.exists(file), "fixture must not replace an existing player file");
            var current = state(world);
            var old = current.moved(ExactInteger.ONE.negate(), ExactInteger.ZERO, ExactInteger.ZERO);
            NbtCompound stored = new NbtCompound();
            stored.putUuid("UUID", playerId);
            stored.putString("Dimension", world.getRegistryKey().getValue().toString());
            stored.putInt("DataVersion", 0);
            stored.put("Pos", doubles(131082.5, 80, 19.5));
            stored.put("Motion", doubles(0, 0, 0));
            NbtList rotation = new NbtList();
            rotation.add(NbtFloat.of(0)); rotation.add(NbtFloat.of(0));
            stored.put("Rotation", rotation);
            NbtCompound vehicle = new NbtCompound();
            vehicle.putString("id", "minecraft:boat");
            vehicle.putUuid("UUID", UUID.nameUUIDFromBytes("unbound-legacy-mount".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            vehicle.put("Pos", doubles(131082.5, 80, 19.5));
            NbtCompound root = new NbtCompound();
            root.put("Entity", vehicle);
            root.putUuid("Attach", vehicle.getUuid("UUID"));
            stored.put("RootVehicle", root);
            String dimension = world.getRegistryKey().getValue().toString();
            if (legacy) {
                // A literal historical sector triple, one X sector behind (7,-3,0).
                var stamp = new NbtCompound();
                stamp.putString(dimension, "6,-3,0");
                stored.put(PlayerFrames.KEY, stamp);
            } else {
                var rootPath = server.getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
                PlayerFrames.stamp(stored, key -> Optional.of(old), rootPath);
                var json = stored.getCompound(PlayerFrames.KEY).getString(dimension);
                c.assertTrue(FrameState.fromJson(json, rootPath).equals(old), "paged stamp preserves the inherited frame");
            }
            c.assertTrue(stored.contains(PlayerFrames.KEY, NbtElement.COMPOUND_TYPE), "fixture has a player frame stamp");
            Files.createDirectories(file.getParent());
            Files.createFile(file);
            created = true;
            NbtIo.writeCompressed(stored, file.toFile());
            NbtCompound[] dataFixInput = new NbtCompound[1], dataFixCopy = new NbtCompound[1];
            DataFixer copyingFixer = (DataFixer)Proxy.newProxyInstance(DataFixer.class.getClassLoader(), new Class<?>[]{DataFixer.class}, (proxy, method, args) -> {
                if (method.getName().equals("update")) {
                    var dynamic = (Dynamic<?>)args[1];
                    dataFixInput[0] = (NbtCompound)dynamic.getValue();
                    dataFixCopy[0] = dataFixInput[0].copy();
                    return new Dynamic<NbtElement>(NbtOps.INSTANCE, dataFixCopy[0]);
                }
                return method.invoke(server.getDataFixer(), args);
            });
            var sessionField = MinecraftServer.class.getDeclaredField("session");
            sessionField.setAccessible(true);
            var saves = new WorldSaveHandler((LevelStorage.Session)sessionField.get(server), copyingFixer);
            var player = new ServerPlayerEntity(server, world, new GameProfile(playerId, "legacy-copied-fix"));
            NbtCompound returned = saves.loadPlayerData(player);
            c.assertTrue(returned != null, "native file/player load succeeds");
            c.assertTrue(dataFixInput[0] == returned && dataFixCopy[0] != returned, "native load returns the original while the data fixer supplies a distinct compound");
            c.assertTrue(player.getX() == 10.5 && player.getY() == 80 && player.getZ() == 19.5,
                    "native load translates the player from " + (legacy ? "historical" : "paged") + " frame");
            c.assertTrue(returned.getCompound("RootVehicle").getCompound("Entity").getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(0) == 10.5,
                    "PlayerManager must receive translated original RootVehicle NBT, not the old frame");
            c.assertTrue(!returned.contains(PlayerFrames.KEY), "the original stamp is consumed before data fixing");
            PlayerFrames.translate(dataFixCopy[0], PlayerFrames.liveFrames(server.getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize()));
            c.assertTrue(dataFixCopy[0].getList("Pos", NbtElement.DOUBLE_TYPE).getDouble(0) == 10.5, "the second Entity.readNbt translation remains idempotent");
            NbtCompound onDisk = NbtIo.readCompressed(file.toFile());
            c.assertTrue(onDisk.equals(stored),
                    "loading translates in memory and leaves the saved file untouched");
        } catch (ReflectiveOperationException | java.io.IOException failure) {
            throw new RuntimeException(failure);
        } finally {
            if (created) try { Files.deleteIfExists(file); } catch (java.io.IOException failure) { throw new RuntimeException(failure); }
        }
    }

    private static NbtList doubles(double... values) {
        NbtList list = new NbtList();
        for (double value : values) list.add(NbtDouble.of(value));
        return list;
    }
}
