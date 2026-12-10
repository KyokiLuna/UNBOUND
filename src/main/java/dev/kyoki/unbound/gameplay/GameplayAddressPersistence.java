package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalCodec;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;

/** Small self-contained descriptors or durable world-local page references; independent of networking. */
public final class GameplayAddressPersistence {
    public static final int INLINE_BYTES=1024;
    private static final int REFERENCE_MAGIC=0x55525032;
    private static final Map<MinecraftServer,LinkedHashMap<UUID,WeakReference<GameplayPosition>>> CACHE=new WeakHashMap<>();
    private static final class NeedsPages extends IOException { private static final long serialVersionUID=1L; }
    private GameplayAddressPersistence() { }

    private static byte[] inline(GameplayPosition position)throws IOException {
        var bytes=new ByteArrayOutputStream();
        OutputStream bounded=new OutputStream(){
            @Override public void write(int value)throws IOException {if(bytes.size()==INLINE_BYTES)throw new NeedsPages();bytes.write(value);}
            @Override public void write(byte[] data,int offset,int length)throws IOException {if(length>INLINE_BYTES-bytes.size())throw new NeedsPages();bytes.write(data,offset,length);}
        };
        try(var output=new DataOutputStream(bounded)){GameplayAddressCodec.writeTo(position,output);}
        return bytes.toByteArray();
    }
    public static PagedValueStore store(MinecraftServer server){return new PagedValueStore(server.getSavePath(WorldSavePath.ROOT).resolve("unbound-coordinate-values"));}
    public static boolean isReference(byte[] bytes){return bytes.length==20&&ByteBuffer.wrap(bytes).getInt()==REFERENCE_MAGIC;}

    /** Reclaim a descriptor's private continuation chain after its last durable owner is gone. */
    public static void discard(PagedValueStore store, byte[] bytes) throws IOException {
        if (!isReference(bytes)) return;
        var input = ByteBuffer.wrap(bytes);
        input.getInt();
        store.discard(new UUID(input.getLong(), input.getLong()));
    }

    /** Explicit finite convenience; production persistence supplies its world context for spill pages. */
    public static byte[] encode(GameplayPosition position) {
        try{return inline(position);}
        catch(NeedsPages pages){throw new IllegalArgumentException("This address requires a world context for durable coordinate pages",pages);}
        catch(IOException failure){throw new IllegalStateException("Could not encode logical address",failure);}
    }
    public static byte[] encode(MinecraftServer server,GameplayPosition position) {
        try{return encode(store(server),position);}
        catch(IOException failure){throw new IllegalStateException("Could not persist logical coordinate pages",failure);}
    }
    public static byte[] encode(PagedValueStore store,GameplayPosition position)throws IOException {
        try{return inline(position);}catch(NeedsPages pages){
            UUID root=store.write(output->GameplayAddressCodec.writeTo(position,output));
            var bytes=new ByteArrayOutputStream();try(var output=new DataOutputStream(bytes)){output.writeInt(REFERENCE_MAGIC);output.writeLong(root.getMostSignificantBits());output.writeLong(root.getLeastSignificantBits());}return bytes.toByteArray();
        }
    }
    public static GameplayPosition decode(byte[] bytes){return decode((PagedValueStore)null,bytes);}
    public static GameplayPosition decode(MinecraftServer server,byte[] bytes){
        UUID reference=bytes.length==20&&ByteBuffer.wrap(bytes).getInt()==REFERENCE_MAGIC?new UUID(ByteBuffer.wrap(bytes,4,16).getLong(),ByteBuffer.wrap(bytes,12,8).getLong()):null;
        if(server!=null&&reference!=null)synchronized(CACHE){var cache=CACHE.get(server);var saved=cache==null?null:cache.get(reference);var cached=saved==null?null:saved.get();if(cached!=null)return cached;}
        var position=decode(server==null?null:store(server),bytes);
        if(server!=null&&reference!=null)synchronized(CACHE){var cache=CACHE.computeIfAbsent(server,ignored->new LinkedHashMap<>(16,.75f,true));cache.put(reference,new WeakReference<>(position));while(cache.size()>128)cache.remove(cache.keySet().iterator().next());}
        return position;
    }
    public static GameplayPosition decode(PagedValueStore store,byte[] bytes) {
        if(bytes.length>0&&bytes[0]==1)return legacy(bytes);
        try(var input=new DataInputStream(new ByteArrayInputStream(bytes))) {
            input.mark(4);int magic=input.readInt();input.reset();
            if(magic==REFERENCE_MAGIC) {
                input.readInt();UUID root=new UUID(input.readLong(),input.readLong());
                if(input.read()!=-1)throw new IOException("Trailing coordinate page reference");
                if(store==null)throw new IOException("A world context is required to resolve coordinate pages");
                try(var pages=new DataInputStream(store.open(root))){var position=GameplayAddressCodec.readFrom(pages);if(pages.read()!=-1)throw new IOException("Trailing coordinate descriptor");return position;}
            }
            if(bytes.length>INLINE_BYTES)throw new IOException("An inline address must use continuation pages");
            var position=GameplayAddressCodec.readFrom(input);if(input.read()!=-1)throw new IOException("Trailing coordinate descriptor");return position;
        }catch(IOException failure){throw new IllegalArgumentException("Invalid persistent logical address",failure);}
    }

    /** Read only the historical v1 HUD-backed persistence layout; new writes never use it. */
    private static GameplayPosition legacy(byte[] bytes) {
        if(bytes.length>16384)throw new IllegalArgumentException("Invalid legacy address envelope");
        try(var input=new DataInputStream(new ByteArrayInputStream(bytes))) {
            if(input.readUnsignedByte()!=1)throw new IOException("Unknown legacy address format");
            SpaceId space=new SpaceId(new String(field(input,1024),StandardCharsets.UTF_8));
            var x=LogicalCodec.decodeAxis(field(input,4096));var y=LogicalCodec.decodeVerticalAxis(field(input,4096));var z=LogicalCodec.decodeAxis(field(input,4096));
            if(input.read()!=-1)throw new IOException("Trailing legacy address");return new GameplayPosition(space,x,y,z);
        }catch(IOException failure){throw new IllegalArgumentException("Invalid legacy logical address",failure);}
    }
    private static byte[] field(DataInputStream input,int maximum)throws IOException {
        int length=input.readInt();if(length<0||length>maximum||length>input.available())throw new IOException("Invalid legacy field length");return input.readNBytes(length);
    }
}
