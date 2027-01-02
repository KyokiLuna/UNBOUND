package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.light.ChunkLightProvider;

/** One fresh column only. Caches 8 bytes of native transfer masks per 16 vertical cells.
 * Appends from neighbor propagation go behind the remaining compact prefix. */
final class West extends LongArrayFIFOQueue {
    private static final Direction[] TOWARD={Direction.UP,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private static final long[] FLAGS=new long[4];
    static {
        for(int i=0;i<4;i++) FLAGS[i]=ChunkLightProvider.class_8531.method_51574(14,true,TOWARD[i].getOpposite());
    }
    final long[] masks=new long[256*107];
    private int remaining,index,base;
    private long next,flags;
    private boolean pending;
    private LiveRepair.Access owner;
    private LongArrayFIFOQueue raw;

    West(){super(1);}
    void install(LiveRepair.Access access,LongArrayFIFOQueue queue,int low,int pairs) {
        if(raw!=null || remaining!=0 || pending || !queue.isEmpty() || pairs<=0)
            throw new AssertionError("unexpected prefix");
        owner=access;
        raw=queue;
        base=low;
        index=-1;
        next=0;
        remaining=2*pairs;
        access.unbound$swap(queue,this);
    }
    @Override public boolean isEmpty(){return remaining==0 && (raw==null || raw.isEmpty());}
    @Override public int size(){return remaining+(raw==null ? 0 : raw.size());}
    @Override public void enqueue(long value){raw.enqueue(value);}
    @Override public long dequeueLong(){
        if(remaining<=0)throw new AssertionError("stale owner");
        --remaining;
        if(pending){
            pending=false;
            if(remaining==0){
                if(next!=0)throw new AssertionError("truncated mask");
                while(++index<masks.length) if(masks[index]!=0)throw new AssertionError("undrained column");
                owner.unbound$swap(this,raw);
                owner=null;
                raw=null;
            }
            return flags;
        }
        while(next==0)next=masks[++index];
        int bit=Long.numberOfTrailingZeros(next);
        next&=next-1;
        int direction=bit&3;
        flags=FLAGS[direction];
        pending=true;
        long source=BlockPos.asLong((index&15)-16,base+16*(index>>8)+(bit>>2),(index>>4)&15);
        return BlockPos.offset(source,TOWARD[direction]);
    }
    @Override public void clear(){throw new UnsupportedOperationException();}
}
