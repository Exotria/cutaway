package io.github.exotria.cutaway.core.room;

import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.UUID;

/**
 * Attachment constraint anchor linking a parent sub-level block to a nested child sub-level block
 * (e.g., ropes, turrets, hinges, bearings, gondolas — Design Doc Section 8 / Milestone 4).
 */
public record ConstraintAnchor(
    UUID parentSublevelId,
    IntVec3 parentLocalPos,
    UUID childSublevelId,
    IntVec3 childLocalPos,
    AnchorKind kind
) {
    public enum AnchorKind {
        ROPE,
        HINGE,
        BEARING
    }
}
