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

    /**
     * Searches around a real contraption's anchor ({@code baseOrigin}) across all 4 cardinal
     * directions, diagonals, and elevated open-sky rings to find a wide-open unobstructed location
     * for spawning or auto-relocating a ProxyView.
     *
     * <p>Tries a 2-block air breathing margin around {@code expandedLocalBounds} first so the
     * proxy stays clear of hillsides and neighboring contraptions, then falls back to exact bounds
     * if the area is tightly enclosed.
     */
    public static ClearanceResult findOpenSpace(
        IntVec3 baseOrigin,
        IntBounds expandedLocalBounds,
        IntBounds realLocalBounds,
        Predicate<IntBounds> isObstructed,
        int maxSearchRadius
    ) {
        int baseGapX = Math.max(6, (realLocalBounds.sizeX() + expandedLocalBounds.sizeX()) / 2 + 4);
        int baseGapZ = Math.max(6, (realLocalBounds.sizeZ() + expandedLocalBounds.sizeZ()) / 2 + 4);
        int baseGapY = Math.max(6, (realLocalBounds.sizeY() + expandedLocalBounds.sizeY()) / 2 + 4);
        int searchLimit = Math.max(12, maxSearchRadius);

        int[][] horizontalDirs = new int[][] {
            { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 },
            { 1, 1 }, { 1, -1 }, { -1, 1 }, { -1, -1 }
        };
        int[] yLifts = new int[] { 0, 4, 8, 12, 16 };

        for (int margin : new int[] { 2, 0 }) {
            for (int yLift : yLifts) {
                for (int extra = 0; extra <= searchLimit; extra += 4) {
                    for (int[] d : horizontalDirs) {
                        int dx = d[0] * (baseGapX + extra);
                        int dz = d[1] * (baseGapZ + extra);
                        IntVec3 offset = new IntVec3(dx, yLift, dz);
                        IntBounds worldBounds = expandedLocalBounds.translate(baseOrigin.add(offset));
                        IntBounds checkBounds = margin > 0 ? inflate(worldBounds, margin) : worldBounds;
                        if (!isObstructed.test(checkBounds)) {
                            Status status = (dx == baseGapX && dz == 0 && yLift == 0) ? Status.CLEAR : Status.AUTO_NUDGED;
                            return new ClearanceResult(status, offset, worldBounds);
                        }
                    }
                }
            }

            // Open-sky fallback directly above the contraption
            for (int extraY = 0; extraY <= searchLimit; extraY += 4) {
                IntVec3 offset = new IntVec3(0, baseGapY + extraY, 0);
                IntBounds worldBounds = expandedLocalBounds.translate(baseOrigin.add(offset));
                IntBounds checkBounds = margin > 0 ? inflate(worldBounds, margin) : worldBounds;
                if (!isObstructed.test(checkBounds)) {
                    return new ClearanceResult(Status.AUTO_NUDGED, offset, worldBounds);
                }
            }
        }

        IntVec3 fallback = new IntVec3(baseGapX, 0, 0);
        return new ClearanceResult(Status.BLOCKED, fallback, expandedLocalBounds.translate(baseOrigin.add(fallback)));
    }

    private static IntBounds inflate(IntBounds b, int margin) {
        return new IntBounds(
            new IntVec3(b.min().x() - margin, b.min().y() - margin, b.min().z() - margin),
            new IntVec3(b.max().x() + margin, b.max().y() + margin, b.max().z() + margin)
        );
    }
}
