package dev.kyoki.unbound.worldgen;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Modifier;
import net.minecraft.util.thread.LockHelper;

/**
 * One independent misuse detector per vanilla palette. An uncontended
 * acquire/release needs only one volatile slot. The first collision
 * permanently promotes this palette to the native two-thread crash path.
 */
public final class PaletteGuard {
    private static final String NAME = "PalettedContainer";
    // Identity token only. Never invoke lock or unlock on this shared instance.
    private static final LockHelper HELD = new LockHelper(NAME);

    private PaletteGuard() {}

    // Resolve once after transformation. A mixin collision can rename a private field.
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.FIELD)
    public @interface Slot {}

    public static VarHandle access(MethodHandles.Lookup lookup) {
        VarHandle handle = null;
        for (var field : lookup.lookupClass().getDeclaredFields()) {
            if (!field.isAnnotationPresent(Slot.class)) continue;
            if (handle != null || field.getType() != LockHelper.class
                    || Modifier.isStatic(field.getModifiers()) || !Modifier.isVolatile(field.getModifiers())) {
                throw new IllegalStateException("Invalid palette guard slot " + field);
            }
            try {
                handle = lookup.unreflectVarHandle(field);
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException(failure);
            }
        }
        if (handle == null) throw new IllegalStateException("Missing palette guard slot in " + lookup.lookupClass());
        return handle;
    }

    public static LockHelper placeholder() { return HELD; }

    public static void lock(VarHandle slot, Object owner) {
        for (;;) {
            if (slot.compareAndSet(owner, null, HELD)) return;
            LockHelper current = (LockHelper) slot.getVolatile(owner);
            if (current == null) continue;
            if (current == HELD) {
                // Mirror the existing owner's permit before publishing. The
                // owner either released first (retry) or releases this exact
                // helper. Native unlock is allowed from another thread.
                current = new LockHelper(NAME);
                current.lock();
                if (!slot.compareAndSet(owner, HELD, current)) continue;
            }
            current.lock();
            return;
        }
    }

    public static void unlock(VarHandle slot, Object owner) {
        if (slot.compareAndSet(owner, HELD, null)) return;
        LockHelper current = (LockHelper) slot.getVolatile(owner);
        if (current == null || current == HELD) throw new IllegalStateException("Unpaired palette unlock");
        current.unlock();
    }
}
