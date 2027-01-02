    // D163 observed 107 section imports on a missing neighbor between 320 and 2031.
    // Substitute uniform direct air for the terrain. Keep the real 3x3 halo and solve.
    static final int BASE=320, SECTIONS=107, HEIGHT=SECTIONS*16;
    @Test void columnRepair() {
        int arm=Integer.parseInt(System.getProperty("column.arm"));
        boolean verify=LiveRepair.verify;
        assertEquals(verify,arm==-1);
        var registry=biomes();
        var pair=new LightingProvider[2];
        var inputs=new java.util.HashMap<Integer,Map<Long,ProtoChunk>>();
        var cpu=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        if (verify || arm==1) System.load(System.getProperty("repair.library"));
        for (int v=0;v<2;v++) {
            if (!verify && v!=arm) continue;
            LiveRepair.enabled=v==1;
            var columns=chunks(registry,BASE,HEIGHT);
            inputs.put(v,columns);
            pair[v]=domainSolve(columns,CanonicalSkyDomain.Domain.skyIslands(BASE,BASE));
        }
        if (verify) compare(pair,BASE);
        for (int i=verify ? 0 : -16; i<(verify ? 2 : 64); i++) {
            for(int pass=0;pass<(verify?2:1);pass++) {
                int v=verify ? pass^(i&1) : arm;
                var lp=pair[v];
                var queue=((LiveRepair.Access)lp.get(LightType.SKY)).unbound$repair();
                assertEquals(v==1,queue!=null);
                var owner=inputs.get(v).get(0L);
                var sky=lp.get(LightType.SKY);
                int submitted=v==1 ? queue.batches : 0;
                if (verify) LiveRepair.begin(v);
                for(int s=0;s<SECTIONS;s++) lp.enqueueSectionData(LightType.SKY,
                        ChunkSectionPos.from(-1,(BASE>>4)+s,0),new ChunkNibbleArray());
                long bytes=cpu.getCurrentThreadAllocatedBytes();
                long ticks=cpu.getCurrentThreadCpuTime(), start=System.nanoTime();
                int count=GenerationLightRestore.reconcileEdgesOnLightThread(lp,owner);
                long scheduled=System.nanoTime();
                publish(lp);
                long end=System.nanoTime(), cost=cpu.getCurrentThreadCpuTime()-ticks;
                long alloc=cpu.getCurrentThreadAllocatedBytes()-bytes;
                assertEquals(SECTIONS*(4096+256),count,"all missing cells plus incoming face");
                if (v==1) {
                    queue.idle();
                    assertEquals(SECTIONS,queue.batches-submitted,"one dispatch per imported layer");
                }
                if (verify) LiveRepair.finish(v);
                if (!verify && i>=0)
                    System.out.printf("COLUMN %d %d %d %d %d %d %d%n",v,i,scheduled-start,end-start,cost,alloc,count);
                for (int y=BASE; y<BASE+HEIGHT; y+=16) {
                    assertEquals(15,sky.getLightLevel(new BlockPos(-16,y,0)));
                    assertEquals(15,sky.getLightLevel(new BlockPos(-1,y+15,15)));
                }
            }
            if (verify) {
                LiveRepair.match(SECTIONS,i);
                compare(pair,BASE);
                var pos=new BlockPos.Mutable();
                var light=pair[1].get(LightType.SKY);
                for(int y=BASE;y<BASE+HEIGHT;y++) for(int x=-16;x<0;x++) for(int z=0;z<16;z++)
                    if(light.getLightLevel(pos.set(x,y,z))!=15) throw new AssertionError("missing direct cell "+pos);
            }
        }
        if (verify) {
            for (int y:new int[]{BASE+15,BASE+255,BASE+HEIGHT-2}) {
                var at=new BlockPos(-1,y,0);
                for (int v=0;v<2;v++) {
                    nativeEdit(inputs.get(v),pair[v],at,Blocks.GLOWSTONE.getDefaultState());
                    assertEquals(15,pair[v].get(LightType.BLOCK).getLightLevel(at));
                }
                compare(pair,BASE);
                for (int v=0;v<2;v++) {
                    nativeEdit(inputs.get(v),pair[v],at,Blocks.AIR.getDefaultState());
                    assertEquals(0,pair[v].get(LightType.BLOCK).getLightLevel(at));
                }
                compare(pair,BASE);
            }
        }
        System.out.printf("COLUMN_VERIFIED %d %d %d%n",arm,SECTIONS,verify?2:64);
    }
