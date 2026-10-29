package dev.kyoki.unbound.pager;

import java.util.Arrays;

/** A chunk payload as stored, with the worldgen version it was written under. Payload is opaque bytes. */
public record StoredChunk(byte[] payload, int worldgenVersion) {
    public StoredChunk {
        payload = payload.clone();
    }
    @Override public byte[] payload() { return payload.clone(); }
    @Override public boolean equals(Object o) {
        return o instanceof StoredChunk c && c.worldgenVersion == worldgenVersion && Arrays.equals(c.payload, payload);
    }
    @Override public int hashCode() { return 31 * Arrays.hashCode(payload) + worldgenVersion; }
    @Override public String toString() { return "StoredChunk[" + payload.length + " bytes, v" + worldgenVersion + "]"; }
}
