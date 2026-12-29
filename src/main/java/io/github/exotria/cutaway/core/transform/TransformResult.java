package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.timeline.TimelineEntry;

import java.util.List;
import java.util.Set;

/**
 * Outcome of an atomic spatial transformation, including collision coordinates and non-tiltable warnings.
 */
public record TransformResult(
    boolean success,
    Status status,
    String message,
    Set<IntVec3> collidingCoords,
    Set<IntVec3> nonTiltableWarnings,
    List<IntVec3> newSelectionCoords,
    TimelineEntry timelineEntry
) {
    public enum Status {
        OK,
        EMPTY_SELECTION,
        BLOCKED_BY_LOCK,
        BLOCKED_BY_COLLISION,
        BLOCKED_BY_UNMOVABLE
    }

    public static TransformResult fail(Status status, String message, Set<IntVec3> collisions) {
        return new TransformResult(false, status, message, collisions, Set.of(), List.of(), null);
    }

    public static TransformResult ok(
        String message,
        Set<IntVec3> nonTiltableWarnings,
        List<IntVec3> newSelectionCoords,
        TimelineEntry entry
    ) {
        return new TransformResult(true, Status.OK, message, Set.of(), nonTiltableWarnings, newSelectionCoords, entry);
    }
}
