package io.github.exotria.cutaway.core.room;

import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.IntBounds;

import java.util.UUID;

/**
 * One real sub-level mirrored inside the shared ProxyView host sub-level.
 * Nested child sub-levels each receive their own independent ProxyCluster (no grid merging).
 */
public final class ProxyCluster {

    private final UUID targetSublevelId;
    private CoordinateMapper mapper;
    private IntBounds realBounds;

    public ProxyCluster(UUID targetSublevelId, CoordinateMapper mapper, IntBounds realBounds) {
        this.targetSublevelId = targetSublevelId;
        this.mapper = mapper;
        this.realBounds = realBounds;
    }

    public UUID targetSublevelId() {
        return targetSublevelId;
    }

    public CoordinateMapper mapper() {
        return mapper;
    }

    public void setMapper(CoordinateMapper mapper) {
        this.mapper = mapper;
    }

    public IntBounds realBounds() {
        return realBounds;
    }

    public void setRealBounds(IntBounds realBounds) {
        this.realBounds = realBounds;
    }

    public IntBounds expandedProxyBounds() {
        return mapper.computeExpandedBounds(realBounds);
    }
}
