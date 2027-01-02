package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.lang.invoke.*;
import java.nio.*;
import java.util.Map;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.*;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.light.*;

// Private D167 test only. A fresh independent provider, no other writers,
// no queued checks or decreases, no sparse layer, every source is direct.
// A failed assertion discards this test process, never a live provider.
final class Dense {
    static native int wave(ByteBuffer buf, int carry, int next);
    private final ByteBuffer buf=ByteBuffer.allocateDirect(2048).order(ByteOrder.LITTLE_ENDIAN);
    private static final MethodHandle SET;
    static {
        try {
            SET=MethodHandles.privateLookupIn(LightStorage.class,MethodHandles.lookup())
                .findVirtual(LightStorage.class,"set",MethodType.methodType(void.class,long.class,int.class));
        } catch(ReflectiveOperationException e) {throw new ExceptionInInitializerError(e);}
    }
    private static void write(LightStorage<?> store,long pos,int value) {
        try {SET.invokeExact(store,pos,value);}
        catch(Throwable t){throw new AssertionError(t);}
    }
    private static void expect(LongArrayFIFOQueue queue,long pos,long flags) {
        if(queue.dequeueLong()!=pos || queue.dequeueLong()!=flags)throw new AssertionError("unexpected repair stream");
    }
    private static void spread(LightStorage<?> store,LongArrayFIFOQueue queue,long pos,Direction from) {
        write(store,pos,14);
        queue.enqueue(pos);
        queue.enqueue(ChunkLightProvider.class_8531.method_51574(14,true,from));
    }
    private static boolean bright(ChunkNibbleArray layer) {
        if(layer==null || layer.getClass()!=ChunkNibbleArray.class)return false;
        if(layer.isArrayUninitialized())return layer.isUninitialized(15);
        for(byte b:layer.asByteArray())if(b!=-1)return false;
        return true;
    }
    void apply(LightingProvider lp,Map<Long,ProtoChunk> geometry,int bottom,int layers){
        var sky=(ChunkSkyLightProvider)lp.get(LightType.SKY);
        var store=sky.lightStorage;
        var queue=((LiveRepair.Access)(Object)sky).unbound$increase();
        if(queue.size()!=2*layers*4352)throw new AssertionError("queue size");
        var column=geometry.get(ChunkPos.toLong(-1,0));
        if(column.getBottomY()!=bottom || column.countVerticalSections()!=layers ||
                sky.getChunk(-2,0)!=null || SkyIslandLight.groupBottom(bottom)!=bottom) throw new AssertionError("geometry");
        for(int s=0;s<layers;s++){
            int y=(bottom>>4)+s;
            var p=ChunkSectionPos.from(-1,y,0);
            var layer=sky.getLightSection(p);
            if(layer==null || !layer.isUninitialized(0) || !column.getSection(s).isEmpty() ||
                    column.getSection(s).hasAny(st->st!=Blocks.AIR.getDefaultState())) throw new AssertionError("not open/dark");
            if(!bright(sky.getLightSection(ChunkSectionPos.from(0,y,0))) ||
               !bright(sky.getLightSection(ChunkSectionPos.from(-1,y,1))) ||
               !bright(sky.getLightSection(ChunkSectionPos.from(-1,y,-1)))) throw new AssertionError("unprotected face");
        }
        // Outside the provider's x/z geometry native lighting uses bedrock.
        // Top padding above 2031 must be absent or already bright.
        int stop=(bottom>>4)+layers;
        var top=ChunkSectionPos.from(-1,stop,0);
        if(store.hasSection(top.asLong())&&!bright(sky.getLightSection(top)))throw new AssertionError("unprotected top");
        int total=0;
        for(int s=0;s<layers;s++){
            int base=bottom+16*s;
            boolean carry=SkyIslandLight.groupBottom(base)<base;
            boolean next=s+1<layers&&SkyIslandLight.groupBottom(base+16)<=base;
            for(int j=0;j<512;j+=8)buf.putLong(j,-1L);
            int count=wave(buf,carry?1:0,next?1:0);
            if(count<0)throw new AssertionError("kernel failure");
            int pairs=0;
            for(int i=0;i<256;i++){
                int x=(i&15)-16,z=i>>4,k=512+i*6;
                int up=buf.getShort(k)&65535,south=buf.getShort(k+2)&65535,east=buf.getShort(k+4)&65535;
                for(int j=0;j<16;j++){
                    long pos=BlockPos.asLong(x,base+j,z);
                    expect(queue,pos,3071L);
                    write(store,pos,15);
                    int bit=1<<j;
                    if((up&bit)!=0){spread(store,queue,BlockPos.offset(pos,Direction.UP),Direction.DOWN);pairs++;}
                    if((south&bit)!=0){spread(store,queue,BlockPos.offset(pos,Direction.SOUTH),Direction.NORTH);pairs++;}
                    if((east&bit)!=0){spread(store,queue,BlockPos.offset(pos,Direction.EAST),Direction.WEST);pairs++;}
                }
            }
            if(count!=pairs)throw new AssertionError("secondary count");
            total+=pairs;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)
                expect(queue,BlockPos.asLong(0,base+y,z),2319L);
        }
        if(total!=438265 || ((LiveRepair.Access)(Object)sky).unbound$increase().size()!=total*2)
            throw new AssertionError("secondary total "+total);
    }
    void controls(){
        var random=new java.util.Random(0x1c0344);
        ByteBuffer bad=ByteBuffer.allocateDirect(2049);
        if(wave(null,0,0)!=-1||wave(bad,0,0)!=-1||wave(bad.slice(1,2048),0,0)!=-1||
                wave(buf,-1,0)!=-1||wave(buf,0,2)!=-1)throw new AssertionError("malformed dispatch");
        int total=0;
        for(int c=0;c<256;c++){
            boolean carry=(c&1)!=0,next=(c&2)!=0;
            int[] levels=new int[4352];
            for(int i=0;i<256;i++){
                int bits=0;
                for(int y=0;y<16;y++){
                    int value=c<4?0:c<8?14:random.nextInt(5)==0?14:random.nextInt(14);
                    if(value<14)bits|=1<<y;
                    levels[i*16+y]=carry&&y==0?14:value;
                }
                buf.putShort(2*i,(short)bits);
            }
            int count=wave(buf,carry?1:0,next?1:0), expected=0;
            for(int i=0;i<256;i++)for(int y=0;y<16;y++){
                int index=16*i+y;
                levels[index]=15;
                for(int dir=0;dir<3;dir++){
                    int dest=switch(dir) {
                        case 0 -> y<15?index+1:next?4096+i:-1;
                        case 1 -> i<240?index+256:-1;
                        default -> (i&15)<15?index+16:-1;
                    };
                    boolean write=dest>=0 && levels[dest]<14;
                    if(write){expected++;levels[dest]=14;}
                    if(write!=((buf.getShort(512+6*i+dir*2)&(1<<y))!=0))
                        throw new AssertionError("wrong secondary direction "+dir+" case "+c);
                }
            }
            if(count!=expected)throw new AssertionError("bad mask count");
            total+=count;
        }
        System.out.println("TRANSITIONS 256 "+total);
    }
}
