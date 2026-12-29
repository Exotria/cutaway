package io.github.exotria.cutaway.core.math;

import java.util.Optional;

/**
 * Pure-Java 3D cardinal direction matching Minecraft's coordinate convention
 * (+X East, +Y Up, +Z South).
 */
public enum Direction3D {
    NORTH(0, 0, -1, Axis3D.Z, -1),
    SOUTH(0, 0, 1, Axis3D.Z, 1),
    WEST(-1, 0, 0, Axis3D.X, -1),
    EAST(1, 0, 0, Axis3D.X, 1),
    UP(0, 1, 0, Axis3D.Y, 1),
    DOWN(0, -1, 0, Axis3D.Y, -1);

    private final int dx;
    private final int dy;
    private final int dz;
    private final Axis3D axis;
    private final int sign;

    Direction3D(int dx, int dy, int dz, Axis3D axis, int sign) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.axis = axis;
        this.sign = sign;
    }

    public int dx() {
        return dx;
    }

    public int dy() {
        return dy;
    }

    public int dz() {
        return dz;
    }

    public Axis3D axis() {
        return axis;
    }

    public int sign() {
        return sign;
    }

    public boolean isHorizontal() {
        return axis != Axis3D.Y;
    }

    public IntVec3 normal() {
        return new IntVec3(dx, dy, dz);
    }

    public Direction3D opposite() {
        return switch (this) {
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case WEST -> EAST;
            case EAST -> WEST;
            case UP -> DOWN;
            case DOWN -> UP;
        };
    }

    /**
     * Rotates this direction around the given axis by quarterTurns (positive = clockwise when
     * looking from the positive end of the axis toward the origin, matching Minecraft's Y-axis
     * CLOCKWISE_90 convention where NORTH -> EAST -> SOUTH -> WEST).
     */
    public Direction3D rotateAround(Axis3D rotAxis, int quarterTurns) {
        int steps = Math.floorMod(quarterTurns, 4);
        if (steps == 0 || this.axis == rotAxis) {
            return this;
        }
        Direction3D cur = this;
        for (int i = 0; i < steps; i++) {
            cur = cur.rotateOnceCW(rotAxis);
        }
        return cur;
    }

    private Direction3D rotateOnceCW(Axis3D rotAxis) {
        return switch (rotAxis) {
            case Y -> switch (this) {
                case NORTH -> EAST;
                case EAST -> SOUTH;
                case SOUTH -> WEST;
                case WEST -> NORTH;
                default -> this;
            };
            case X -> switch (this) {
                case UP -> NORTH;
                case NORTH -> DOWN;
                case DOWN -> SOUTH;
                case SOUTH -> UP;
                default -> this;
            };
            case Z -> switch (this) {
                case UP -> EAST;
                case EAST -> DOWN;
                case DOWN -> WEST;
                case WEST -> UP;
                default -> this;
            };
        };
    }

    public Direction3D mirror(Axis3D mirrorAxis) {
        return this.axis == mirrorAxis ? this.opposite() : this;
    }

    public static Optional<Direction3D> fromVector(int x, int y, int z) {
        for (Direction3D dir : values()) {
            if (dir.dx == x && dir.dy == y && dir.dz == z) {
                return Optional.of(dir);
            }
        }
        return Optional.empty();
    }
}
