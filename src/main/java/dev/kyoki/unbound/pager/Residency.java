package dev.kyoki.unbound.pager;

/** Where a chunk currently lives. HOT is owned by the engine; WARM is in RAM; COLD is on disk; ABSENT is nowhere (never edited, or pristine). */
public enum Residency { HOT, WARM, COLD, ABSENT }
