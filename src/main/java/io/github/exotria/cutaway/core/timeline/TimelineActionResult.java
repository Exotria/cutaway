package io.github.exotria.cutaway.core.timeline;

/**
 * Outcome of an Undo, Redo, or Targeted Revert operation on {@link EditTimeline}.
 */
public record TimelineActionResult(
    boolean success,
    Status status,
    TimelineEntry entry,
    String message,
    boolean teammateAction
) {
    public enum Status {
        OK,
        NOTHING_ELIGIBLE,
        ENTRY_NOT_FOUND,
        NOT_REVERTIBLE,
        TEAMMATE_REVERT_DISABLED,
        BLOCKED_BY_TICK_BARRIER,
        BLOCKED_BY_VERSION_CONFLICT,
        BLOCKED_BY_STATE_OR_NBT_MISMATCH
    }

    public static TimelineActionResult ok(TimelineEntry entry, boolean teammateAction, String message) {
        return new TimelineActionResult(true, Status.OK, entry, message, teammateAction);
    }

    public static TimelineActionResult fail(Status status, TimelineEntry entry, String message) {
        return new TimelineActionResult(false, status, entry, message, false);
    }
}
