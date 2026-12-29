package io.github.exotria.cutaway.core.math;

/**
 * Represents a single open drafting seam along one axis.
 * All real coordinates with {@code coord >= cutIndex} are shifted by {@code gapSize}.
 */
public record Seam(int cutIndex, int gapSize) implements Comparable<Seam> {

    public Seam {
        if (gapSize <= 0) {
            throw new IllegalArgumentException("Seam gapSize must be positive, got: " + gapSize);
        }
    }

    @Override
    public int compareTo(Seam other) {
        return Integer.compare(this.cutIndex, other.cutIndex);
    }
}
