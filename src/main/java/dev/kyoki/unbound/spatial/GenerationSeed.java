package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Objects;

/** Length-framed, signed, canonical seed derivation. The digest is a seed, never a narrowed logical coordinate. */
final class GenerationSeed {
    private static final int LEGACY_DIGEST = -1;
    private static final int NUMERIC_DIGEST = -2;
    private static final ThreadLocal<Worker> WORKER = ThreadLocal.withInitial(Worker::new);
    private GenerationSeed() { }

    /** Captures the invariant position-stream header; each worker owns its mutable digest. */
    static final class Positions {
        private final byte[] header;
        private final CoordinateIdentity identity;

        Positions(long worldSeed, SpaceId space, int version) {
            this(worldSeed, space, version, CoordinateIdentity.LEGACY);
        }

        Positions(long worldSeed, SpaceId space, int version, CoordinateIdentity identity) {
            this.identity = Objects.requireNonNull(identity);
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

        private Worker begin(long sourceSeed, long salt) {
            Worker worker = WORKER.get();
            worker.hash.reset(); worker.hash.update(header);
            worker.updateLong(sourceSeed);
            worker.updateLong(salt);
            return worker;
        }

        long hashOffsets(long sourceSeed, long salt, int x, int y, int z) {
            Worker worker = begin(sourceSeed, salt);
            worker.updateLong(x);
            worker.updateLong(y);
            worker.updateLong(z);
            return worker.finish();
        }

        long hashAt(long sourceSeed, long salt, Axis x, int dx, Axis y, int dy, Axis z, int dz) {
            Worker worker = begin(sourceSeed, salt);
            x.update(worker, dx);
            y.update(worker, dy);
            z.update(worker, dz);
            return worker.finish();
        }

        // Only a seed input. Neither storage nor equality may use this in place of the address.
        private record Field(int marker, byte[] bytes) { }

        /** One captured base per axis. Keep the seed field, never a tree per local offset. */
        final class Axis {
            private static final int RETAINED_OFFSETS = 512;
            private final ExactInteger base;
            private final LinkedHashMap<Integer, Field> offsets;

            Axis(ExactInteger base) {
                this.base = base;
                offsets = base.isDense() ? null : new LinkedHashMap<>(RETAINED_OFFSETS, .75f, true);
            }

            private void update(Worker worker, int offset) {
                if (offsets == null) {
                    worker.updateInteger(identity, base.add(ExactInteger.of(offset)));
                    return;
                }
                Field field;
                synchronized (offsets) {
                    field = offsets.get(offset);
                }
                if (field == null) {
                    // Keep exact arithmetic and digest construction outside the shared LRU lock.
                    var address = base.add(ExactInteger.of(offset));
                    if (address.isDense()) {
                        byte[] bytes = address.denseBytes();
                        field = new Field(bytes.length, bytes);
                    } else {
                        field = new Field(digestMarker(identity), identity.digest(address));
                    }
                    synchronized (offsets) {
                        offsets.put(offset, field);
                        if (offsets.size() > RETAINED_OFFSETS) offsets.remove(offsets.keySet().iterator().next());
                    }
                }
                worker.updateInt(field.marker());
                worker.hash.update(field.bytes());
            }
        }

        long hash(long sourceSeed, long salt, ExactInteger x, ExactInteger y, ExactInteger z) {
            Worker worker = begin(sourceSeed, salt);
            worker.updateInteger(identity, x);
            worker.updateInteger(identity, y);
            worker.updateInteger(identity, z);
            return worker.finish();
        }
    }

    static long hash(String domain, long worldSeed, SpaceId space, int version, ExactInteger... values) {
        return hash(domain, worldSeed, space, version, CoordinateIdentity.LEGACY, values);
    }

    static long hash(String domain, long worldSeed, SpaceId space, int version, CoordinateIdentity identity, ExactInteger... values) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            update(hash, domain.getBytes(StandardCharsets.UTF_8));
            hash.update(ByteBuffer.allocate(Long.BYTES + Integer.BYTES).putLong(worldSeed).putInt(version).array());
            update(hash, space.value().getBytes(StandardCharsets.UTF_8));
            hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(values.length).array());
            for (ExactInteger value : values) {
                if (value.isDense()) update(hash, value.denseBytes());
                else {
                    updateInt(hash, digestMarker(identity));
                    hash.update(identity.digest(value));
                }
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

    private static int digestMarker(CoordinateIdentity identity) {
        return identity == CoordinateIdentity.LEGACY ? LEGACY_DIGEST : NUMERIC_DIGEST;
    }

    /** The same worker owns digest and scratch; no caller-controlled callback occurs during encoding. */
    private static final class Worker {
        private final MessageDigest hash = sha256();
        private final byte[] field = new byte[Integer.BYTES + Long.BYTES];
        private final ByteBuffer result = ByteBuffer.allocate(32);

        private long finish() {
            try {
                hash.digest(result.array(), 0, result.capacity());
                return result.getLong(0);
            } catch (java.security.DigestException impossible) {
                throw new AssertionError("SHA-256 must fit in 32 bytes", impossible);
            }
        }

        private void updateInteger(CoordinateIdentity identity, ExactInteger value) {
            if (value.isDense()) {
                byte[] bytes = value.denseBytes();
                updateInt(bytes.length); hash.update(bytes);
            } else {
                updateInt(digestMarker(identity));
                hash.update(identity.digest(value));
            }
        }

        /** Bounded seed bits or physical offsets, encoded exactly like BigInteger.valueOf(value).toByteArray(). */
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
