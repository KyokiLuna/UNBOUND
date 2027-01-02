package dev.kyoki.unbound.worldgen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import net.minecraft.util.math.BlockPos;

/** Separate scalar oracle for GenerationLightRestore.repairIslandSources, including the FIFO consumer. */
public final class RepairTest {
    static void interruptions(ByteBuffer data, RepairQueue queue) {
        for (int count : new int[]{255,256,257,4095,4096}) {
            for (int i=0; i<256; i++)
                data.putInt(4*i,16-Math.min(16,Math.max(0,count-i*16)));
            for (int i=1024; i<3072; i+=8) data.putLong(i,0);
            int status = RepairQueue.classify(data,0);
            require(status == count, "threshold classification");
            if (count==255) {
                require(!queue.offer(0,data,status) && queue.isEmpty(), "small fallback");
                continue;
            }
            for (int cut : new int[]{0,1,2,127,128,129,2*count-1,2*count}) {
                require(queue.offer(0,data,status), "clear scenario");
                for (int i=0; i<cut; i++) queue.dequeueLong();
                queue.clear();
                queue.enqueue(-2); queue.enqueue(0);
                pair(queue,-2,0);
                require(queue.stored()==0 && queue.isEmpty(), "dirty clear");
            }
            for (int c=0;c<2;c++) require(queue.offer(BlockPos.asLong(c*16,0,0),data,status),"sequence");
            for (int c=0;c<2;c++) for (int i=0; i<count; i++) {
                int height = Math.min(16,count-(i & ~15));
                pair(queue,BlockPos.asLong(c*16+(i>>4&15),16-height+(i&15),i>>8),3071);
            }
            require(queue.stored()==0 && queue.isEmpty(), "tail masks");
        }
    }

    static void require(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static void reject(ByteBuffer data, int y) {
        byte[] before = data == null ? null : new byte[data.capacity()];
        if (data != null) data.get(0, before);
        require(RepairQueue.classify(data, y) == -1, "accepted invalid layout");
        if (data != null) require(data.equals(ByteBuffer.wrap(before)), "wrote on rejection");
    }

    static void pair(RepairQueue queue, long position, long flags) {
        require(queue.dequeueLong() == position, "wrong position");
        require(queue.dequeueLong() == flags, "wrong flags");
    }

    public static void main(String[] args) {
        System.load(args[0]);
        ByteBuffer data = ByteBuffer.allocateDirect(4096).order(ByteOrder.LITTLE_ENDIAN);
        reject(null, 0);
        reject(ByteBuffer.allocate(4096), 0);
        reject(ByteBuffer.allocateDirect(4095), 0);
        reject(ByteBuffer.allocateDirect(4097), 0);
        reject(ByteBuffer.allocateDirect(4097).slice(1,4096), 0);
        for (int y : new int[]{-2064,2048,1,-1}) reject(data, y);
        Random random = new Random(163);
        var queue = new RepairQueue();
        interruptions(data,queue);
        int added = 0, removed = 0, compressed = 0;
        long retained = 0, expanded = 0;
        long[] expected = new long[4096];
        for (int n = 0; n < 4443; n++) {
            int x0 = (n%2 == 0 ? -1 : 1)*256000, z0 = (n%4 < 2 ? 1 : -1)*256000;
            int y0 = (n%256-128)*16;
            int scene = (n/256)%7;
            int count = 0, checks = 0;
            for (int z=0; z<16; z++) for (int x=0; x<16; x++) {
                int i = z*16+x;
                int floor = switch (scene) {
                    case 0, 6 -> y0;
                    case 1 -> y0+random.nextInt(17);
                    case 2 -> Integer.MAX_VALUE;
                    case 3 -> random.nextInt();
                    case 4 -> y0+16;
                    default -> i==255 ? y0+15 : Integer.MIN_VALUE;
                };
                data.putInt(i*4, floor);
                int plus=0, minus=0;
                for (int y=0; y<16; y++) {
                    int v = switch (scene) {
                        case 0 -> 0;
                        case 4 -> 15;
                        case 5 -> random.nextInt(15);
                        default -> random.nextInt(16);
                    };
                    int index = 1024 + y*128 + i/2;
                    if (i%2==0) data.put(index,(byte)v);
                    else data.put(index,(byte)(data.get(index) | (v<<4)));
                    if (floor==Integer.MAX_VALUE) continue;
                    boolean direct = y0+y>=floor;
                    if (direct && v!=15) {
                        plus |= 1<<y;
                        expected[count++]=BlockPos.asLong(x0+x,y0+y,z0+z);
                    } else if (!direct && v==15) {
                        minus |= 1<<y;
                        checks++;
                    }
                }
                // Byte fields are completely overwritten by the scan, even for unknown roofs.
                data.putShort(3072+2*i,(short)~plus);
                data.putShort(3584+2*i,(short)~minus);
            }
            byte[] input = new byte[3072]; data.get(0,input);
            int status = RepairQueue.classify(data, y0);
            require(data.slice(0,3072).equals(ByteBuffer.wrap(input)), "overwrote input");
            require(status == ((checks<<16)|count), "wrong counts");
            for (int i=0; i<256; i++) {
                int floor = data.getInt(4*i);
                for (int y=0; y<16; y++) {
                    int v = data.get(1024+y*128+i/2) >> (4*(i%2)) & 15;
                    boolean known = floor!=Integer.MAX_VALUE;
                    boolean up = known && y0+y>=floor && v!=15;
                    boolean down = known && y0+y<floor && v==15;
                    require(((data.getShort(3072+2*i)>>y & 1)!=0)==up, "wrong increase");
                    require(((data.getShort(3584+2*i)>>y & 1)!=0)==down, "wrong check");
                }
            }
            added+=count; removed+=checks;
            queue.enqueue(-7); queue.enqueue(2047);
            boolean took = queue.offer(BlockPos.asLong(x0,y0,z0),data,status);
            require(took == (checks==0 && count>=256), "wrong selection");
            if (took) {
                compressed++;
                int words = count==4096 ? 2 : 66;
                require(queue.stored()==2+words, "wrong storage");
                retained+=words; expanded+=count*2;
            } else require(queue.stored()==2, "dirty fallback");
            // Reuse scratch before drain and append an ordinary increase during the drain.
            for (int k=0; k<4096; k+=8) data.putLong(k,0);
            pair(queue,-7,2047);
            if (took) {
                for (int i=0; i<count; i++) {
                    pair(queue,expected[i],3071);
                    if (i==2) { queue.enqueue(Long.MIN_VALUE); queue.enqueue(33); }
                }
                pair(queue,Long.MIN_VALUE,33);
            }
            require(queue.isEmpty() && queue.size()==0, "leftover words");
        }
        System.out.printf("sections=4443 added=%d checks=%d batches=%d words=%d/%d%n",
                added,removed,compressed,retained,expanded);
    }
}
