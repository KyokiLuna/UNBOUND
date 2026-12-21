package dev.kyoki.unbound.gameplay;

/** Tick-based repeat independent of frame rate and operating-system keyboard repeat. */
public final class AltitudeHold {
    private int direction, ticks;
    public void begin(int sign) {
        if (direction == sign) return;
        direction = sign;
        ticks = 0;
    }
    public void release() { begin(0); }
    public int tick() {
        if (direction == 0 || ++ticks < 7) return 0;
        return direction * (ticks < 25 ? 1 : ticks < 60 ? 4 : 12);
    }
}
