        final Object skyStore;
        final java.security.MessageDigest digest=newDigest(), operations=newDigest();
        final java.nio.ByteBuffer staging=java.nio.ByteBuffer.allocate(16384);
        final java.nio.ByteBuffer work=java.nio.ByteBuffer.allocate(16384);
        final long[] records=new long[6];

        void flushDigest(){
            digest.update(staging.array(),0,staging.position());
            staging.clear();
        }
        boolean sealed;
        synchronized void record(int tag,long first,long second){
            if(sealed)throw new IllegalStateException("late SKY event");
            records[tag]++;
            if(staging.remaining()<17)flushDigest();
            staging.put((byte)tag).putLong(first).putLong(second);
            if(tag<=3){
                if(work.remaining()<17){
                    operations.update(work.array(),0,work.position());
                    work.clear();
                }
                work.put((byte)tag).putLong(first).putLong(second);
            }
        }

        // Read the one published directory captured at FULL. Never materialize a uniform array.
        String publishedWindow(){
            var window=newDigest();
            var map=((net.minecraft.world.chunk.light.SkyLightStorage)skyStore).uncachedStorage;
            for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++)for(int sy=-128;sy<128;sy++){
                var layer=map.get(net.minecraft.util.math.ChunkSectionPos.asLong(x+dx,sy,z+dz));
                if(layer==null)window.update((byte)-1);
                else if(layer.isArrayUninitialized())window.update((byte)layer.get(0,0,0));
                else {
                    window.update((byte)16);
                    window.update(layer.copy().asByteArray());
                }
            }
            return java.util.HexFormat.of().formatHex(window.digest());
        }
        synchronized void exportDigest(JsonObject result) {
            if(sealed)throw new IllegalStateException("repeated SKY report");
            sealed=true;
            flushDigest();
            operations.update(work.array(),0,work.position());
            result.addProperty("sky_sha256",java.util.HexFormat.of().formatHex(digest.digest()));
            result.addProperty("sky_operations",java.util.HexFormat.of().formatHex(operations.digest()));
            result.addProperty("sky_window",publishedWindow());
            for(int i=1;i<records.length;i++)result.addProperty("sky_event_"+i,records[i]);
        }
