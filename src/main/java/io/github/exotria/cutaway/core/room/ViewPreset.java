package io.github.exotria.cutaway.core.room;

import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.Seam;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Lightweight, crash-safe persisted view preset saved in world SavedData (never carries live
 * frozen physics locks blindly across a crash). Supports manual "Resume Exploded View".
 */
public record ViewPreset(
    UUID rootTargetId,
    IntVec3 baseStride,
    List<Seam> xSeams,
    List<Seam> ySeams,
    List<Seam> zSeams,
    SublevelPose lastProxyPose,
    Set<OverlayFlag> overlays,
    boolean dirtyRestart
) {
    public ViewPreset {
        xSeams = xSeams == null ? List.of() : List.copyOf(xSeams);
        ySeams = ySeams == null ? List.of() : List.copyOf(ySeams);
        zSeams = zSeams == null ? List.of() : List.copyOf(zSeams);
        overlays = overlays == null || overlays.isEmpty()
            ? EnumSet.noneOf(OverlayFlag.class)
            : EnumSet.copyOf(overlays);
    }
}
