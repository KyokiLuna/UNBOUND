package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Length-framed, signed, canonical seed derivation. The digest is a seed, never a narrowed logical coordinate. */
final class GenerationSeed {
    private GenerationSeed() { }

    static long hash(String domain, long worldSeed, SpaceId space, int version, ExactInteger... values) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            update(hash, domain.getBytes(StandardCharsets.UTF_8));
            hash.update(ByteBuffer.allocate(Long.BYTES + Integer.BYTES).putLong(worldSeed).putInt(version).array());
            update(hash, space.value().getBytes(StandardCharsets.UTF_8));
            hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(values.length).array());
            for (ExactInteger value : values) {
                // Preserve accepted seed identities for the historical dense domain.
                // A negative field length unambiguously introduces the new radix value identity.
                if (value.isDense()) update(hash, value.denseBytes());
                else { hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array()); hash.update(value.canonicalDigest()); }
            }
            return ByteBuffer.wrap(hash.digest()).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("Every Java runtime provides SHA-256", e);
        }
    }

    static long hash(String domain,long seed,SpaceId space,int version,BigInteger... values) {
        ExactInteger[] exact=new ExactInteger[values.length];
        for(int i=0;i<values.length;i++)exact[i]=ExactInteger.of(values[i]);
        return hash(domain,seed,space,version,exact);
    }

    private static void update(MessageDigest hash, byte[] value) {
        hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
        hash.update(value);
    }
}
