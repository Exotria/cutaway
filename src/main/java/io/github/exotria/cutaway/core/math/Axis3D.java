package io.github.exotria.cutaway.core.math;

public enum Axis3D {
    X,
    Y,
    Z;

    public IntVec3 unitVector() {
        return switch (this) {
            case X -> new IntVec3(1, 0, 0);
            case Y -> new IntVec3(0, 1, 0);
            case Z -> new IntVec3(0, 0, 1);
        };
    }
}
