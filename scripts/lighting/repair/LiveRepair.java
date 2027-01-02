package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.light.ChunkSkyLight;

/** Private, single-threaded overlay. No callbacks, shared queues or runtime mode changes. */
public final class LiveRepair extends LongArrayFIFOQueue {
    public interface Access {
        LiveRepair unbound$repair();
        void unbound$swap(LongArrayFIFOQueue old, LongArrayFIFOQueue next);
    }
    public static boolean enabled;
    public static final boolean verify=Boolean.getBoolean("repair.verify");
    private final RepairQueue fifo=new RepairQueue();
    private final Access owner;
    private final LongArrayFIFOQueue raw;
    private ByteBuffer data;
    private int prefix;
    private boolean attached, draining;
    int batches, calls, nativeCalls;

    public LiveRepair(Access owner, LongArrayFIFOQueue raw) {
        super(1);
        this.owner=owner;
        this.raw=raw;
    }

    int prepare(ChunkPos chunk, int bottom, ChunkSkyLight geometry, CanonicalSkyDomain.Domain domain,
                GenerationLightSerialization.PublishedSky field) {
        if (draining) throw new AssertionError("interleaved repair");
        calls++;
        // All bright cells can only require checks. The scalar path preserves them.
        if (field.uniform(15)) return -1;
        if (data==null) data=ByteBuffer.allocateDirect(4096).order(ByteOrder.LITTLE_ENDIAN);
        int possible=0;
        for (int i=0; i<256; i++) {
            int floor=SkyIslandLight.floor(geometry,domain,i&15,bottom,i>>4,Integer.MAX_VALUE);
            data.putInt(i*4,floor);
            if (floor<=bottom+15) possible++;
        }
        // Fewer than 16 possibly direct columns cannot supply 256 missing sources.
        if (possible<16) return -1;
        if (field.uniform(0)) {
            for (int i=1024; i<3072; i+=8) data.putLong(i,0);
        } else field.stageInto(data);
        nativeCalls++;
        int result=RepairQueue.classify(data,bottom);
        if (result<0) throw new AssertionError("invalid input to classifier");
        return offer(BlockPos.asLong(chunk.getStartX(),bottom,chunk.getStartZ()),data,result);
    }

    int offer(long base, ByteBuffer staged, int result) {
        if (draining) throw new AssertionError("interleaved submission");
        if (!fifo.offer(base,staged,result)) return -1;
        if (!attached) {
            prefix=raw.size();
            if ((prefix&1)!=0) throw new AssertionError("unpaired prefix");
            owner.unbound$swap(raw,this);
            attached=true;
        }
        batches++;
        return result;
    }

    @Override public int size() { return raw.size()+fifo.size(); }
    @Override public boolean isEmpty() { return fifo.isEmpty() && raw.isEmpty(); }
    @Override public void enqueue(long word) {
        if (draining) raw.enqueue(word);
        else fifo.enqueue(word);
    }
    @Override public long dequeueLong() {
        draining=true;
        if (prefix>0) {
            prefix--;
            return raw.dequeueLong();
        }
        long word=fifo.dequeueLong();
        if (fifo.isEmpty()) detach();
        return word;
    }
    private void detach() {
        if (!attached || prefix!=0 || fifo.stored()!=0) throw new AssertionError("unexpected detach");
        owner.unbound$swap(this,raw);
        attached=draining=false;
    }
    void idle() {
        if (attached || draining || prefix!=0 || !fifo.isEmpty() || !raw.isEmpty())
            throw new AssertionError("unfinished repair");
    }
    @Override public void clear() {
        raw.clear();
        fifo.clear();
        prefix=0;
        if (attached) detach();
    }
    @Override public void trim() { raw.trim(); }
    @Override public long firstLong() { throw new UnsupportedOperationException(); }
    @Override public long lastLong() { throw new UnsupportedOperationException(); }
    @Override public long dequeueLastLong() { throw new UnsupportedOperationException(); }
    @Override public void enqueueFirst(long word) { throw new UnsupportedOperationException(); }

    // Instrument the actual engine consumer only during verification. Keep positions
    // and flags in order on each lane, including appends made during propagation.
    private static final long[][][] traces=verify ? new long[2][2][1<<20] : null;
    private static final int[][] sizes=new int[2][2];
    private static int active=-1;
    static void begin(int arm) {
        java.util.Arrays.fill(sizes[arm],0);
        active=arm;
    }
    static void finish(int arm) {
        if (active!=arm) throw new AssertionError("wrong observer");
        active=-1;
    }
    static void match(int scene,int index) {
        for (int lane=0; lane<2; lane++) {
            if (!java.util.Arrays.equals(traces[0][lane],0,sizes[0][lane],traces[1][lane],0,sizes[1][lane])
                    || (sizes[0][lane]&1)!=0) throw new AssertionError("different SKY drain at "+scene+" lane "+lane);
        }
        System.out.printf("DRAIN %d %d %d %d%n",scene,index,sizes[0][0]/2,sizes[0][1]/2);
    }
    public static final class Tap extends LongArrayFIFOQueue {
        private LongArrayFIFOQueue inner;
        public void swap(LongArrayFIFOQueue old, LongArrayFIFOQueue next) {
            if (inner != old) throw new AssertionError("unexpected observer queue");
            inner = next;
        }
        private final int lane;
        public Tap(LongArrayFIFOQueue inner, int lane) {
            super(1);
            this.inner=inner;
            this.lane=lane;
        }
        @Override public int size() { return inner.size(); }
        @Override public boolean isEmpty() { return inner.isEmpty(); }
        @Override public void enqueue(long word) { inner.enqueue(word); }
        @Override public long dequeueLong() {
            long word=inner.dequeueLong();
            if (active>=0) traces[active][lane][sizes[active][lane]++]=word;
            return word;
        }
        @Override public void clear() { inner.clear(); }
        @Override public void trim() { inner.trim(); }
    }
}
