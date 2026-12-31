package dev.kyoki.unbound.worldgen;

/** A dimension keeps its extension recipe revision for the lifetime of its saved terrain. */
public enum NetherExtensions {
    LEGACY(""), GLOWSTONE("extension_v1 glowstone\n"), SPRINGS("extension_v2 glowstone springs\n"),
    FIRE("extension_v3 glowstone springs fire\n"),
    MUSHROOMS("extension_v4 glowstone springs fire mushrooms\n"),
    FLORA("extension_v5 glowstone springs fire mushrooms flora\n"),
    PILLARS("extension_v6 glowstone springs fire mushrooms flora pillars\n"),
    VINES("extension_v7 glowstone springs fire mushrooms flora pillars vines\n"),
    FUNGI("extension_v8 glowstone springs fire mushrooms flora pillars vines fungi\n"),
    DELTAS("extension_v9 glowstone springs fire mushrooms flora pillars vines fungi deltas\n"),
    TWISTING("extension_v10 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting\n"),
    FORESTS("extension_v11 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests\n"),
    SUPPORT("extension_v12 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests support\n");

    private final String record;
    NetherExtensions(String record) { this.record = record; }
    public String ownerRecord() { return record; }
}
