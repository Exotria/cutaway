package io.github.exotria.cutaway.core.adapter;

import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Thin abstraction boundary isolating Cutaway's pure-logic engines from Sable / Minecraft runtime
 * classes (Design Doc Section 1 & Section 6).
 */
public interface ISublevelAdapter {

    boolean exists(UUID sublevelId);

    Optional<IntBounds> getLocalBounds(UUID sublevelId);

    Map<IntVec3, BlockData> snapshotNonAirBlocks(UUID sublevelId);

    SublevelPose getPose(UUID sublevelId);

    void setPose(UUID sublevelId, SublevelPose pose);

    /**
     * Spawns a new static, non-colliding, level (0 pitch/roll) host sub-level for a ProxyView.
     */
    UUID createProxyHostSublevel(SublevelPose levelPose, String debugName);

    void removeProxyHostSublevel(UUID proxyHostId);

    /**
     * Locks or unlocks rigid-body physics, gravity, and thrusters on the given sub-level.
     */
    void setPhysicsFrozen(UUID sublevelId, boolean frozen);

    /**
     * Suppresses Sable's SubLevelHeatMapManager connectivity splitter on proxy views and frozen
     * real sub-levels so air-gapped proxy blocks or temporarily detached WIP blocks never split.
     */
    void setSplittingSuppressed(UUID sublevelId, boolean suppressed);

    /**
     * Acquires temporary chunk/sub-level loading tickets covering both real and proxy footprints.
     */
    void acquireLoadingTickets(UUID sublevelId, IntBounds localBounds);

    void releaseLoadingTickets(UUID sublevelId);

    boolean areChunksLoaded(UUID sublevelId, IntBounds localBounds);

    BlockData getBlock(UUID sublevelId, IntVec3 localPos);

    /**
     * Writes a block silently without triggering BlockBehaviour#onRemove item scattering or
     * premature neighbor pop-offs (used in Pass 1 and Pass 2 of atomic transforms).
     */
    void setBlockSilent(UUID sublevelId, IntVec3 localPos, BlockData data);

    /**
     * Writes a normal block update (used by manual edits outside atomic transform passes).
     */
    void setBlockNormal(UUID sublevelId, IntVec3 localPos, BlockData data);

    /**
     * Triggers a single consolidated client/neighbor sync pass after Pass 2 of an atomic transform.
     */
    void triggerPostTransformSync(UUID sublevelId, Collection<IntVec3> touchedPositions);

    /**
     * Enumerates attached child sub-levels (e.g., ropes, turrets, gondolas) for recursive freezing.
     */
    List<UUID> getAttachedChildSublevels(UUID parentSublevelId);

    /**
     * Returns true if the candidate world-space AABB clips solid world terrain or another non-ignored sub-level.
     */
    boolean isWorldBoundsObstructed(IntBounds worldBounds, UUID ignoreSublevelId);
}
