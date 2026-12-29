package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Pure-logic selection algorithms for Cutaway: Box Drag, Plane/Slice Select, Connected Component
 * (Flood-Fill), and Highlight Matching (Design Doc Section 5B / Milestone 3).
 */
public final class SelectionTools {

    private SelectionTools() {}

    /**
     * Selects all non-air blocks enclosed in the inclusive 3D box between {@code cornerA} and {@code cornerB}.
     */
    public static Set<IntVec3> selectBox(UUID sublevelId, IntVec3 cornerA, IntVec3 cornerB, ISublevelAdapter adapter) {
        IntBounds box = new IntBounds(
            new IntVec3(
                Math.min(cornerA.x(), cornerB.x()),
                Math.min(cornerA.y(), cornerB.y()),
                Math.min(cornerA.z(), cornerB.z())
            ),
            new IntVec3(
                Math.max(cornerA.x(), cornerB.x()),
                Math.max(cornerA.y(), cornerB.y()),
                Math.max(cornerA.z(), cornerB.z())
            )
        );
        Set<IntVec3> selected = new LinkedHashSet<>();
        for (Map.Entry<IntVec3, BlockData> e : adapter.snapshotNonAirBlocks(sublevelId).entrySet()) {
            if (!e.getValue().air() && box.contains(e.getKey())) {
                selected.add(e.getKey());
            }
        }
        return selected;
    }

    /**
     * Selects an entire X, Y, or Z plane (slice) of non-air blocks in {@code sublevelId}.
     */
    public static Set<IntVec3> selectPlane(UUID sublevelId, Axis3D axis, int planeCoord, ISublevelAdapter adapter) {
        Set<IntVec3> selected = new LinkedHashSet<>();
        for (Map.Entry<IntVec3, BlockData> e : adapter.snapshotNonAirBlocks(sublevelId).entrySet()) {
            if (!e.getValue().air() && e.getKey().get(axis) == planeCoord) {
                selected.add(e.getKey());
            }
        }
        return selected;
    }

    /**
     * Performs a 6-connected BFS flood-fill starting at {@code seed}, collecting adjacent blocks
     * that satisfy {@code matcher} up to {@code maxBlocks}.
     */
    public static Set<IntVec3> selectConnected(
        UUID sublevelId,
        IntVec3 seed,
        int maxBlocks,
        Predicate<BlockData> matcher,
        ISublevelAdapter adapter
    ) {
        BlockData start = adapter.getBlock(sublevelId, seed);
        if (start.air() || !matcher.test(start)) {
            return Set.of();
        }
        Set<IntVec3> visited = new LinkedHashSet<>();
        Deque<IntVec3> queue = new ArrayDeque<>();
        visited.add(seed);
        queue.add(seed);

        while (!queue.isEmpty() && visited.size() < maxBlocks) {
            IntVec3 cur = queue.removeFirst();
            for (Direction3D dir : Direction3D.values()) {
                if (visited.size() >= maxBlocks) break;
                IntVec3 next = cur.relative(dir);
                if (visited.contains(next)) continue;
                BlockData candidate = adapter.getBlock(sublevelId, next);
                if (!candidate.air() && matcher.test(candidate)) {
                    visited.add(next);
                    queue.addLast(next);
                }
            }
        }
        return visited;
    }

    /**
     * Convenience overload selecting all 6-connected blocks sharing the seed block's exact {@code blockId}.
     */
    public static Set<IntVec3> selectConnectedSameBlock(
        UUID sublevelId,
        IntVec3 seed,
        int maxBlocks,
        ISublevelAdapter adapter
    ) {
        BlockData start = adapter.getBlock(sublevelId, seed);
        if (start.air()) return Set.of();
        String targetId = start.blockId();
        return selectConnected(sublevelId, seed, maxBlocks, b -> targetId.equals(b.blockId()), adapter);
    }

    /**
     * Finds every block in the sub-level matching {@code targetBlockId} (powers Highlight Matching filter).
     */
    public static Set<IntVec3> findMatchingBlocks(UUID sublevelId, String targetBlockId, ISublevelAdapter adapter) {
        Set<IntVec3> matches = new LinkedHashSet<>();
        for (Map.Entry<IntVec3, BlockData> e : adapter.snapshotNonAirBlocks(sublevelId).entrySet()) {
            if (!e.getValue().air() && targetBlockId.equals(e.getValue().blockId())) {
                matches.add(e.getKey());
            }
        }
        return matches;
    }
}
