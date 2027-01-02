package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.CanonicalSkyDomain;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.*;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.light.*;
import java.nio.*;

/** Shadow only. Read the working light after any checks and decreases, before the first direct source. */
public final class Dense {
    public interface Access {
        GenerationLightQueue unbound$directQueue();
    }
    private static final java.lang.invoke.MethodHandle SET;
    private static final boolean ENABLED=Boolean.getBoolean("repair.apply");
    static {
        try {
            SET=java.lang.invoke.MethodHandles.privateLookupIn(net.minecraft.world.chunk.light.LightStorage.class,
                java.lang.invoke.MethodHandles.lookup()).findVirtual(net.minecraft.world.chunk.light.LightStorage.class,
                "set",java.lang.invoke.MethodType.methodType(void.class,long.class,int.class));
        } catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);}
    }
    private int eligible,handled;
    public static boolean take(Object provider,long p,long flags,int level){
        if(flags!=3071L || level!=15 || !(provider instanceof Access access))return false;
        GenerationLightQueue queue=access.unbound$directQueue();
        if(queue==null || queue.dense==null)return false;
        return queue.dense.apply(p);
    }
    private boolean apply(long p){
        if(next==0 || source!=p)return false;
        int x=BlockPos.unpackLongX(p)&15,y=BlockPos.unpackLongY(p)&15,z=BlockPos.unpackLongZ(p)&15;
        if(x==0 || x==15 || y==0 || y==15 || z==0 || z==15)return false;
        // Check all six working levels on the owner thread. The eligible batch
        // has only default AIR geometry and all six targets stay inside it.
        var layer=sky.lightStorage.storage.get(section);
        if(layer==null || layer.get(x,y,z)!=15 || layer.get(x-1,y,z)<14 || layer.get(x+1,y,z)<14 ||
            layer.get(x,y,z-1)<14 || layer.get(x,y-1,z)<14 || layer.get(x,y+1,z)<14 ||
            mask!=(layer.get(x,y,z+1)<14?2:0))throw new AssertionError("interior divergence");
        eligible++;
        if(!ENABLED)return false;
        handled++;
        if(mask==2){
            long dest=BlockPos.offset(p,Direction.SOUTH);
            try {SET.invokeExact((LightStorage<?>)sky.lightStorage,dest,14);}
            catch(Throwable t){throw new AssertionError(t);}
            sky.method_51566(dest,ChunkLightProvider.class_8531.method_51574(14,true,Direction.NORTH));
        }
        return true;
    }

    static { System.load(System.getProperty("repair.library")); }
    private static native int wave(ByteBuffer buf,int carry,int next);
    private final ByteBuffer buf=ByteBuffer.allocateDirect(2592).order(ByteOrder.LITTLE_ENDIAN);
    private static final Direction[] TOWARD={Direction.UP,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private long section, origin,source,pending;
    private int next,expected,observed,outside,inside,mask;
    private boolean second;
    private final ChunkSkyLightProvider sky;

    Dense(ChunkSkyLightProvider provider){sky=provider;}
    static boolean aligned(long p,long flags){
        return flags==3071L && BlockPos.unpackLongY(p)>=320 &&
            ((BlockPos.unpackLongX(p)|BlockPos.unpackLongZ(p)|BlockPos.unpackLongY(p))&15)==0;
    }
    static long pos(long p,int i){
        return BlockPos.asLong(BlockPos.unpackLongX(p)+((i>>4)&15),BlockPos.unpackLongY(p)+(i&15),BlockPos.unpackLongZ(p)+(i>>8));
    }
    private void metric(String name,int value){NativeGenerationProbe.countDense(sky,name,value);}
    void start(long p) {
        if(next!=0)throw new AssertionError("overlapping section");
        metric("full",1);
        origin=p;
        section=ChunkSectionPos.fromBlockPos(p);
        var domain=CanonicalSkyDomain.of(sky);
        int y=BlockPos.unpackLongY(p);
        var owner=sky.getChunk(BlockPos.unpackLongX(p)>>4,BlockPos.unpackLongZ(p)>>4);
        if(owner instanceof WrapperProtoChunk wrap)owner=wrap.getWrappedChunk();
        if(domain==null || !domain.island(y) || !domain.geometry(y) || !domain.geometry(y+15) ||
           !(owner instanceof Chunk chunk) || (chunk.getClass()!=ProtoChunk.class && chunk.getClass()!=WorldChunk.class)
           || y<chunk.getBottomY() || y+16>chunk.getTopY()){
            metric("other",1);return;
        }
        var geometry=chunk.getSection(chunk.getSectionIndex(y));
        var layer=sky.lightStorage.storage.get(section);
        if(!geometry.isEmpty()||geometry.hasAny(state->state!=Blocks.AIR.getDefaultState()) ||
            layer==null||layer.getClass()!=ChunkNibbleArray.class){
            metric("other",1);return;
        }
        for(int i=0;i<256;i++){
            int bits=0;
            for(int j=0;j<16;j++) if(layer.get(i&15,j,i>>4)<14)bits|=1<<j;
            buf.putShort(2*i,(short)bits);
        }
        for(int i=512;i<544;i+=8)buf.putLong(i,0);
        expected=wave(buf,0,0);
        if(expected<0)throw new AssertionError("bad kernel");
        metric("air",1);metric("predicted",expected);
        eligible=handled=0;
        observed=outside=inside=0;
        read(p,3071L);
    }
    void read(long p,long flags){
        if(flags!=3071L||p!=pos(origin,next))throw new AssertionError("source changed");
        source=p;
        mask=(int)(buf.getLong(544+8*(next>>4)) >>> (4*(next&15)))&15;
        next++;
    }
    void append(long word){
        if(next==0)return;
        if(!second){pending=word;second=true;return;}
        second=false;
        if(ChunkSectionPos.fromBlockPos(pending)!=section){outside++;return;}
        if(mask==0)throw new AssertionError("extra secondary at "+BlockPos.fromLong(source));
        int index=Integer.numberOfTrailingZeros(mask);
        Direction dir=TOWARD[index];
        if(pending!=BlockPos.offset(source,dir) || word!=ChunkLightProvider.class_8531.method_51574(14,true,dir.getOpposite()))
            throw new AssertionError("wrong secondary at "+BlockPos.fromLong(source)+" target "+BlockPos.fromLong(pending)+" flags "+word+" mask "+mask);
        mask&=mask-1;
        observed++;
        int x=BlockPos.unpackLongX(source)&15,y=BlockPos.unpackLongY(source)&15,z=BlockPos.unpackLongZ(source)&15;
        if(x>0&&x<15&&y>0&&y<15&&z>0&&z<15)inside++;
    }
    boolean advance(){
        if(next==0)return false;
        if(second||mask!=0)throw new AssertionError("missing secondary at "+BlockPos.fromLong(source)+" mask "+mask);
        if(next<4096)return true;
        if(observed!=expected)throw new AssertionError("wrong total");
        if(eligible!=2744 || handled!=(ENABLED?2744:0))throw new AssertionError("incomplete interior");
        metric("eligible",eligible);metric("handled",handled);
        metric("completed",1);metric("observed",observed);metric("outside",outside);metric("interior",inside);
        next=0;return false;
    }
}
