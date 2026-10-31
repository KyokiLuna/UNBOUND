package dev.kyoki.unbound.pager.mc;

/** Reuses the native IO worker's actual pager owner; no competing store is opened for admission. */
public interface RegionStorageAccess {
    UnboundStorage unbound$storage();
}
