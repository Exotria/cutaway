package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.timeline.SublevelCoord;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side same-tick conflict locking so overlapping actions from teammates resolve
 * deterministically (first valid action wins; second receives a clean block-locked notice).
 */
public final class ConflictLockManager {

    private record LockHolder(UUID actorUuid, long expiresAtTick) {}

    private final Map<SublevelCoord, LockHolder> locks = new HashMap<>();

    /**
     * Attempts to lock all {@code coords} for {@code actorUuid} until {@code currentTick + durationTicks}.
     * Returns true if acquired cleanly; returns false without partial mutation if any coordinate is
     * currently locked by another player.
     */
    public boolean tryAcquire(UUID actorUuid, Collection<SublevelCoord> coords, long currentTick, int durationTicks) {
        pruneExpired(currentTick);
        for (SublevelCoord coord : coords) {
            LockHolder existing = locks.get(coord);
            if (existing != null && !existing.actorUuid().equals(actorUuid)) {
                return false;
            }
        }
        long expiresAt = currentTick + Math.max(1, durationTicks);
        for (SublevelCoord coord : coords) {
            locks.put(coord, new LockHolder(actorUuid, expiresAt));
        }
        return true;
    }

    public void releaseForActor(UUID actorUuid) {
        locks.entrySet().removeIf(e -> e.getValue().actorUuid().equals(actorUuid));
    }

    public void pruneExpired(long currentTick) {
        locks.entrySet().removeIf(e -> e.getValue().expiresAtTick() <= currentTick);
    }

    public void clear() {
        locks.clear();
    }
}
