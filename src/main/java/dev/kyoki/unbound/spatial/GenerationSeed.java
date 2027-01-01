package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;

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
            private final byte[] denseBase;
            private final LinkedHashMap<Integer, Field> offsets;
            private volatile Optional<ExactInteger.NumericOffsets> numeric;

            Axis(ExactInteger base) {
                this.base = base;
                denseBase = base.signum() != 0 && base.staysDenseForIntOffset() ? base.denseBytes() : null;
                offsets = base.isDense() ? null : new LinkedHashMap<>(RETAINED_OFFSETS, .75f, true);
            }

            private void update(Worker worker, int offset) {
                if (denseBase != null) {
                    worker.updateDenseOffset(denseBase, offset);
                    return;
                }
                if (base.signum() == 0) {
                    worker.updateLong(offset);
                    return;
                }
                if (offsets == null) {
                    // A boundary value can become paged. Select its marker only after addition.
                    worker.updateInteger(identity, base.add(ExactInteger.of(offset)));
                    return;
                }
                Field field;
                synchronized (offsets) {
                    field = offsets.get(offset);
                }
                if (field == null) {
                    // Keep exact arithmetic and digest construction outside the shared LRU lock.
                    field = fieldAt(worker, offset);
                    synchronized (offsets) {
                        offsets.put(offset, field);
                        if (offsets.size() > RETAINED_OFFSETS) offsets.remove(offsets.keySet().iterator().next());
                    }
                }
                worker.updateInt(field.marker());
                worker.hash.update(field.bytes());
            }

            private Field fieldAt(Worker worker, int offset) {
                if (identity == CoordinateIdentity.COMPACT_NUMERIC) {
                    // A concurrent first use can compute the same immutable projection twice.
                    var captured = numeric;
                    if (captured == null) {
                        captured = Optional.ofNullable(ExactInteger.NumericOffsets.capture(base));
                        numeric = captured;
                    }
                    if (captured.isPresent()) return worker.numericField(captured.get(), offset);
                }
                var address = base.add(ExactInteger.of(offset));
                if (!address.isDense()) return new Field(digestMarker(identity), identity.digest(address));
                byte[] bytes = address.denseBytes();
                return new Field(bytes.length, bytes);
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
        private MessageDigest axisHash;
        private byte[] field = new byte[Integer.BYTES + Long.BYTES];
        private final ByteBuffer result = ByteBuffer.allocate(32);

        // A field may be constructed while the enclosing position digest is in progress.
        private Positions.Field numericField(ExactInteger.NumericOffsets offsets, int offset) {
            if (axisHash == null) axisHash = sha256();
            return new Positions.Field(NUMERIC_DIGEST, offsets.digest(offset, axisHash));
        }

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

        /** Add in signed big-endian bytes, then strip only redundant sign extension. */
        private void updateDenseOffset(byte[] base, int offset) {
            // One extra sign byte covers both carry and borrow beyond the wider operand.
            int end = Integer.BYTES + Math.max(base.length, Integer.BYTES) + 1;
            if (field.length < end) field = new byte[end];
            int sign = base[0] < 0 ? 255 : 0;
            long carry = offset; // Integer.MAX_VALUE plus a byte can overflow int.
            for (int i = end - 1, j = base.length - 1; i >= Integer.BYTES; i--, j--) {
                carry += j >= 0 ? base[j] & 255 : sign;
                field[i] = (byte)carry;
                carry >>= 8;
            }
            int first = Integer.BYTES;
            while (first < end - 1 && field[first] == (field[first + 1] >> 7)) first++;
            int header = first - Integer.BYTES;
            putInt(header, end - first);
            hash.update(field, header, end - header);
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
            putInt(0, bytes);
            for (int i = 0; i < bytes; i++) field[Integer.BYTES + i] = (byte)(value >> ((bytes - 1 - i) * 8));
            hash.update(field, 0, Integer.BYTES + bytes);
        }

        private void updateInt(int value) {
            putInt(0, value); hash.update(field, 0, Integer.BYTES);
        }

        private void putInt(int at, int value) {
            field[at] = (byte)(value >>> 24); field[at + 1] = (byte)(value >>> 16);
            field[at + 2] = (byte)(value >>> 8); field[at + 3] = (byte)value;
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
