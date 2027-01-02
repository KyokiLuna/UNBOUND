    // Single-threaded providers. D164 owns only the trial's SKY increase queue.
    private static void interruptions() {
        // One append-only owner. Start with raw entries, interleave raw and compact,
        // then add native work while reading the original prefix and compact body.
        class Owner implements LiveRepair.Access {
            final it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue raw = GenerationLightQueue.install(
                    new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue());
            final LiveRepair adapter = new LiveRepair(this,raw);
            it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue slot = raw;
            public LiveRepair unbound$repair() { return adapter; }
            public void unbound$swap(it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue old,
                                      it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue next) {
                assertSame(slot,old);
                slot=next;
            }
            void pair(long position, long flags) { slot.enqueue(position); slot.enqueue(flags); }
        }
        var owner=new Owner();
        var data=java.nio.ByteBuffer.allocateDirect(4096).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i=0; i<16; i++) data.putShort(3072+2*i,(short)-1);
        long a=BlockPos.asLong(-16,-192,0), b=BlockPos.asLong(0,320,16);
        // Word counts: 2 prefix, 512 from a, 2 raw, 8192 from b, 4 during drain.
        int total=8712;
        long[] expected=new long[total];
        int used=0;
        for (long base : new long[]{a,b}) {
            expected[used++]=base-1;
            expected[used++]=2;
            for (int i=0; i<(base==a ? 256 : 4096); i++) {
                expected[used++]=BlockPos.asLong(BlockPos.unpackLongX(base)+(i>>4&15),
                        BlockPos.unpackLongY(base)+(i&15),BlockPos.unpackLongZ(base)+(i>>8));
                expected[used++]=3071;
            }
        }
        for (int i=1;i<=2;i++) { expected[used++]=-i; expected[used++]=5; }
        assertEquals(total,used);
        for (int cut:new int[]{0,1,2,3,128,513,514,515,516,517,8706,8707,8708,8709,8712}) {
            owner.pair(a-1,2);
            assertEquals(256,owner.adapter.offer(a,data,256));
            owner.pair(b-1,2);
            assertEquals(4096,owner.adapter.offer(b,data,4096));
            for (int i=0;i<cut;i++) {
                assertEquals(expected[i],owner.slot.dequeueLong());
                if (i==1) owner.pair(-1,5);
                if (i==515) owner.pair(-2,5);
                if (i==8707) assertSame(owner.raw,owner.slot);
            }
            if (cut==total) assertTrue(owner.slot.isEmpty());
            owner.slot.clear();
            assertSame(owner.raw,owner.slot);
            owner.adapter.idle();
        }
        System.out.println("CLEARED 15");
    }

    @Test void compareRepairs() {
        System.load(System.getProperty("repair.library"));
        var cpu = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        var registry = biomes();
        boolean verify = LiveRepair.verify;
        if (verify) interruptions();
        for (int scene=0; scene<6; scene++) {
            int base = scene%2 == 0 ? -192 : 320;
            var pair = new LightingProvider[2];
            var inputs = new java.util.ArrayList<Map<Long,ProtoChunk>>();
            var adapters = new LiveRepair[2];
            for (int v=0; v<2; v++) {
                LiveRepair.enabled = v == 1;
                var columns = chunks(registry, base, 64);
                inputs.add(columns);
                for (var chunk : columns.values()) for (int z=0; z<16; z++) for (int x=0; x<16; x++) {
                    int height = switch(scene) {
                        case 1 -> 15 + ((x*7 + z*3) & 15);
                        case 2 -> x==15 && z==6 ? -1 : 48;
                        case 3 -> 48;
                        case 4 -> (x & 1)==0 ? 48 : -1;
                        default -> -1;
                    };
                    if (height>=0) chunk.setBlockState(new BlockPos(chunk.getPos().getStartX()+x, base+height,
                            chunk.getPos().getStartZ()+z), Blocks.STONE.getDefaultState(), false);
                }
                pair[v] = domainSolve(columns,CanonicalSkyDomain.Domain.skyIslands(base,base));
                adapters[v] = ((LiveRepair.Access) pair[v].get(LightType.SKY)).unbound$repair();
                assertEquals(v==1, adapters[v]!=null);
            }
            compare(pair,base);
            int[] counts = new int[2];
            for (int i=verify ? 0 : -24; i<(verify ? 2 : 64); i++) {
                for (int pass=0; pass<2; pass++) {
                    int v=pass^(i&1);
                    var lp=pair[v];
                    var queue=adapters[v];
                    if (verify) LiveRepair.begin(v);
                    int before=v==0 ? 0 : queue.calls;
                    int dispatched=v==0 ? 0 : queue.nativeCalls;
                    int batches=v==0 ? 0 : queue.batches;
                    var target=inputs.get(v).get(0L);
                    // Queue real imports. Include their installation and both provider drains.
                    for (int x=-1; x<=0; x++) {
                        var layer = new ChunkNibbleArray(scene==3 || scene==5 ? 15 : 0);
                        if (scene==1 || scene==4) for (int z=0; z<16; z++) for (int y=scene==1 ? 15 : 0; y<16; y++)
                            layer.set(scene==1 ? 1 : 0,y,z,15);
                        lp.enqueueSectionData(LightType.SKY, ChunkSectionPos.from(x,(base>>4)+1,0), layer);
                    }
                    long bytes=cpu.getCurrentThreadAllocatedBytes();
                    long ticks=cpu.getCurrentThreadCpuTime(), start=System.nanoTime();
                    counts[v]=GenerationLightRestore.reconcileEdgesOnLightThread(lp,target);
                    long scheduled=System.nanoTime();
                    publish(lp);
                    long end=System.nanoTime(), cost=cpu.getCurrentThreadCpuTime()-ticks;
                    long alloc=cpu.getCurrentThreadAllocatedBytes()-bytes;
                    if (v==1) {
                        queue.idle();
                        assertEquals(scene==0 || scene==1 || scene==4, queue.nativeCalls>dispatched, "kernel scene "+scene);
                        assertEquals(scene<=1,queue.batches>batches, "compact dispatch scene "+scene);
                        assertEquals(scene!=5,queue.calls>before, "classification scene "+scene);
                    }
                    if (verify) LiveRepair.finish(v);
                    else if (i>=0) System.out.printf("REPAIR %d %d %d %d %d %d %d %d%n",
                            scene,v,i,scheduled-start,end-start,cost,alloc,counts[v]);
                }
                assertEquals(counts[0],counts[1]);
                if (verify) LiveRepair.match(scene,i);
            }
            compare(pair,base);
            var at = new BlockPos(-1,base+21,6);
            if (scene==0 || scene==2 || scene==5)
                assertEquals(15,pair[1].get(LightType.SKY).getLightLevel(at));
            if (scene==3) assertEquals(0,pair[1].get(LightType.SKY).getLightLevel(at));
            for (int v=0; v<2; v++) {
                nativeEdit(inputs.get(v),pair[v],at,Blocks.GLOWSTONE.getDefaultState());
                assertEquals(15,pair[v].get(LightType.BLOCK).getLightLevel(at));
            }
            compare(pair,base);
            for (int v=0; v<2; v++) {
                nativeEdit(inputs.get(v),pair[v],at,Blocks.AIR.getDefaultState());
                assertEquals(0,pair[v].get(LightType.BLOCK).getLightLevel(at));
            }
            compare(pair,base);
            System.out.printf("NATIVE_CALLS %d %d%n",scene,adapters[1].nativeCalls);
            System.out.printf("PUBLISHED %d %d %d %d%n",scene,adapters[1].calls,adapters[1].batches,counts[1]);
        }
    }
