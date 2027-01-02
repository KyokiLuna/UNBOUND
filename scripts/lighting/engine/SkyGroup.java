// Isolated probe. Only the caller's test thread can use this worker.
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import java.nio.*;

public final class SkyGroup implements SkyIslandLight.Sweep {
    private static native int scan(ByteBuffer batch, int bottom, int group);
    private static final int LIGHT = (18*18+16)*4, EVENTS = LIGHT+2048;
    private final ByteBuffer batch = ByteBuffer.allocateDirect(EVENTS+256*6*4).order(ByteOrder.nativeOrder());
    private final IntBuffer words = batch.asIntBuffer();
    private final Thread owner = Thread.currentThread();
    private int calls;
    public SkyGroup() { System.load(System.getProperty("engine.kernel")); }
    public int calls(){return calls;}
    public void emit(ChunkLightProvider<?,?> provider, ChunkPos pos, ChunkNibbleArray output,
                     int[] floors, int group, int y, boolean first) {
        if(owner!=Thread.currentThread() || output.getClass()!=ChunkNibbleArray.class)throw new AssertionError();
        if(first) words.put(0,floors);
        var bytes = output.asByteArray();
        batch.put(LIGHT,bytes);
        int count = scan(batch,y,group);
        if(count<0||count>256*6)throw new AssertionError("rejection or overflow");
        calls++;
        batch.get(LIGHT,bytes);
        for(int i=0;i<count;i++){
            int value=words.get(EVENTS/4+i);
            int top=(value>>>8)&15, last=top-(value>>>24);
            if(last<0)throw new AssertionError("span");
            for(int h=top;h>=last;h--)
                SkyIslandLight.enqueue(provider,BlockPos.asLong(pos.getStartX()+(value&15),y+h,pos.getStartZ()+((value>>>4)&15)),
                                     (value>>>12)&1023);
        }
    }
}
