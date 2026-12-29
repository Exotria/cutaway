package io.github.exotria.cutaway.mc;

/**
 * Thread-local guards used during Pass 1/Pass 2 atomic transforms and proxy syncs to suppress
 * container item drops and prevent recursive sync loops.
 */
public final class SilentRemovalGuard {

    private static final ThreadLocal<Integer> SILENT_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> PROXY_SYNC_DEPTH = ThreadLocal.withInitial(() -> 0);

    private SilentRemovalGuard() {}

    public static boolean isSilentTransformActive() {
        return SILENT_DEPTH.get() > 0;
    }

    public static boolean isInternalProxySyncActive() {
        return PROXY_SYNC_DEPTH.get() > 0;
    }

    public static void runSilent(Runnable action) {
        SILENT_DEPTH.set(SILENT_DEPTH.get() + 1);
        try {
            action.run();
        } finally {
            int next = SILENT_DEPTH.get() - 1;
            if (next <= 0) {
                SILENT_DEPTH.remove();
            } else {
                SILENT_DEPTH.set(next);
            }
        }
    }

    public static void runInternalProxySync(Runnable action) {
        PROXY_SYNC_DEPTH.set(PROXY_SYNC_DEPTH.get() + 1);
        try {
            action.run();
        } finally {
            int next = PROXY_SYNC_DEPTH.get() - 1;
            if (next <= 0) {
                PROXY_SYNC_DEPTH.remove();
            } else {
                PROXY_SYNC_DEPTH.set(next);
            }
        }
    }
}
