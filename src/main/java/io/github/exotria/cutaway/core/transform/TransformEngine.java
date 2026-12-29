package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;
import io.github.exotria.cutaway.core.timeline.TimelineEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Executes container-safe, two-pass atomic spatial transforms ({@code Push/Pull}, {@code Rotate},
 * {@code Mirror}) with strict collision blocking, multiplayer conflict locks, and unified
 * {@link EditTimeline} recording (Design Doc Section 7C).
 */
public final class TransformEngine {

    private TransformEngine() {}

    public static TransformResult execute(
        UUID sublevelId,
        Set<IntVec3> selectedPositions,
        TransformOp op,
        UUID actorUuid,
        String actorName,
        int actorColor,
        long currentTick,
        long timestampMs,
        ISublevelAdapter adapter,
        ConflictLockManager lockManager,
        EditTimeline timeline
    ) {
        if (selectedPositions == null || selectedPositions.isEmpty()) {
            return TransformResult.fail(TransformResult.Status.EMPTY_SELECTION, "No blocks selected.", Set.of());
        }

        // Snapshot source blocks (ignoring air coordinates accidentally included in selection)
        Map<IntVec3, BlockData> sources = new LinkedHashMap<>();
        Set<IntVec3> unmovables = new LinkedHashSet<>();
        for (IntVec3 pos : selectedPositions) {
            BlockData data = adapter.getBlock(sublevelId, pos);
            if (data.air()) {
                continue;
            }
            if (data.unmovable()) {
                unmovables.add(pos);
            }
            sources.put(pos, data);
        }

        if (sources.isEmpty()) {
            return TransformResult.fail(TransformResult.Status.EMPTY_SELECTION, "Selection contains only air.", Set.of());
        }
        if (!unmovables.isEmpty()) {
            return TransformResult.fail(
                TransformResult.Status.BLOCKED_BY_UNMOVABLE,
                "Transform blocked: selection contains unmovable blocks.",
                unmovables
            );
        }

        // Compute destinations and strictly check for collisions with non-selected blocks
        Map<IntVec3, IntVec3> srcToDst = new LinkedHashMap<>();
        Map<IntVec3, BlockData> transformedDst = new LinkedHashMap<>();
        Set<IntVec3> collisions = new LinkedHashSet<>();
        Set<IntVec3> nonTiltableWarnings = new LinkedHashSet<>();

        for (Map.Entry<IntVec3, BlockData> entry : sources.entrySet()) {
            IntVec3 src = entry.getKey();
            IntVec3 dst = op.mapPosition(src);
            srcToDst.put(src, dst);

            if (!sources.containsKey(dst)) {
                BlockData occupying = adapter.getBlock(sublevelId, dst);
                if (!occupying.air()) {
                    collisions.add(dst);
                }
            }

            BlockData mappedBlock = applyBlockTransform(entry.getValue(), op, dst, nonTiltableWarnings);
            transformedDst.put(dst, mappedBlock);
        }

        if (!collisions.isEmpty()) {
            return TransformResult.fail(
                TransformResult.Status.BLOCKED_BY_COLLISION,
                "Transform blocked: destination overlaps existing blocks.",
                collisions
            );
        }

        // Build combined source + destination footprint for conflict locking & timeline tracking
        Set<SublevelCoord> footprintCoords = new LinkedHashSet<>();
        for (IntVec3 src : sources.keySet()) {
            footprintCoords.add(new SublevelCoord(sublevelId, src));
        }
        for (IntVec3 dst : transformedDst.keySet()) {
            footprintCoords.add(new SublevelCoord(sublevelId, dst));
        }

        if (!lockManager.tryAcquire(actorUuid, footprintCoords, currentTick, 1)) {
            return TransformResult.fail(
                TransformResult.Status.BLOCKED_BY_LOCK,
                "Action blocked: block locked by teammate.",
                Set.of()
            );
        }

        // Capture full pre-snapshot (including destination air blocks)
        Map<SublevelCoord, BlockData> preSnapshot = new LinkedHashMap<>();
        for (SublevelCoord coord : footprintCoords) {
            preSnapshot.put(coord, adapter.getBlock(sublevelId, coord.pos()));
        }

        // Pass 1: Silently clear all source positions (suppressing container onRemove item drops)
        for (IntVec3 src : sources.keySet()) {
            adapter.setBlockSilent(sublevelId, src, BlockData.AIR);
        }

        // Pass 2: Silently write transformed blocks to destinations
        for (Map.Entry<IntVec3, BlockData> entry : transformedDst.entrySet()) {
            adapter.setBlockSilent(sublevelId, entry.getKey(), entry.getValue());
        }

        // Build post-snapshot across entire footprint
        Map<SublevelCoord, BlockData> postSnapshot = new LinkedHashMap<>();
        List<IntVec3> touched = new ArrayList<>(footprintCoords.size());
        for (SublevelCoord coord : footprintCoords) {
            touched.add(coord.pos());
            BlockData after = transformedDst.getOrDefault(coord.pos(), BlockData.AIR);
            postSnapshot.put(coord, after);
        }

        // Single consolidated sync pass
        adapter.triggerPostTransformSync(sublevelId, touched);

        TimelineEntry timelineEntry = timeline.recordTransform(
            actorUuid,
            actorName,
            actorColor,
            timestampMs,
            op.describe(sources.size()),
            preSnapshot,
            postSnapshot,
            op.visualHint()
        );

        return TransformResult.ok(
            op.describe(sources.size()),
            nonTiltableWarnings,
            new ArrayList<>(transformedDst.keySet()),
            timelineEntry
        );
    }

    private static BlockData applyBlockTransform(
        BlockData block,
        TransformOp op,
        IntVec3 dst,
        Set<IntVec3> nonTiltableWarnings
    ) {
        if (op instanceof TransformOp.Translate) {
            return block;
        }
        if (op instanceof TransformOp.Rotate rotate) {
            PropertyRemapper.RemapResult res = PropertyRemapper.rotate(block, rotate.axis(), rotate.quarterTurns());
            if (res.nonTiltableWarning()) {
                nonTiltableWarnings.add(dst);
            }
            return res.blockData();
        }
        if (op instanceof TransformOp.Mirror mirror) {
            return PropertyRemapper.mirror(block, mirror.mirrorAxis());
        }
        return block;
    }
}
