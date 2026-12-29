package io.github.exotria.cutaway.core.math;

import java.util.function.Predicate;

/**
 * Evaluates whether an expanded ProxyView AABB clears terrain and the frozen real contraption,
 * attempting minimal auto-nudges before blocking expansion (Design Doc Section 3C).
 */
public final class TerrainClearanceSolver {

    public enum Status {
        CLEAR,
        AUTO_NUDGED,
        BLOCKED
    }

    public record ClearanceResult(Status status, IntVec3 nudgeOffset, IntBounds resolvedBounds) {
        public boolean isAllowed() {
            return status != Status.BLOCKED;
        }
    }

    private TerrainClearanceSolver() {}

    /**
     * Checks {@code proposedBounds} against {@code isObstructed}. If obstructed, searches outward
     * along cardinal/upward directions up to {@code maxNudgeDistance} for the minimal clear offset.
     */
    public static ClearanceResult solve(
        IntBounds proposedBounds,
        Predicate<IntBounds> isObstructed,
        int maxNudgeDistance
    ) {
        if (!isObstructed.test(proposedBounds)) {
            return new ClearanceResult(Status.CLEAR, IntVec3.ZERO, proposedBounds);
        }

        // Prefer minimal upward/lateral nudges so flatgrass/hangar workspaces stay grounded and readable.
        Direction3D[] searchOrder = new Direction3D[] {
            Direction3D.UP,
            Direction3D.EAST,
            Direction3D.WEST,
            Direction3D.SOUTH,
            Direction3D.NORTH,
            Direction3D.DOWN
        };

        for (int dist = 1; dist <= maxNudgeDistance; dist++) {
            for (Direction3D dir : searchOrder) {
                IntVec3 offset = IntVec3.ZERO.relative(dir, dist);
                IntBounds candidate = proposedBounds.translate(offset);
                if (!isObstructed.test(candidate)) {
                    return new ClearanceResult(Status.AUTO_NUDGED, offset, candidate);
                }
            }
        }

        // Secondary diagonal lift pass (up + horizontal) for stepped terrain / overhangs.
        Direction3D[] horizontals = new Direction3D[] {
            Direction3D.EAST, Direction3D.WEST, Direction3D.SOUTH, Direction3D.NORTH
        };
        for (int dist = 1; dist <= maxNudgeDistance; dist++) {
            for (Direction3D h : horizontals) {
                IntVec3 offset = new IntVec3(h.dx() * dist, dist, h.dz() * dist);
                IntBounds candidate = proposedBounds.translate(offset);
                if (!isObstructed.test(candidate)) {
                    return new ClearanceResult(Status.AUTO_NUDGED, offset, candidate);
                }
            }
        }

        return new ClearanceResult(Status.BLOCKED, IntVec3.ZERO, proposedBounds);
    }
}
