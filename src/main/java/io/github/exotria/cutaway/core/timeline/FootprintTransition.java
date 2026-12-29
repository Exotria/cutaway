package io.github.exotria.cutaway.core.timeline;

import io.github.exotria.cutaway.core.adapter.BlockData;

/**
 * Captures the exact before/after block state and versionId for one coordinate in a transform's
 * combined source + destination footprint (including destination air blocks).
 */
public record FootprintTransition(
    long preVersion,
    long postVersion,
    BlockData preBlock,
    BlockData postBlock
) {}
