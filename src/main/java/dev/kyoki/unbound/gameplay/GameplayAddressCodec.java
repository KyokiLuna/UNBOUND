package dev.kyoki.unbound.gameplay;

import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalVerticalAxis;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Persistent address descriptor. Coordinate magnitudes and fractions never become decimal strings or flat byte arrays. */
public final class GameplayAddressCodec {
    private static final int MAGIC=0x55415032;
    private GameplayAddressCodec() { }

    public static void writeTo(GameplayPosition position,DataOutput output)throws IOException {
        output.writeInt(MAGIC);
        // End-marked UTF-16 units have no writeUTF length prefix or field-size ceiling.
        // Actual Minecraft dimension identifiers remain native resource names.
        String space=position.space().value();for(int i=0;i<space.length();i++){output.writeByte(1);output.writeChar(space.charAt(i));}output.writeByte(0);
        writeAxis(output,position.x().sector(),position.x().block(),position.x().fraction());
        writeAxis(output,position.y().sector(),position.y().block(),position.y().fraction());
        writeAxis(output,position.z().sector(),position.z().block(),position.z().fraction());
    }

    private static void writeAxis(DataOutput output,ExactInteger sector,int block,ExactDecimal fraction)throws IOException {
        sector.writeTo(output);output.writeInt(block);fraction.writeTo(output);
    }

    public static GameplayPosition readFrom(DataInput input)throws IOException {
        if(input.readInt()!=MAGIC)throw new IOException("Unknown persistent logical address descriptor");
        StringBuilder name=new StringBuilder();
        for(;;){int more=input.readUnsignedByte();if(more==0)break;if(more!=1)throw new IOException("Invalid dimension descriptor marker");name.append(input.readChar());}
        SpaceId space=new SpaceId(name.toString());
        LogicalAxis x=new LogicalAxis(ExactInteger.readFrom(input),input.readInt(),ExactDecimal.readFrom(input));
        LogicalVerticalAxis y=new LogicalVerticalAxis(ExactInteger.readFrom(input),input.readInt(),ExactDecimal.readFrom(input));
        LogicalAxis z=new LogicalAxis(ExactInteger.readFrom(input),input.readInt(),ExactDecimal.readFrom(input));
        return new GameplayPosition(space,x,y,z);
    }
}
