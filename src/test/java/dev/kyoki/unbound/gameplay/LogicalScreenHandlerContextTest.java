package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class LogicalScreenHandlerContextTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void sameNativeHandlerAndContextResolveExactSymbolicPageAnchorThroughSignedAxes() throws Exception {
        SharedConstants.createGameVersion(); Bootstrap.initialize();
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        FrameState before = new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge.negate(), 7);
        var frame = new AtomicReference<>(before);
        var source = new BlockPos.Mutable(131073, 300, -131070);
        var original = source.toImmutable();
        ScreenHandlerContext context = new LogicalScreenHandlerContext(null, source, frame::get, () -> -768, () -> 768);
        var handler = new CraftingScreenHandler(17, new PlayerInventory(null), context);
        var contextField = CraftingScreenHandler.class.getDeclaredField("context"); contextField.setAccessible(true);
        assertSame(context, contextField.get(handler));
        assertEquals(original, context.get((world, pos) -> pos).orElseThrow());
        var writes = new ArrayList<BlockPos>(); context.run((world, pos) -> writes.add(pos));
        source.set(9, 9, 9); // A mutable caller position is not the logical anchor.

        FrameState after = before.moved(ExactInteger.ONE, ExactInteger.ONE.negate(), ExactInteger.ZERO).movedPages(1);
        frame.set(after); BlockPos moved = new BlockPos(1, 44, 2);
        assertEquals(moved, context.get((world, pos) -> pos).orElseThrow());
        assertEquals(before.capture(original.getX(), original.getY(), original.getZ()),
                after.capture(moved.getX(), moved.getY(), moved.getZ()), "native coordinates identify the same exact symbolic anchor");
        var slots = new HashMap<BlockPos, String>(); slots.put(original, "unrelated old physical slot"); slots.put(moved, "retained logical workbench");
        assertEquals("retained logical workbench", context.get((world, pos) -> slots.get(pos)).orElseThrow());
        context.run((world, pos) -> writes.add(pos));
        assertEquals(java.util.List.of(original, moved), writes);
        assertEquals(17, handler.syncId); assertSame(context, contextField.get(handler), "same native handler keeps the same context instance");
        frame.set(before);
        assertEquals(original, context.get((world, pos) -> pos).orElseThrow(), "return projection never accumulates floating-point translations");
    }

    @Test void inaccessibleOrForeignFrameNeverInvokesAStalePhysicalSlotCallback() {
        var frame = new AtomicReference<>(FrameState.zero(SPACE));
        ScreenHandlerContext context = new LogicalScreenHandlerContext(null, new BlockPos(2, 300, 3), frame::get, () -> -768, () -> 768);
        int[] calls = {0};
        frame.set(frame.get().movedPages(10));
        assertTrue(context.get((world, pos) -> { calls[0]++; return pos; }).isEmpty());
        context.run((world, pos) -> calls[0]++);
        frame.set(FrameState.zero(new SpaceId("unbound:the_nether")));
        assertTrue(context.get((world, pos) -> { calls[0]++; return pos; }).isEmpty());
        frame.set(null); context.run((world, pos) -> calls[0]++);
        assertEquals(0, calls[0]);
        frame.set(FrameState.zero(SPACE).movedPages(1));
        assertEquals(new BlockPos(2, 44, 3), context.get((world, pos) -> pos).orElseThrow());
        assertThrows(IllegalStateException.class, () -> context.get((world, pos) -> { throw new IllegalStateException("native getter failure"); }));
        assertThrows(NullPointerException.class, () -> context.get((world, pos) -> null));
    }

    @Test void vanillaFactoryAndEmptyContextRetainNativeBehavior() {
        var position = new BlockPos.Mutable(1, 2, 3);
        assertNull(LogicalScreenHandlerContext.forWorld(null, position));
        ScreenHandlerContext vanilla = ScreenHandlerContext.create(null, position);
        assertFalse(vanilla instanceof LogicalScreenHandlerContext);
        assertSame(position, vanilla.get((world, pos) -> pos).orElseThrow());
        position.set(4, 5, 6);
        assertEquals(position, vanilla.get((world, pos) -> pos).orElseThrow(), "vanilla's original mutable-position closure is unchanged");
        int[] calls = {0}; ScreenHandlerContext.EMPTY.run((world, pos) -> calls[0]++); assertEquals(0, calls[0]);
    }
}
