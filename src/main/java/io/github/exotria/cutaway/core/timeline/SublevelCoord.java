package io.github.exotria.cutaway.core.timeline;

import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.UUID;

/**
 * Uniquely identifies a real local block coordinate inside a specific sub-level.
 */
public record SublevelCoord(UUID sublevelId, IntVec3 pos) {}
