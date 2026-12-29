package io.github.exotria.cutaway.core.math;

import java.util.Optional;

/**
 * Pure-logic helpers for per-player virtual {@code Drafting Floor}, {@code Y-Ceiling Clip},
 * and {@code Hinge Pivot} edge coordinates (Design Doc Section 4 & Section 7B/C).
 */
public final class DraftingFloorMath {

    private DraftingFloorMath() {}

    /**
     * Clamps the virtual floor footprint horizontally to the active ProxyView world bounds
     * (with a comfortable 1-block walkable walkway rim around the expanded contraption).
     */
    public static IntBounds floorFootprint(IntBounds proxyWorldBounds, int floorY) {
        return new IntBounds(
            new IntVec3(proxyWorldBounds.min().x() - 1, floorY, proxyWorldBounds.min().z() - 1),
            new IntVec3(proxyWorldBounds.max().x() + 1, floorY, proxyWorldBounds.max().z() + 1)
        );
    }

    /**
     * Returns true if a player at {@code (px, feetY, pz)} is currently standing on their personal
     * virtual Drafting Floor (used both for collision injection and resetting {@code aboveGroundTickCount}
     * on dedicated servers so Survival players are never kicked for flying).
     */
    public static boolean isStandingOnVirtualFloor(
        IntBounds proxyWorldBounds,
        Integer draftingFloorY,
        double playerX,
        double playerFeetY,
        double playerZ
    ) {
        if (draftingFloorY == null || proxyWorldBounds == null) {
            return false;
        }
        IntBounds fp = floorFootprint(proxyWorldBounds, draftingFloorY);
        boolean withinXZ = playerX >= fp.min().x() - 0.35 && playerX <= fp.max().x() + 1.35
            && playerZ >= fp.min().z() - 0.35 && playerZ <= fp.max().z() + 1.35;
        double floorTopY = draftingFloorY + 0.0625;
        return withinXZ && Math.abs(playerFeetY - floorTopY) <= 0.25;
    }

    /**
     * Computes the personal Y-Ceiling Clip cutoff ({@code draftingFloorY + ceilingClipOffset}), or
     * empty if ceiling clipping is disabled.
     */
    public static Optional<Integer> ceilingClipY(Integer draftingFloorY, Integer ceilingClipOffset) {
        if (ceilingClipOffset == null) {
            return Optional.empty();
        }
        int base = draftingFloorY != null ? draftingFloorY : 0;
        return Optional.of(base + Math.max(1, ceilingClipOffset));
    }

    public static boolean isHiddenByCeilingClip(int proxyY, Integer draftingFloorY, Integer ceilingClipOffset) {
        Optional<Integer> clipY = ceilingClipY(draftingFloorY, ceilingClipOffset);
        return clipY.isPresent() && proxyY > clipY.get();
    }

    /**
     * Computes a Hinge Pivot coordinate anchored on the clicked face edge of {@code bounds},
     * allowing selections to swing around a clicked edge instead of spinning in place.
     */
    public static IntVec3 hingePivot(IntBounds bounds, Direction3D clickedFace) {
        IntVec3 center = bounds.snappedCenterPivot();
        return switch (clickedFace) {
            case WEST -> new IntVec3(bounds.min().x(), center.y(), center.z());
            case EAST -> new IntVec3(bounds.max().x(), center.y(), center.z());
            case DOWN -> new IntVec3(center.x(), bounds.min().y(), center.z());
            case UP -> new IntVec3(center.x(), bounds.max().y(), center.z());
            case NORTH -> new IntVec3(center.x(), center.y(), bounds.min().z());
            case SOUTH -> new IntVec3(center.x(), center.y(), bounds.max().z());
        };
    }
}
