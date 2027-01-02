    Dense dense;
    private void trace(long p,long flags){
        if(!(engine instanceof net.minecraft.world.chunk.light.ChunkSkyLightProvider sky) || !increasing)return;
        if(dense!=null && dense.advance()){dense.read(p,flags);return;}
        if(!Dense.aligned(p,flags) || !dev.kyoki.unbound.perf.NativeGenerationProbe.watching(engine))return;
        // Current flag is read but remains counted. Inspect the full prefix before classifying it.
        if(count<8191)return;
        Page page=head;
        int at=start;
        for(int i=1;i<4096;i++){
            if(at==page.words.length){at=0;page=page.next;}
            if(page.words[at++]!=Dense.pos(p,i))return;
            if(at==page.words.length){at=0;page=page.next;}
            if(page.words[at++]!=3071L)return;
        }
        if(dense==null)dense=new Dense(sky);
        dense.start(p);
    }
