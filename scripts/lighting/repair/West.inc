        var west=geometry.get(ChunkPos.toLong(-2,0));
        var at=new BlockPos.Mutable();
        int total=0,exits=0;
        for(int s=0;s<layers;s++){
            int base=bottom+16*s;
            boolean carry=SkyIslandLight.groupBottom(base)<base;
            boolean next=s+1<layers&&SkyIslandLight.groupBottom(base+16)<=base;
            for(int j=0;j<512;j+=8)buf.putLong(j,-1L);
            if(west!=null){
                var side=sky.getLightSection(ChunkSectionPos.from(-2,base>>4,0));
                if(side==null||!side.isUninitialized(0))throw new AssertionError("not dark");
            }
            for(int z=0;z<16;z++){
                int bits=0;
                if(west!=null)for(int y=0;y<16;y++){
                    var state=west.getBlockState(at.set(-17,base+y,z));
                    if(state==Blocks.AIR.getDefaultState())bits|=1<<y;
                    else if(state!=Blocks.STONE.getDefaultState())throw new AssertionError("unexpected opacity");
                }
                exits+=Integer.bitCount(bits);
                buf.putShort(512+2*z,(short)bits);
            }
            int count=wave(buf,carry?1:0,next?1:0);
            if(count<0)throw new AssertionError("kernel failure");
            int pairs=0;
            for(int i=0;i<256;i++){
                int x=(i&15)-16,z=i>>4;
                long mask=transfer.masks[256*s+i]=buf.getLong(544+8*i);
                for(int j=0;j<16;j++){
                    long pos=BlockPos.asLong(x,base+j,z);
                    expect(queue,pos,3071L);
                    write(store,pos,15);
                    int bits=(int)(mask>>>(4*j));
                    if((bits&1)!=0){write(store,BlockPos.offset(pos,Direction.UP),14);pairs++;}
                    if((bits&2)!=0){write(store,BlockPos.offset(pos,Direction.SOUTH),14);pairs++;}
                    if((bits&4)!=0){write(store,BlockPos.offset(pos,Direction.WEST),14);pairs++;}
                    if((bits&8)!=0){write(store,BlockPos.offset(pos,Direction.EAST),14);pairs++;}
                }
            }
            if(count!=pairs)throw new AssertionError("secondary count");
            total+=pairs;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)
                expect(queue,BlockPos.asLong(0,base+y,z),2319L);
        }
        var access=(LiveRepair.Access)(Object)sky;
        transfer.install(access,access.unbound$repair().raw,bottom,total);
        if(total!=438265+exits || ((LiveRepair.Access)(Object)sky).unbound$increase().size()!=total*2)
            throw new AssertionError("secondary total "+total);
    }
    void controls(){
        var random=new java.util.Random(0x1c0344);
        ByteBuffer bad=ByteBuffer.allocateDirect(2593);
        if(wave(null,0,0)!=-1||wave(bad,0,0)!=-1||wave(bad.slice(1,2592),0,0)!=-1||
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
            int extra=0;
            for(int z=0;z<16;z++){
                int bits=(c*0x0211 ^ z*0x1881)&65535;
                extra+=Integer.bitCount(bits);
                buf.putShort(512+2*z,(short)bits);
            }
            int count=wave(buf,carry?1:0,next?1:0), expected=0;
            for(int i=0;i<256;i++)for(int y=0;y<16;y++){
                boolean open=(i&15)==0 && ((c*0x0211 ^ (i>>4)*0x1881)&(1<<y))!=0;
                if(open!=((buf.getLong(544+8*i)&(4L<<(4*y)))!=0))throw new AssertionError("west mask");
            }
            count-=extra;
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
                    if(write!=((buf.getLong(544+8*i)&(1L<<(4*y+(dir==2?3:dir))))!=0))
                        throw new AssertionError("wrong secondary direction "+dir+" case "+c);
                }
            }
            if(count!=expected)throw new AssertionError("bad mask count");
            total+=count;
        }
        System.out.println("TRANSITIONS 256 "+total);
    }
}
