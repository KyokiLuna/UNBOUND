package dev.kyoki.unbound.worldgen;

import com.sun.management.ThreadMXBean;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.io.BufferedInputStream;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.util.math.BlockPos;

/** Replay pre-resolved floor grids and effective nibbles. Excludes live propagation and light publication. */
public final class RepairBench {
    record Section(long base, int bottom, int[] floors, byte[] light, int status) {}
    static final ThreadMXBean cpu = (ThreadMXBean)ManagementFactory.getThreadMXBean();
    static final long tid = Thread.currentThread().getId();
    static final ByteBuffer data = ByteBuffer.allocateDirect(4096).order(ByteOrder.LITTLE_ENDIAN);
    static final java.nio.IntBuffer ints = data.asIntBuffer();
    static final RepairQueue candidate = new RepairQueue();
    static final GenerationLightQueue raw = (GenerationLightQueue)GenerationLightQueue.install(new LongArrayFIFOQueue());
    static Section[] read(Path path) throws Exception {
        long length=Files.size(path);
        if (length%4112!=0 || length==0) throw new AssertionError("partial trace");
        var input=new Section[Math.toIntExact(length/4112)];
        var bytes=ByteBuffer.allocate(4112).order(ByteOrder.LITTLE_ENDIAN);
        try (var stream=new BufferedInputStream(Files.newInputStream(path))) {
            for (int n=0; n<input.length; n++) {
                bytes.clear();
                if (stream.readNBytes(bytes.array(),0,4112)!=4112) throw new AssertionError("short record");
                input[n]=decode(bytes);
            }
            if (stream.read()!=-1) throw new AssertionError("extended trace");
        }
        return input;
    }

    private static Section decode(ByteBuffer bytes) {
        long base=bytes.getLong();
        int bottom=bytes.getInt(), status=bytes.getInt();
        int[] floor=new int[256];
        for(int i=0;i<256;i++) floor[i]=bytes.getInt();
        byte[] light=new byte[2048];
        bytes.get(light);
        if (BlockPos.unpackLongY(base)!=bottom || (base & ((15L<<38)|(15L<<12)|15L))!=0)
            throw new AssertionError("bad physical base");
        ints.put(0,floor);
        data.put(1024,light);
        if (status<0 || RepairQueue.classify(data,bottom)!=status)
            throw new AssertionError("bad section counts");
        for (int i=3072; i<4096; i+=8)
            if (data.getLong(i)!=bytes.getLong()) throw new AssertionError("mask drift");
        return new Section(base,bottom,floor,light,status);
    }

    static long replay(Section[] sections, boolean zig, int round) {
        long words=0, checks=1, hash=1, pairs=0;
        long alloc=cpu.getThreadAllocatedBytes(tid);
        long time=System.nanoTime(), nanos=cpu.getCurrentThreadCpuTime();
        for (int n=0; n<sections.length; n++) {
            Section s=sections[n];
            boolean took=false;
            if (zig) {
                ints.put(0,s.floors);
                data.put(1024,s.light);
                int status=RepairQueue.classify(data,s.bottom);
                if(status!=s.status) throw new AssertionError("wrong masks");
                took=candidate.offer(s.base,data,status);
            }
            if (!took) {
                for(int i=0;i<256;i++) {
                    int floor=s.floors[i];
                    if (floor==Integer.MAX_VALUE) continue;
                    for(int y=0;y<16;y++) {
                        boolean up=s.bottom+y>=floor;
                        int light=s.light[(y<<7)+(i>>1)] >> (4*(i&1)) & 15;
                        if (up==(light==15)) continue;
                        long pos=s.base|((long)(i&15)<<38)|((long)(i>>4)<<12)|y;
                        if(!up) checks=checks*31+pos;
                        else if (zig) { candidate.enqueue(pos); candidate.enqueue(3071); }
                        else { raw.enqueue(pos); raw.enqueue(3071); }
                    }
                }
            }
            // Fixed-size batches approximate an adjacent 1,712-block column of source work.
            if ((n+1)%107!=0 && n+1!=sections.length) continue;
            words+=zig ? candidate.stored() : raw.size();
            if (zig) while(!candidate.isEmpty()) {
                hash=hash*31+candidate.dequeueLong();
                hash=hash*31+candidate.dequeueLong();
                pairs++;
            }
            else while(!raw.isEmpty()) {
                hash=hash*31+raw.dequeueLong();
                hash=hash*31+raw.dequeueLong();
                pairs++;
            }
        }
        nanos=cpu.getCurrentThreadCpuTime()-nanos;
        time=System.nanoTime()-time;
        alloc=cpu.getThreadAllocatedBytes(tid)-alloc;
        if (round>=0) System.out.printf("%s %d %d %d %d %d %d %d %d%n",zig,round,time,nanos,alloc,words,pairs,hash,checks);
        return hash^checks;
    }
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        Section[] trace=read(Path.of(args[1]));
        if (!cpu.isThreadAllocatedMemoryEnabled() || !cpu.isCurrentThreadCpuTimeSupported()
                || !cpu.isThreadCpuTimeEnabled()) throw new AssertionError("counters unavailable");
        for (int j=-4; j<12; j++) {
            long a=replay(trace,(j&1)!=0,j), b=replay(trace,(j&1)==0,j);
            if (a!=b) throw new AssertionError("unexpected replay difference");
        }
    }
}
