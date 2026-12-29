package io.github.exotria.cutaway.core.timeline;

import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Single row in a room's unified {@link EditTimeline} ring buffer.
 */
public final class TimelineEntry {

    /**
     * Lightweight visual cue metadata for Timeline Tab hover arrows (push/pull arrow or rotation arc).
     */
    public record VisualHint(
        String opType,
        IntVec3 translationDelta,
        Axis3D rotationAxis,
        IntVec3 pivot,
        int quarterTurns
    ) {
        public static VisualHint none() {
            return new VisualHint("NONE", IntVec3.ZERO, null, null, 0);
        }

        public static VisualHint translate(IntVec3 delta) {
            return new VisualHint("TRANSLATE", delta, null, null, 0);
        }

        public static VisualHint rotate(Axis3D axis, IntVec3 pivot, int quarterTurns) {
            return new VisualHint("ROTATE", IntVec3.ZERO, axis, pivot, quarterTurns);
        }

        public static VisualHint mirror(Axis3D axis, IntVec3 pivot) {
            return new VisualHint("MIRROR", IntVec3.ZERO, axis, pivot, 0);
        }
    }

    private final long entryId;
    private final EntryKind kind;
    private final UUID actorUuid;
    private final String actorName;
    private final int actorColor;
    private final long timestampMs;
    private final String summary;
    private final long stampedVersion;
    private final Map<SublevelCoord, FootprintTransition> footprint;
    private final VisualHint visualHint;

    private EntryState state;
    private UUID lastRevertedByUuid;
    private String lastRevertedByName;

    public TimelineEntry(
        long entryId,
        EntryKind kind,
        EntryState initialState,
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        String summary,
        long stampedVersion,
        Map<SublevelCoord, FootprintTransition> footprint,
        VisualHint visualHint
    ) {
        this.entryId = entryId;
        this.kind = kind;
        this.state = initialState;
        this.actorUuid = actorUuid;
        this.actorName = actorName;
        this.actorColor = actorColor;
        this.timestampMs = timestampMs;
        this.summary = summary;
        this.stampedVersion = stampedVersion;
        this.footprint = Collections.unmodifiableMap(new LinkedHashMap<>(footprint));
        this.visualHint = visualHint == null ? VisualHint.none() : visualHint;
    }

    public long entryId() { return entryId; }
    public EntryKind kind() { return kind; }
    public EntryState state() { return state; }
    public UUID actorUuid() { return actorUuid; }
    public String actorName() { return actorName; }
    public int actorColor() { return actorColor; }
    public long timestampMs() { return timestampMs; }
    public String summary() { return summary; }
    public long stampedVersion() { return stampedVersion; }
    public Map<SublevelCoord, FootprintTransition> footprint() { return footprint; }
    public VisualHint visualHint() { return visualHint; }
    public UUID lastRevertedByUuid() { return lastRevertedByUuid; }
    public String lastRevertedByName() { return lastRevertedByName; }

    void markReverted(UUID byUuid, String byName) {
        this.state = EntryState.REVERTED;
        this.lastRevertedByUuid = byUuid;
        this.lastRevertedByName = byName;
    }

    void markApplied() {
        this.state = EntryState.APPLIED;
    }
}
