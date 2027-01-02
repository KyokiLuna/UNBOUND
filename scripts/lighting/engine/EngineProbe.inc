    @Test void pairedSkySweep() throws Exception {
        var cpu = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        var registry = biomes();
        var worker = (SkyIslandLight.Sweep)Class.forName("SkyGroup").getConstructor().newInstance();
        var pos = new ChunkPos(0,0);
        for (int kind=0;kind<5;kind++) {
            int base = kind % 2 == 0 ? -192 : 320;
            var pair = new LightingProvider[2];
            var inputs = new java.util.ArrayList<Map<Long,ProtoChunk>>();
            for (int variant=0;variant<2;variant++) {
                SkyIslandLight.trial = variant==0 ? null : worker;
                var work = chunks(registry,base,256);
                inputs.add(work);
                for(var chunk:work.values()) for(int dx=0;dx<16;dx++) for(int dz=0;dz<16;dz++){
                    int x = chunk.getPos().getStartX()+dx,z = chunk.getPos().getStartZ()+dz;
                    int h = switch(kind) {
                        case 0 -> Math.floorMod(13*x-7*z,11)==0 ? -1 : 47+Math.floorMod(53*x+31*z,193);
                        case 1 -> dx==15 && dz==15 ? -1 : 255;
                        case 2 -> 255;
                        case 3 -> (x+z)%2==0 ? -1 : 255;
                        default -> -1;
                    };
                    if(h>=0)chunk.setBlockState(new BlockPos(x,base+h,z),Blocks.STONE.getDefaultState(),false);
                }
                pair[variant] = domainSolve(work,CanonicalSkyDomain.Domain.skyIslands(base,base));
                if (variant==1 && (kind==0 || kind==3)) assertTrue(worker.calls()>0,"no actual Zig writes");
            }
            compare(pair,base);
            var events=new long[2][2*256*256];
            int[] size=new int[2];
            for (int v=0;v<2;v++) {
                SkyIslandLight.trial=v==0 ? null : worker;
                SkyIslandLight.events=events[v];
                SkyIslandLight.size=0;
                pair[v].propagateLight(pos);
                size[v]=SkyIslandLight.size;
                SkyIslandLight.events=null;
                publish(pair[v]);
            }
            assertEquals(size[0],size[1]);
            if (!java.util.Arrays.equals(events[0],0,size[0],events[1],0,size[1]))
                throw new AssertionError("ordered queue mismatch at scene "+kind);
            System.out.println("EVENTS "+kind+" "+size[0]/2);
            for(int i=-32;i<64;i++) {
                for (int pass=0;pass<2;pass++) {
                    int variant = pass ^ (i&1);
                    SkyIslandLight.trial = variant==0 ? null : worker;
                    var lp = pair[variant];
                    int calls=worker.calls();
                    long bytes=cpu.getCurrentThreadAllocatedBytes(), tick=cpu.getCurrentThreadCpuTime(), start=System.nanoTime();
                    lp.propagateLight(pos);
                    long queued=System.nanoTime();
                    publish(lp);
                    long elapsed=System.nanoTime()-start,cost=cpu.getCurrentThreadCpuTime()-tick, allocated=cpu.getCurrentThreadAllocatedBytes()-bytes;
                    assertEquals(variant==1 && (kind==0||kind==3) ? 16 : 0, worker.calls()-calls,"calls kind "+kind);
                    if(i>=0)System.out.printf("RESULT %d %d %d %d %d %d %d%n",kind,variant,i,queued-start,elapsed,cost,allocated);
                }
            }
            compare(pair,base);
            for(int variant=0;variant<2;variant++){
                SkyIslandLight.trial=variant==0 ? null : worker;
                var p=new BlockPos(14,base+255,15);
                nativeEdit(inputs.get(variant),pair[variant],p,Blocks.AIR.getDefaultState());
                nativeEdit(inputs.get(variant),pair[variant],p.down(),Blocks.STONE.getDefaultState());
                pair[variant].propagateLight(pos);
                publish(pair[variant]);
            }
            compare(pair,base);
            System.out.println("COMPARED "+kind+" cumulative calls="+worker.calls());
        }
        SkyIslandLight.trial=null;
    }
    private static void compare(LightingProvider[] pair, int base){
        var at = new BlockPos.Mutable();
        for (var type : new LightType[]{LightType.SKY,LightType.BLOCK}) {
            var left = pair[0].get(type); var right=pair[1].get(type);
            for (int y=base-16;y<base+272;y++) for(int z=-16;z<32;z++) for(int x=-16;x<32;x++){
                at.set(x,y,z);
                if(left.getLightLevel(at)!=right.getLightLevel(at))throw new AssertionError(type+" "+at);
            }
            for (int s=base/16-1;s<=base/16+16;s++) for(int z=-1;z<=1;z++) for(int x=-1;x<=1;x++){
                var p=ChunkSectionPos.from(x,s,z);
                var a=left.getLightSection(p); var b=right.getLightSection(p);
                assertEquals(a==null,b==null);
                if(a!=null){
                    assertEquals(a.isArrayUninitialized(),b.isArrayUninitialized());
                    assertArrayEquals(a.copy().asByteArray(),b.copy().asByteArray());
                }
            }
        }
    }
