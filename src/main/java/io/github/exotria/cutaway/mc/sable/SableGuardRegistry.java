package io.github.exotria.cutaway.mc.sable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe global registry checked by Mixins (e.g., {@code SubLevelHeatMapManagerMixin})
 * to suppress Sable connectivity splitting on active ProxyView hosts and frozen real targets.
 */
public final class SableGuardRegistry {

    private static final Set<UUID> SPLIT_SUPPRESSED_SUBLEVELS = ConcurrentHashMap.newKeySet();

    private SableGuardRegistry() {}

    public static void setSplittingSuppressed(UUID sublevelId, boolean suppressed) {
        if (suppressed) {
            SPLIT_SUPPRESSED_SUBLEVELS.add(sublevelId);
        } else {
            SPLIT_SUPPRESSED_SUBLEVELS.remove(sublevelId);
        }
    }

    public static boolean isSplittingSuppressed(UUID sublevelId) {
        return sublevelId != null && SPLIT_SUPPRESSED_SUBLEVELS.contains(sublevelId);
    }

    public static void clearAll() {
        SPLIT_SUPPRESSED_SUBLEVELS.clear();
    }
}
