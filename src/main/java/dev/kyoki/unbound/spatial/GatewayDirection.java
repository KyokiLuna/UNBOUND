package dev.kyoki.unbound.spatial;



/** A checked finite representative of an arbitrary logical radial direction, for native gateway search. */
public record GatewayDirection(int x,int z) {
    private static final ExactInteger SCALE=ExactInteger.of(1_048_576);
    public static GameplayPosition initialExit(GameplayPosition source) {
        GatewayDirection direction=of(source);
        double length=Math.hypot(direction.x,direction.z);
        int x=(int)Math.floor(direction.x/length*1024),z=(int)Math.floor(direction.z/length*1024);
        return GameplayPosition.blocks(source.space(),ExactInteger.of(x),ExactInteger.of(85),ExactInteger.of(z));
    }
    public static GatewayDirection of(GameplayPosition source) {
        ExactInteger x=source.x().absoluteBlock(),z=source.z().absoluteBlock();
        ExactInteger largest=x.abs().max(z.abs());
        if(largest.signum()==0)return new GatewayDirection(1,0);
        return new GatewayDirection(x.multiply(SCALE).divide(largest).intValueExact(),z.multiply(SCALE).divide(largest).intValueExact());
    }
}
