package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.PhysicalCache;
import dev.kyoki.unbound.gameplay.LogicalRaidAnchors;
import dev.kyoki.unbound.gameplay.LogicalRaidAnchors.Access;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.raid.Raid;
import net.minecraft.village.raid.RaidManager;
import net.minecraft.world.World;

/** Actual installed raid hooks and native persistent-state lifecycle; no live world frame is mutated. */
public final class RaidOwnershipGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 1000)
    public void nativeRaidOwnersRetainRuntimeAndSavedState(TestContext c) {
        if (skip(c, "nativeRaidOwnersRetainRuntimeAndSavedState", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections")));
        c.assertTrue(world != null, "actual canonical logical world exists");
        var frame = state(world); var center = new BlockPos(37, 300, 41);
        var raid = new Raid(701, world, center);
        var access = (Access)raid;
        c.assertTrue(access.unbound$raidAnchors().trusted(), "actual fresh native constructor captures authoritative frame");
        Object bar = field(raid, "bar"), raiders = field(raid, "waveToRaiders"), captains = field(raid, "waveToCaptain");
        var moved = center.add(3, -2, 5); var spawn = moved.add(7, 1, -9);
        access.unbound$raidCenter(moved); access.unbound$raidSpawn(Optional.of(spawn));
        c.assertTrue(raid.getCenter().equals(moved), "native getters observe ordinary raid center updates");
        c.assertTrue(access.unbound$raidAnchors().address(LogicalRaidAnchors.CENTER).equals(frame.capture(moved.getX(), moved.getY(), moved.getZ())),
                "ordinary native update acquires exact logical identity in its installed view");
        var saved = raid.writeNbt(new NbtCompound());
        c.assertTrue(saved.contains(LogicalRaidAnchors.TAG), "actual native writer persists logical ownership");
        var reopened = new Raid(world, saved);
        c.assertTrue(reopened.getCenter().equals(moved) && ((Access)reopened).unbound$raidSpawn().equals(Optional.of(spawn)),
                "actual native NBT constructor restores center and optional precomputed spawn");
        c.assertTrue(saved.equals(reopened.writeNbt(new NbtCompound())), "native counters, state and exact addresses survive reload");

        var managerNbt = new NbtCompound(); managerNbt.putInt("NextAvailableID", 702); managerNbt.putInt("Tick", 19);
        var raids = new NbtList(); raids.add(saved.copy()); managerNbt.put("Raids", raids);
        RaidManager manager = RaidManager.fromNbt(world, managerNbt); Raid retained = manager.getRaid(701);
        Object retainedBar = field(retained, "bar"), retainedRaiders = field(retained, "waveToRaiders");
        ((PhysicalCache)(Object)manager).unbound$purgePhysicalCache();
        c.assertTrue(manager.getRaid(701) == retained && field(retained, "bar") == retainedBar && field(retained, "waveToRaiders") == retainedRaiders,
                "native cache transition preserves manager, raid, bossbar and raider-set identities");
        c.assertTrue(manager.writeNbt(new NbtCompound()).getList("Raids", NbtElement.COMPOUND_TYPE).size() == 1,
                "retained native raid remains in actual persistent state");
        c.assertTrue(field(raid, "bar") == bar && field(raid, "waveToRaiders") == raiders && field(raid, "waveToCaptain") == captains,
                "ordinary hook use never replaces native collections or bossbar");

        // A detached saved owner outside the current window must not operate on this same physical
        // village position. Its exact persisted address is explicit; no live world origin is moved.
        var parkedState = new LogicalRaidAnchors.State(); parkedState.store(GameplayAddressPersistence.store(server));
        parkedState.created(frame.movedPages(20), Map.of(LogicalRaidAnchors.CENTER, moved, LogicalRaidAnchors.SPAWN, spawn));
        var parkedNbt = saved.copy(); parkedNbt.putInt("Id", 704); parkedState.write(parkedNbt);
        var parked = new Raid(world, parkedNbt); var parkedBefore = parked.writeNbt(new NbtCompound());
        int loadedBeforeParked = world.getChunkManager().getLoadedChunkCount(); parked.tick();
        c.assertTrue(!parked.isActive() && ((Access)parked).unbound$raidAnchors().trusted()
                        && !((Access)parked).unbound$raidVisible(),
                "known out-of-window native raid pauses without deleting its trusted owner");
        c.assertTrue(parkedBefore.equals(parked.writeNbt(new NbtCompound()))
                        && loadedBeforeParked == world.getChunkManager().getLoadedChunkCount(),
                "out-of-window native tick preserves clocks and saved owner without loading reused terrain");
        c.assertTrue(LogicalRaidAnchors.visible(List.of(parked, retained)).equals(List.of(retained)),
                "debug/native position consumers only receive projected current-window owners");

        var legacyNbt = saved.copy(); legacyNbt.remove(LogicalRaidAnchors.TAG);
        var legacy = new Raid(world, legacyNbt); var before = legacy.writeNbt(new NbtCompound());
        int loaded = world.getChunkManager().getLoadedChunkCount(); legacy.tick();
        c.assertTrue(!legacy.isActive() && !((Access)legacy).unbound$raidAnchors().trusted(),
                "unproven historical raid is suspended instead of binding reused native coordinates");
        c.assertTrue(before.equals(legacy.writeNbt(new NbtCompound())) && world.getChunkManager().getLoadedChunkCount() == loaded,
                "suspended actual native tick consumes no clocks and loads no unrelated terrain");
        var vanilla = new Raid(703, server.getOverworld(), center);
        c.assertTrue(vanilla.getCenter().equals(center) && vanilla.isActive() && !vanilla.writeNbt(new NbtCompound()).contains(LogicalRaidAnchors.TAG),
                "foreign native dimensions keep unchanged raid behavior and format");
        c.complete();
    }

    private static Object field(Raid raid, String name) {
        try { var field = Raid.class.getDeclaredField(name); field.setAccessible(true); return field.get(raid); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Native raid identity fixture cannot read " + name, failure); }
    }
}
