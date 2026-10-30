package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.GameplayPosition;
import net.minecraft.server.MinecraftServer;

/** Native saved objects may deserialize before acquiring a world. Keep durable refs intact until ownership is known. */
public final class DeferredGameplayAddress {
    private MinecraftServer owner;
    private PagedValueStore store;
    private GameplayPosition value;
    private byte[] stored;
    public MinecraftServer owner(){return owner;}
    public void owner(MinecraftServer server){owner=server;store=server==null?null:GameplayAddressPersistence.store(server);resolve();}
    public void store(PagedValueStore context){store=context;resolve();}
    public GameplayPosition value(){resolve();return value;}
    public void value(GameplayPosition position){value=position;stored=null;}
    public void load(byte[] descriptor){stored=descriptor.clone();value=null;resolve();}
    private void resolve(){if(value==null&&stored!=null&&(store!=null||!GameplayAddressPersistence.isReference(stored)))value=GameplayAddressPersistence.decode(store,stored);}
    public byte[] stored(){return stored==null?null:stored.clone();}
    public byte[] save(){
        if(stored!=null)return stored.clone();
        if(value==null)return null;
        try{stored=store==null?GameplayAddressPersistence.encode(value):GameplayAddressPersistence.encode(store,value);}
        catch(java.io.IOException failure){throw new IllegalStateException("Could not persist owned logical address",failure);}
        return stored.clone();
    }
    public void copyTo(DeferredGameplayAddress other){other.owner=owner;other.store=store;other.value=value;other.stored=stored==null?null:stored.clone();}
}
