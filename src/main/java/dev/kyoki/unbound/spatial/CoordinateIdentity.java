package dev.kyoki.unbound.spatial;

/** Selects the exact coordinate identity used by a dimension's storage and generation. */
public enum CoordinateIdentity {
    LEGACY(1, "legacy"),
    COMPACT_NUMERIC(2, "compact_numeric");

    private final int version;
    private final String serializedName;

    CoordinateIdentity(int version, String serializedName) {
        this.version = version;
        this.serializedName = serializedName;
    }

    public int version() {
        return version;
    }

    public String serializedName() {
        return serializedName;
    }

    public byte[] digest(ExactInteger value) {
        return this == LEGACY ? value.canonicalDigest() : value.numericDigest();
    }

    public static CoordinateIdentity fromVersion(int version) {
        return switch (version) {
            case 1 -> LEGACY;
            case 2 -> COMPACT_NUMERIC;
            default -> throw new IllegalArgumentException("Unknown coordinate identity version " + version);
        };
    }

    public static CoordinateIdentity fromName(String name) {
        for (var identity : values()) {
            if (identity.serializedName.equals(name)) return identity;
        }
        throw new IllegalArgumentException("Unknown coordinate identity " + name);
    }
}
