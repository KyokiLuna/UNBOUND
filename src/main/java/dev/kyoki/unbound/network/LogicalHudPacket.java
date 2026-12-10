package dev.kyoki.unbound.network;

import dev.kyoki.unbound.gameplay.GameplayAddressCodec;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.PacketByteBuf;

/** Immutable exact HUD value. Production transport streams descriptors through continuation pages. */
public record LogicalHudPacket(GameplayPosition position) {
    private static final ExactDecimal HALF = ExactDecimal.parse("0.5");
    /** A single compact envelope budget, never the size of a complete paged coordinate. */
    public static final int MAX_PACKET_BYTES=GameplayAddressPersistence.INLINE_BYTES;
    public LogicalHudPacket {Objects.requireNonNull(position,"position");}
    public byte[] encode(){return GameplayAddressPersistence.encode(position);}
    public static LogicalHudPacket decode(byte[] bytes){return new LogicalHudPacket(GameplayAddressPersistence.decode(bytes));}
    public void writeTo(DataOutput output)throws IOException{GameplayAddressCodec.writeTo(position,output);}
    public static LogicalHudPacket readFrom(DataInput input)throws IOException{return new LogicalHudPacket(GameplayAddressCodec.readFrom(input));}
    public void write(PacketByteBuf output){output.writeByteArray(encode());}
    public static LogicalHudPacket read(PacketByteBuf input){
        var packet=decode(input.readByteArray(MAX_PACKET_BYTES));if(input.isReadable())throw new IllegalArgumentException("Trailing HUD packet envelope");return packet;
    }

    /** A streamed origin can carry a player-only remainder smaller than half a block. */
    public GameplayPosition frameOrigin() {
        return GameplayPosition.blocks(position.space(),
                nearestBlock(position.x().absoluteBlock(), position.x().fraction()),
                nearestBlock(position.y().absoluteBlock(), position.y().fraction()),
                nearestBlock(position.z().absoluteBlock(), position.z().fraction()));
    }

    private static ExactInteger nearestBlock(ExactInteger below, ExactDecimal fraction) {
        return fraction.compareTo(HALF) < 0 ? below : below.add(ExactInteger.ONE);
    }

    public List<String> displayLines(){return displayLines(96);}
    public List<String> displayLines(int budget){
        int width=Math.max(12,budget);
        String space=position.space().value();if(space.length()>width-8)space=space.substring(0,width-9)+"…";
        return List.of("UNBOUND "+space,"X "+axis(position.x().absoluteBlock(),position.x().fraction(),width-2),
                "Y "+axis(position.y().absoluteBlock(),position.y().fraction(),width-2),"Z "+axis(position.z().absoluteBlock(),position.z().fraction(),width-2));
    }
    private static String axis(ExactInteger block,ExactDecimal fraction,int budget){
        String whole=block.summary(Math.max(8,budget-8));
        if(fraction.signum()==0)return whole;
        String part=fraction.summary(Math.max(8,budget/3));
        // Only viewport-sized literal strings enter this convenience decimal formatting.
        // Symbolic exponents/runs retain their exact expression and are never expanded.
        if(whole.matches("-?[0-9]+")&&part.matches("0\\.[0-9]+")){
            String literal=new BigDecimal(whole).add(new BigDecimal(part)).stripTrailingZeros().toPlainString();
            if(literal.length()<=budget)return literal;
        }
        String result=whole+" + "+part;return result.length()<=budget?result:result.substring(0,Math.max(1,budget-1))+"…";
    }
}
