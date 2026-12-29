package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player selection of real local coordinates inside a target sub-level, highlighted identically
 * on both the real contraption and the exploded ProxyView.
 */
public final class SelectionSet {

    private final UUID sublevelId;
    private final Set<IntVec3> positions = new LinkedHashSet<>();

    public SelectionSet(UUID sublevelId) {
        this.sublevelId = sublevelId;
    }

    public SelectionSet(UUID sublevelId, Collection<IntVec3> initial) {
        this.sublevelId = sublevelId;
        if (initial != null) {
            this.positions.addAll(initial);
        }
    }

    public UUID sublevelId() {
        return sublevelId;
    }

    public boolean isEmpty() {
        return positions.isEmpty();
    }

    public int size() {
        return positions.size();
    }

    public boolean contains(IntVec3 pos) {
        return positions.contains(pos);
    }

    public Set<IntVec3> positions() {
        return Collections.unmodifiableSet(positions);
    }

    public void add(IntVec3 pos) {
        positions.add(pos);
    }

    public void addAll(Collection<IntVec3> coords) {
        positions.addAll(coords);
    }

    public void remove(IntVec3 pos) {
        positions.remove(pos);
    }

    public void clear() {
        positions.clear();
    }

    public void replaceWith(Collection<IntVec3> coords) {
        positions.clear();
        positions.addAll(coords);
    }

    public Optional<IntBounds> bounds() {
        return IntBounds.enclosing(positions);
    }
}
