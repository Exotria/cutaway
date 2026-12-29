package io.github.exotria.cutaway.core.math;

/**
 * Built-in view stride presets for the shared ProxyView.
 */
public enum ViewMode {
    COMPACT_SEAMS(1, 1, 1),
    GLOBAL_STRIDE_2(2, 2, 2),
    DECK_SLICE(1, 2, 1);

    private final IntVec3 baseStride;

    ViewMode(int sx, int sy, int sz) {
        this.baseStride = new IntVec3(sx, sy, sz);
    }

    public IntVec3 baseStride() {
        return baseStride;
    }
}
