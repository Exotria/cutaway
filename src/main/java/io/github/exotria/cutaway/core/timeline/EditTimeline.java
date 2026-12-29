package io.github.exotria.cutaway.core.timeline;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unified, in-memory ring buffer tracking all room edits with monotonic {@code versionId} stamps
 * and symmetric {@code APPLIED <-> REVERTED} Survival-safe Undo/Redo (Design Doc Section 2B).
 */
public final class EditTimeline {

    private final int maxEntries;
    private final Deque<TimelineEntry> entries = new ArrayDeque<>();
    private final Map<SublevelCoord, Long> coordVersions = new HashMap<>();

    private long nextEntryId = 1L;
    private long nextVersionId = 1L;
    private long tickBarrierVersion = 0L;

    public EditTimeline(int maxEntries) {
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be >= 1, got: " + maxEntries);
        }
        this.maxEntries = maxEntries;
    }

    public int maxEntries() {
        return maxEntries;
    }

    public long currentVersion(SublevelCoord coord) {
        return coordVersions.getOrDefault(coord, 0L);
    }

    public long tickBarrierVersion() {
        return tickBarrierVersion;
    }

    public List<TimelineEntry> entriesNewestFirst() {
        List<TimelineEntry> list = new ArrayList<>(entries.size());
        entries.descendingIterator().forEachRemaining(list::add);
        return Collections.unmodifiableList(list);
    }

    public void clear() {
        entries.clear();
        coordVersions.clear();
        tickBarrierVersion = 0L;
    }

    /**
     * Records a 1-to-1 conserving spatial transform across its combined source + destination
     * footprint, stamping every coordinate with a fresh monotonic {@code versionId}.
     */
    public TimelineEntry recordTransform(
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        String summary,
        Map<SublevelCoord, BlockData> preSnapshot,
        Map<SublevelCoord, BlockData> postSnapshot,
        TimelineEntry.VisualHint visualHint
    ) {
        long postVersion = nextVersionId++;
        Map<SublevelCoord, FootprintTransition> footprint = new LinkedHashMap<>();

        // Union of all source and destination coordinates (including destination air blocks)
        for (SublevelCoord coord : preSnapshot.keySet()) {
            long preVer = currentVersion(coord);
            BlockData preBlock = preSnapshot.getOrDefault(coord, BlockData.AIR);
            BlockData postBlock = postSnapshot.getOrDefault(coord, BlockData.AIR);
            footprint.put(coord, new FootprintTransition(preVer, postVersion, preBlock, postBlock));
            coordVersions.put(coord, postVersion);
        }
        for (SublevelCoord coord : postSnapshot.keySet()) {
            if (!footprint.containsKey(coord)) {
                long preVer = currentVersion(coord);
                BlockData postBlock = postSnapshot.getOrDefault(coord, BlockData.AIR);
                footprint.put(coord, new FootprintTransition(preVer, postVersion, BlockData.AIR, postBlock));
                coordVersions.put(coord, postVersion);
            }
        }

        TimelineEntry entry = new TimelineEntry(
            nextEntryId++,
            EntryKind.TRANSFORM,
            EntryState.APPLIED,
            actorUuid,
            actorName,
            actorColor,
            timestampMs,
            summary,
            postVersion,
            footprint,
            visualHint
        );
        append(entry);
        return entry;
    }

    /**
     * Logs a manual break/place/clone/palette-swap or direct real-contraption edit. Always stamps
     * a fresh {@code versionId} on touched coordinates so earlier Survival transforms cannot dupe items.
     */
    public TimelineEntry recordManualEdit(
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        String summary,
        Collection<SublevelCoord> touchedCoords
    ) {
        long stamp = nextVersionId++;
        Map<SublevelCoord, FootprintTransition> footprint = new LinkedHashMap<>();
        for (SublevelCoord coord : touchedCoords) {
            long preVer = currentVersion(coord);
            footprint.put(coord, new FootprintTransition(preVer, stamp, BlockData.AIR, BlockData.AIR));
            coordVersions.put(coord, stamp);
        }
        TimelineEntry entry = new TimelineEntry(
            nextEntryId++,
            EntryKind.MANUAL_EDIT,
            EntryState.NON_REVERTIBLE,
            actorUuid,
            actorName,
            actorColor,
            timestampMs,
            summary,
            stamp,
            footprint,
            TimelineEntry.VisualHint.none()
        );
        append(entry);
        return entry;
    }

    /**
     * Inserts a visible Tick Barrier divider (for +1t, +10t, or Live Tick), locking all earlier
     * Survival snapshots against Undo/Redo.
     */
    public TimelineEntry recordTickBarrier(
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        String label
    ) {
        long barrierVersion = nextVersionId++;
        this.tickBarrierVersion = barrierVersion;
        TimelineEntry entry = new TimelineEntry(
            nextEntryId++,
            EntryKind.TICK_BARRIER,
            EntryState.NON_REVERTIBLE,
            actorUuid,
            actorName,
            actorColor,
            timestampMs,
            label,
            barrierVersion,
            Map.of(),
            TimelineEntry.VisualHint.none()
        );
        append(entry);
        return entry;
    }

    /**
     * Scans newest-to-oldest for the actor's most recent eligible APPLIED transform and reverts it.
     */
    public TimelineActionResult undoPersonal(
        UUID actorUuid,
        String actorName,
        ISublevelAdapter adapter
    ) {
        for (TimelineEntry entry : entriesNewestFirst()) {
            if (entry.kind() == EntryKind.TRANSFORM
                && entry.state() == EntryState.APPLIED
                && entry.actorUuid().equals(actorUuid)) {
                TimelineActionResult check = validateUndo(entry, adapter);
                if (check.success()) {
                    return executeUndo(entry, actorUuid, actorName, false, adapter);
                }
                return check;
            }
        }
        return TimelineActionResult.fail(
            TimelineActionResult.Status.NOTHING_ELIGIBLE,
            null,
            "No personal transform available to undo."
        );
    }

    /**
     * Scans newest-to-oldest for the actor's most recent eligible REVERTED transform and re-applies it.
     */
    public TimelineActionResult redoPersonal(
        UUID actorUuid,
        ISublevelAdapter adapter
    ) {
        for (TimelineEntry entry : entriesNewestFirst()) {
            if (entry.kind() == EntryKind.TRANSFORM
                && entry.state() == EntryState.REVERTED
                && entry.actorUuid().equals(actorUuid)) {
                TimelineActionResult check = validateRedo(entry, adapter);
                if (check.success()) {
                    return executeRedo(entry, false, adapter);
                }
                return check;
            }
        }
        return TimelineActionResult.fail(
            TimelineActionResult.Status.NOTHING_ELIGIBLE,
            null,
            "No personal transform available to redo."
        );
    }

    /**
     * Targeted revert of a specific timeline row (e.g., from the Timeline Tab).
     */
    public TimelineActionResult revertEntry(
        long entryId,
        UUID requesterUuid,
        String requesterName,
        boolean allowTeammateRevert,
        ISublevelAdapter adapter
    ) {
        TimelineEntry entry = findById(entryId);
        if (entry == null) {
            return TimelineActionResult.fail(TimelineActionResult.Status.ENTRY_NOT_FOUND, null, "Timeline entry not found.");
        }
        if (entry.kind() != EntryKind.TRANSFORM || entry.state() != EntryState.APPLIED) {
            return TimelineActionResult.fail(TimelineActionResult.Status.NOT_REVERTIBLE, entry, "Entry cannot be reverted.");
        }
        boolean isTeammate = !entry.actorUuid().equals(requesterUuid);
        if (isTeammate && !allowTeammateRevert) {
            return TimelineActionResult.fail(
                TimelineActionResult.Status.TEAMMATE_REVERT_DISABLED,
                entry,
                "Server config disallows reverting a teammate's edits."
            );
        }
        TimelineActionResult validation = validateUndo(entry, adapter);
        if (!validation.success()) {
            return validation;
        }
        return executeUndo(entry, requesterUuid, requesterName, isTeammate, adapter);
    }

    /**
     * Targeted redo of a specific REVERTED timeline row.
     */
    public TimelineActionResult redoEntry(
        long entryId,
        UUID requesterUuid,
        boolean allowTeammateRevert,
        ISublevelAdapter adapter
    ) {
        TimelineEntry entry = findById(entryId);
        if (entry == null) {
            return TimelineActionResult.fail(TimelineActionResult.Status.ENTRY_NOT_FOUND, null, "Timeline entry not found.");
        }
        if (entry.kind() != EntryKind.TRANSFORM || entry.state() != EntryState.REVERTED) {
            return TimelineActionResult.fail(TimelineActionResult.Status.NOT_REVERTIBLE, entry, "Entry cannot be redone.");
        }
        boolean isTeammate = !entry.actorUuid().equals(requesterUuid);
        if (isTeammate && !allowTeammateRevert) {
            return TimelineActionResult.fail(
                TimelineActionResult.Status.TEAMMATE_REVERT_DISABLED,
                entry,
                "Server config disallows redoing a teammate's edits."
            );
        }
        TimelineActionResult validation = validateRedo(entry, adapter);
        if (!validation.success()) {
            return validation;
        }
        return executeRedo(entry, isTeammate, adapter);
    }

    public boolean canRevert(TimelineEntry entry, ISublevelAdapter adapter) {
        return entry.kind() == EntryKind.TRANSFORM
            && entry.state() == EntryState.APPLIED
            && validateUndo(entry, adapter).success();
    }

    public boolean canRedo(TimelineEntry entry, ISublevelAdapter adapter) {
        return entry.kind() == EntryKind.TRANSFORM
            && entry.state() == EntryState.REVERTED
            && validateRedo(entry, adapter).success();
    }

    private TimelineActionResult validateUndo(TimelineEntry entry, ISublevelAdapter adapter) {
        if (entry.stampedVersion() <= tickBarrierVersion) {
            return TimelineActionResult.fail(
                TimelineActionResult.Status.BLOCKED_BY_TICK_BARRIER,
                entry,
                "Locked by a later Tick Barrier."
            );
        }
        for (Map.Entry<SublevelCoord, FootprintTransition> e : entry.footprint().entrySet()) {
            SublevelCoord coord = e.getKey();
            FootprintTransition tx = e.getValue();
            if (currentVersion(coord) != tx.postVersion()) {
                return TimelineActionResult.fail(
                    TimelineActionResult.Status.BLOCKED_BY_VERSION_CONFLICT,
                    entry,
                    "Blocked: a later edit touched coordinate " + coord.pos() + "."
                );
            }
            BlockData live = adapter.getBlock(coord.sublevelId(), coord.pos());
            if (!live.equals(tx.postBlock())) {
                return TimelineActionResult.fail(
                    TimelineActionResult.Status.BLOCKED_BY_STATE_OR_NBT_MISMATCH,
                    entry,
                    "Blocked: block or container NBT changed at " + coord.pos() + "."
                );
            }
        }
        return TimelineActionResult.ok(entry, false, "Valid");
    }

    private TimelineActionResult validateRedo(TimelineEntry entry, ISublevelAdapter adapter) {
        if (entry.stampedVersion() <= tickBarrierVersion) {
            return TimelineActionResult.fail(
                TimelineActionResult.Status.BLOCKED_BY_TICK_BARRIER,
                entry,
                "Locked by a later Tick Barrier."
            );
        }
        for (Map.Entry<SublevelCoord, FootprintTransition> e : entry.footprint().entrySet()) {
            SublevelCoord coord = e.getKey();
            FootprintTransition tx = e.getValue();
            if (currentVersion(coord) != tx.preVersion()) {
                return TimelineActionResult.fail(
                    TimelineActionResult.Status.BLOCKED_BY_VERSION_CONFLICT,
                    entry,
                    "Blocked: coordinate " + coord.pos() + " was modified since revert."
                );
            }
            BlockData live = adapter.getBlock(coord.sublevelId(), coord.pos());
            if (!live.equals(tx.preBlock())) {
                return TimelineActionResult.fail(
                    TimelineActionResult.Status.BLOCKED_BY_STATE_OR_NBT_MISMATCH,
                    entry,
                    "Blocked: block or container NBT changed at " + coord.pos() + "."
                );
            }
        }
        return TimelineActionResult.ok(entry, false, "Valid");
    }

    private TimelineActionResult executeUndo(
        TimelineEntry entry,
        UUID byUuid,
        String byName,
        boolean isTeammate,
        ISublevelAdapter adapter
    ) {
        Map<UUID, List<IntVec3>> touchedBySublevel = new LinkedHashMap<>();
        // Pass 1: silently clear all footprint coordinates to prevent container drops
        for (SublevelCoord coord : entry.footprint().keySet()) {
            adapter.setBlockSilent(coord.sublevelId(), coord.pos(), BlockData.AIR);
        }
        // Pass 2: restore pre-transform blocks and preVersion stamps
        for (Map.Entry<SublevelCoord, FootprintTransition> e : entry.footprint().entrySet()) {
            SublevelCoord coord = e.getKey();
            FootprintTransition tx = e.getValue();
            adapter.setBlockSilent(coord.sublevelId(), coord.pos(), tx.preBlock());
            coordVersions.put(coord, tx.preVersion());
            touchedBySublevel.computeIfAbsent(coord.sublevelId(), k -> new ArrayList<>()).add(coord.pos());
        }
        for (Map.Entry<UUID, List<IntVec3>> e : touchedBySublevel.entrySet()) {
            adapter.triggerPostTransformSync(e.getKey(), e.getValue());
        }
        entry.markReverted(byUuid, byName);
        return TimelineActionResult.ok(entry, isTeammate, "Reverted: " + entry.summary());
    }

    private TimelineActionResult executeRedo(
        TimelineEntry entry,
        boolean isTeammate,
        ISublevelAdapter adapter
    ) {
        Map<UUID, List<IntVec3>> touchedBySublevel = new LinkedHashMap<>();
        // Pass 1: silently clear
        for (SublevelCoord coord : entry.footprint().keySet()) {
            adapter.setBlockSilent(coord.sublevelId(), coord.pos(), BlockData.AIR);
        }
        // Pass 2: restore post-transform blocks and postVersion stamps
        for (Map.Entry<SublevelCoord, FootprintTransition> e : entry.footprint().entrySet()) {
            SublevelCoord coord = e.getKey();
            FootprintTransition tx = e.getValue();
            adapter.setBlockSilent(coord.sublevelId(), coord.pos(), tx.postBlock());
            coordVersions.put(coord, tx.postVersion());
            touchedBySublevel.computeIfAbsent(coord.sublevelId(), k -> new ArrayList<>()).add(coord.pos());
        }
        for (Map.Entry<UUID, List<IntVec3>> e : touchedBySublevel.entrySet()) {
            adapter.triggerPostTransformSync(e.getKey(), e.getValue());
        }
        entry.markApplied();
        return TimelineActionResult.ok(entry, isTeammate, "Redone: " + entry.summary());
    }

    private TimelineEntry findById(long entryId) {
        for (TimelineEntry entry : entries) {
            if (entry.entryId() == entryId) {
                return entry;
            }
        }
        return null;
    }

    private void append(TimelineEntry entry) {
        while (entries.size() >= maxEntries) {
            entries.removeFirst();
        }
        entries.addLast(entry);
    }
}
