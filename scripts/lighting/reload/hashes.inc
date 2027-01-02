    public static void changed(Object storage,long position,int value) {
        Measurement m=active;
        if(m!=null && storage==m.skyStore)m.record(3,position,value);
    }
    public static void published(Object storage,it.unimi.dsi.fastutil.longs.LongSet notified) {
        Measurement m=active;
        if(m==null || storage!=m.skyStore)return;
        synchronized(m){
            m.record(4,notified.size(),0);
            var iter=notified.iterator();
            var map=((net.minecraft.world.chunk.light.SkyLightStorage)storage).uncachedStorage;
            while(iter.hasNext()){
                long key=iter.nextLong();
                var layer=map.get(key);
                m.record(5,key,layer==null ? -1 : layer.isArrayUninitialized() ? layer.get(0,0,0) : 16);
                if(layer!=null && !layer.isArrayUninitialized()){
                    m.flushDigest();
                    m.digest.update(layer.copy().asByteArray());
                }
            }
        }
    }
    private static java.security.MessageDigest newDigest(){
        try{return java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
