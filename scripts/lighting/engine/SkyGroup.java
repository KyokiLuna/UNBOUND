// Isolated probe. Only the caller's test thread can use this worker.
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import java.nio.*;

public final class SkyGroup implements SkyIslandLight.Sweep {
    private static native int scan(ByteBuffer batch, int bottom, int group);
    private static native int borrow(ByteBuffer batch, byte[] light, int bottom, int group);
    private static final int LIMIT = 800, LIGHT = (18*18+16)*4;
    private final boolean borrowed = Boolean.getBoolean("engine.borrow");
    private final int events = borrowed ? LIGHT : LIGHT + 2048;
    private final ByteBuffer batch = ByteBuffer.allocateDirect(events+LIMIT*4).order(ByteOrder.nativeOrder());
    private final IntBuffer words = batch.asIntBuffer();
    private final Thread owner = Thread.currentThread();
    private int calls;
    public SkyGroup() {
        System.load(System.getProperty("engine.kernel"));
        if (borrowed) System.out.println("BORROWED scratch=" + scratchBytes());
    }
    int scratchBytes() { return batch.capacity(); }
    public int calls(){return calls;}
    int write(ChunkNibbleArray output, int[] floors, int group, int y, boolean first) {
        if (owner != Thread.currentThread() || output.getClass() != ChunkNibbleArray.class
                || floors.length != 340) throw new AssertionError();
        if (first) words.put(0, floors);
        var bytes = output.asByteArray();
        int count;
        if (borrowed) {
            int status = borrow(batch, bytes, y, group);
            if (status < 0 || (status >>> 16) > 1) throw new AssertionError("borrow rejected");
            count = status & 65535;
        } else {
            batch.put(LIGHT, bytes);
            count = scan(batch, y, group);
            if (count >= 0) batch.get(LIGHT, bytes);
        }
        if (count < 0 || count > LIMIT) throw new AssertionError("rejection or overflow");
        calls++;
        return count;
    }
    public void emit(ChunkLightProvider<?,?> provider, ChunkPos pos, ChunkNibbleArray output,
                     int[] floors, int group, int y, boolean first) {
        int count = write(output, floors, group, y, first);
        for(int i=0;i<count;i++){
            int value=words.get(events/4+i);
            int top=(value>>>8)&15, last=top-(value>>>24);
            if(last<0)throw new AssertionError("span");
            for(int h=top;h>=last;h--)
                SkyIslandLight.enqueue(provider,BlockPos.asLong(pos.getStartX()+(value&15),y+h,pos.getStartZ()+((value>>>4)&15)),
                                     (value>>>12)&1023);
        }
    }
}
