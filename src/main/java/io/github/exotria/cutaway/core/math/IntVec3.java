package io.github.exotria.cutaway.core.math;

/**
 * Immutable 3D integer coordinate used across the pure-logic Cutaway engine.
 */
public record IntVec3(int x, int y, int z) implements Comparable<IntVec3> {

    public static final IntVec3 ZERO = new IntVec3(0, 0, 0);

    public IntVec3 add(int dx, int dy, int dz) {
        return new IntVec3(x + dx, y + dy, z + dz);
    }

    public IntVec3 add(IntVec3 other) {
        return new IntVec3(x + other.x, y + other.y, z + other.z);
    }

    public IntVec3 subtract(IntVec3 other) {
        return new IntVec3(x - other.x, y - other.y, z - other.z);
    }

    public IntVec3 relative(Direction3D dir) {
        return relative(dir, 1);
    }

    public IntVec3 relative(Direction3D dir, int distance) {
        return new IntVec3(x + dir.dx() * distance, y + dir.dy() * distance, z + dir.dz() * distance);
    }

    public int get(Axis3D axis) {
        return switch (axis) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
    }

    public IntVec3 with(Axis3D axis, int value) {
        return switch (axis) {
            case X -> new IntVec3(value, y, z);
            case Y -> new IntVec3(x, value, z);
            case Z -> new IntVec3(x, y, value);
        };
    }

    /**
     * Rotates this point around an integer pivot by quarterTurns (using the same convention as
     * {@link Direction3D#rotateAround(Axis3D, int)}).
     */
    public IntVec3 rotateAround(IntVec3 pivot, Axis3D axis, int quarterTurns) {
        int steps = Math.floorMod(quarterTurns, 4);
        if (steps == 0) {
            return this;
        }
        int rx = x - pivot.x;
        int ry = y - pivot.y;
        int rz = z - pivot.z;
        for (int i = 0; i < steps; i++) {
            int nx = rx;
            int ny = ry;
            int nz = rz;
            switch (axis) {
                case Y -> {
                    // NORTH (0,0,-1) -> EAST (1,0,0); EAST (1,0,0) -> SOUTH (0,0,1)
                    nx = -rz;
                    nz = rx;
                }
                case X -> {
                    // UP (0,1,0) -> NORTH (0,0,-1); NORTH (0,0,-1) -> DOWN (0,-1,0)
                    ny = rz;
                    nz = -ry;
                }
                case Z -> {
                    // UP (0,1,0) -> EAST (1,0,0); EAST (1,0,0) -> DOWN (0,-1,0)
                    nx = ry;
                    ny = -rx;
                }
            }
            rx = nx;
            ry = ny;
            rz = nz;
        }
        return new IntVec3(pivot.x + rx, pivot.y + ry, pivot.z + rz);
    }

    /**
     * Mirrors this point across the given plane coordinate on {@code mirrorAxis}.
     */
    public IntVec3 mirrorAcross(Axis3D mirrorAxis, int planeCoord) {
        return switch (mirrorAxis) {
            case X -> new IntVec3(2 * planeCoord - x, y, z);
            case Y -> new IntVec3(x, 2 * planeCoord - y, z);
            case Z -> new IntVec3(x, y, 2 * planeCoord - z);
        };
    }

    @Override
    public int compareTo(IntVec3 o) {
        int cmp = Integer.compare(this.x, o.x);
        if (cmp != 0) return cmp;
        cmp = Integer.compare(this.y, o.y);
        if (cmp != 0) return cmp;
        return Integer.compare(this.z, o.z);
    }
}
