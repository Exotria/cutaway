package io.github.exotria.cutaway.core.math;

import java.util.Collection;
import java.util.Optional;

/**
 * Inclusive 3D integer axis-aligned bounding box.
 */
public record IntBounds(IntVec3 min, IntVec3 max) {

    public IntBounds {
        if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            throw new IllegalArgumentException("Invalid bounds: min " + min + " > max " + max);
        }
    }

    public static Optional<IntBounds> enclosing(Collection<IntVec3> points) {
        if (points == null || points.isEmpty()) {
            return Optional.empty();
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (IntVec3 p : points) {
            if (p.x() < minX) minX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.z() < minZ) minZ = p.z();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() > maxY) maxY = p.y();
            if (p.z() > maxZ) maxZ = p.z();
        }
        return Optional.of(new IntBounds(new IntVec3(minX, minY, minZ), new IntVec3(maxX, maxY, maxZ)));
    }

    public boolean contains(IntVec3 p) {
        return p.x() >= min.x() && p.x() <= max.x()
            && p.y() >= min.y() && p.y() <= max.y()
            && p.z() >= min.z() && p.z() <= max.z();
    }

    public boolean intersects(IntBounds other) {
        return this.min.x() <= other.max.x() && this.max.x() >= other.min.x()
            && this.min.y() <= other.max.y() && this.max.y() >= other.min.y()
            && this.min.z() <= other.max.z() && this.max.z() >= other.min.z();
    }

    public IntBounds translate(IntVec3 offset) {
        return new IntBounds(min.add(offset), max.add(offset));
    }

    public IntBounds expand(int margin) {
        return new IntBounds(
            min.add(-margin, -margin, -margin),
            max.add(margin, margin, margin)
        );
    }

    public int sizeX() {
        return max.x() - min.x() + 1;
    }

    public int sizeY() {
        return max.y() - min.y() + 1;
    }

    public int sizeZ() {
        return max.z() - min.z() + 1;
    }

    public long volume() {
        return (long) sizeX() * sizeY() * sizeZ();
    }

    /**
     * Returns the integer-snapped center pivot using floor division so even-width selections stay
     * on the integer block grid without half-block drift.
     */
    public IntVec3 snappedCenterPivot() {
        return new IntVec3(
            Math.floorDiv(min.x() + max.x(), 2),
            Math.floorDiv(min.y() + max.y(), 2),
            Math.floorDiv(min.z() + max.z(), 2)
        );
    }
}
