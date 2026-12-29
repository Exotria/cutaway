package io.github.exotria.cutaway.core.adapter;

import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-Java in-memory {@link ISublevelAdapter} implementation for headless JUnit testing.
 * Tracks container drop safety, freeze state, splitter suppression, chunk tickets, and terrain obstacles.
 */
public class HeadlessSublevelAdapter implements ISublevelAdapter {

    public static final class SublevelRecord {
        public final UUID id;
        public final String name;
        public SublevelPose pose;
        public final Map<IntVec3, BlockData> blocks = new LinkedHashMap<>();
        public final List<UUID> children = new ArrayList<>();
        public boolean physicsFrozen = false;
        public boolean splittingSuppressed = false;
        public boolean ticketsHeld = false;
        public boolean chunksLoaded = true;
        public int syncCount = 0;

        public SublevelRecord(UUID id, String name, SublevelPose pose) {
            this.id = id;
            this.name = name;
            this.pose = pose;
        }
    }

    private final Map<UUID, SublevelRecord> sublevels = new HashMap<>();
    private final Set<IntBounds> worldObstacles = new HashSet<>();
    private int containerDropsTriggered = 0;

    public SublevelRecord registerSublevel(UUID id, String name, SublevelPose pose) {
        SublevelRecord rec = new SublevelRecord(id, name, pose);
        sublevels.put(id, rec);
        return rec;
    }

    public SublevelRecord getRecord(UUID id) {
        return sublevels.get(id);
    }

    public void addWorldObstacle(IntBounds obstacle) {
        worldObstacles.add(obstacle);
    }

    public void clearWorldObstacles() {
        worldObstacles.clear();
    }

    public int getContainerDropsTriggered() {
        return containerDropsTriggered;
    }

    @Override
    public boolean exists(UUID sublevelId) {
        return sublevels.containsKey(sublevelId);
    }

    @Override
    public Optional<IntBounds> getLocalBounds(UUID sublevelId) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec == null || rec.blocks.isEmpty()) {
            return Optional.empty();
        }
        return IntBounds.enclosing(rec.blocks.keySet());
    }

    @Override
    public Map<IntVec3, BlockData> snapshotNonAirBlocks(UUID sublevelId) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec == null) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(rec.blocks));
    }

    @Override
    public SublevelPose getPose(UUID sublevelId) {
        SublevelRecord rec = require(sublevelId);
        return rec.pose;
    }

    @Override
    public void setPose(UUID sublevelId, SublevelPose pose) {
        require(sublevelId).pose = pose;
    }

    @Override
    public UUID createProxyHostSublevel(SublevelPose levelPose, String debugName) {
        UUID id = UUID.randomUUID();
        SublevelRecord rec = new SublevelRecord(id, debugName, levelPose);
        rec.physicsFrozen = true;
        rec.splittingSuppressed = true;
        sublevels.put(id, rec);
        return id;
    }

    @Override
    public void removeProxyHostSublevel(UUID proxyHostId) {
        sublevels.remove(proxyHostId);
    }

    @Override
    public void setPhysicsFrozen(UUID sublevelId, boolean frozen) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec != null) {
            rec.physicsFrozen = frozen;
        }
    }

    @Override
    public void setSplittingSuppressed(UUID sublevelId, boolean suppressed) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec != null) {
            rec.splittingSuppressed = suppressed;
        }
    }

    @Override
    public void acquireLoadingTickets(UUID sublevelId, IntBounds localBounds) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec != null) {
            rec.ticketsHeld = true;
        }
    }

    @Override
    public void releaseLoadingTickets(UUID sublevelId) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec != null) {
            rec.ticketsHeld = false;
        }
    }

    @Override
    public boolean areChunksLoaded(UUID sublevelId, IntBounds localBounds) {
        SublevelRecord rec = sublevels.get(sublevelId);
        return rec != null && rec.chunksLoaded;
    }

    @Override
    public BlockData getBlock(UUID sublevelId, IntVec3 localPos) {
        SublevelRecord rec = require(sublevelId);
        return rec.blocks.getOrDefault(localPos, BlockData.AIR);
    }

    @Override
    public void setBlockSilent(UUID sublevelId, IntVec3 localPos, BlockData data) {
        SublevelRecord rec = require(sublevelId);
        if (data == null || data.air()) {
            rec.blocks.remove(localPos);
        } else {
            rec.blocks.put(localPos, data);
        }
    }

    @Override
    public void setBlockNormal(UUID sublevelId, IntVec3 localPos, BlockData data) {
        SublevelRecord rec = require(sublevelId);
        BlockData previous = rec.blocks.getOrDefault(localPos, BlockData.AIR);
        if (previous.container() && (data == null || data.air())) {
            containerDropsTriggered++;
        }
        setBlockSilent(sublevelId, localPos, data);
    }

    @Override
    public void triggerPostTransformSync(UUID sublevelId, Collection<IntVec3> touchedPositions) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec != null) {
            rec.syncCount++;
        }
    }

    @Override
    public List<UUID> getAttachedChildSublevels(UUID parentSublevelId) {
        SublevelRecord rec = sublevels.get(parentSublevelId);
        return rec == null ? List.of() : Collections.unmodifiableList(rec.children);
    }

    @Override
    public boolean isWorldBoundsObstructed(IntBounds worldBounds, UUID ignoreSublevelId) {
        for (IntBounds obstacle : worldObstacles) {
            if (obstacle.intersects(worldBounds)) {
                return true;
            }
        }
        return false;
    }

    private SublevelRecord require(UUID sublevelId) {
        SublevelRecord rec = sublevels.get(sublevelId);
        if (rec == null) {
            throw new IllegalStateException("Unknown sublevel: " + sublevelId);
        }
        return rec;
    }
}
