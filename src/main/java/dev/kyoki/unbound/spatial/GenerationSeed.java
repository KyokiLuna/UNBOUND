package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Length-framed, signed, canonical seed derivation. The digest is a seed, never a narrowed logical coordinate. */
final class GenerationSeed {
    private static final ThreadLocal<Worker> WORKER = ThreadLocal.withInitial(Worker::new);
    private GenerationSeed() { }

    /** Captures the invariant position-stream header; each worker owns its mutable digest. */
    static final class Positions {
        private final byte[] header;
        Positions(long worldSeed, SpaceId space, int version) {
            try {
                var bytes = new java.io.ByteArrayOutputStream();
                var output = new java.io.DataOutputStream(bytes);
                byte[] domain = "unbound-position-v1".getBytes(StandardCharsets.UTF_8);
                output.writeInt(domain.length); output.write(domain); output.writeLong(worldSeed); output.writeInt(version);
                byte[] dimension = space.value().getBytes(StandardCharsets.UTF_8);
                output.writeInt(dimension.length); output.write(dimension); output.writeInt(5);
                header = bytes.toByteArray();
            } catch (java.io.IOException impossible) { throw new AssertionError(impossible); }
        }

        long hash(long sourceSeed, long salt, ExactInteger x, ExactInteger y, ExactInteger z) {
            Worker worker = WORKER.get();
            worker.hash.reset(); worker.hash.update(header);
            worker.updateLong(sourceSeed); worker.updateLong(salt);
            worker.updateInteger(x); worker.updateInteger(y); worker.updateInteger(z);
            return ByteBuffer.wrap(worker.hash.digest()).getLong();
        }
    }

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
        updateInt(hash, value.length);
        hash.update(value);
    }

    /** The same worker owns digest and scratch; no caller-controlled callback occurs during encoding. */
    private static final class Worker {
        private final MessageDigest hash = sha256();
        private final byte[] field = new byte[Integer.BYTES + Long.BYTES];

        private void updateInteger(ExactInteger value) {
            if (value.isDense()) {
                byte[] bytes = value.denseBytes();
                updateInt(bytes.length); hash.update(bytes);
            } else { updateInt(-1); hash.update(value.canonicalDigest()); }
        }

        /** Bounded seed bits, encoded exactly like BigInteger.valueOf(value).toByteArray(). */
        private void updateLong(long value) {
            int bytes = Long.BYTES;
            while (bytes > 1) {
                int top = (int)(value >> ((bytes - 1) * 8)) & 255;
                int next = (int)(value >> ((bytes - 2) * 8)) & 255;
                if (top == 0 && (next & 128) == 0 || top == 255 && (next & 128) != 0) bytes--;
                else break;
            }
            putInt(bytes);
            for (int i = 0; i < bytes; i++) field[Integer.BYTES + i] = (byte)(value >> ((bytes - 1 - i) * 8));
            hash.update(field, 0, Integer.BYTES + bytes);
        }

        private void updateInt(int value) {
            putInt(value); hash.update(field, 0, Integer.BYTES);
        }

        private void putInt(int value) {
            field[0] = (byte)(value >>> 24); field[1] = (byte)(value >>> 16);
            field[2] = (byte)(value >>> 8); field[3] = (byte)value;
        }
    }

    private static void updateInt(MessageDigest hash, int value) {
        hash.update((byte)(value >>> 24)); hash.update((byte)(value >>> 16));
        hash.update((byte)(value >>> 8)); hash.update((byte)value);
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
