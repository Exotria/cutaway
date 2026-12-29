package io.github.exotria.cutaway.core.diagnostics;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compares a loaded Create {@code .nbt} schematic template against a contraption's live blocks,
 * powering the Milestone 5 Schematic Ghost Overlay (Design Doc Section 2B &amp; Section 10).
 */
public final class SchematicDiffEngine {

    public record DiffResult(
        Set<IntVec3> matchedCoords,
        Set<IntVec3> missingCoords,
        Set<IntVec3> mismatchedCoords,
        Set<IntVec3> extraCoords,
        float completionPercent,
        List<TelemetryCalculator.BomEntry> remainingBom
    ) {}

    private SchematicDiffEngine() {}

    /**
     * Evaluates {@code schematicBlocks} (anchored at {@code anchorOrigin}) against {@code liveBlocks}.
     */
    public static DiffResult diff(
        Map<IntVec3, String> schematicBlockIds,
        IntVec3 anchorOrigin,
        Map<IntVec3, BlockData> liveBlocks
    ) {
        Set<IntVec3> matched = new LinkedHashSet<>();
        Set<IntVec3> missing = new LinkedHashSet<>();
        Set<IntVec3> mismatched = new LinkedHashSet<>();
        Set<IntVec3> extra = new LinkedHashSet<>();
        Map<String, Integer> remainingCounts = new HashMap<>();
        Set<IntVec3> expectedWorldCoords = new LinkedHashSet<>();

        int totalExpected = 0;
        for (Map.Entry<IntVec3, String> e : schematicBlockIds.entrySet()) {
            String expectedId = e.getValue();
            if (expectedId == null || "minecraft:air".equals(expectedId) || "minecraft:cave_air".equals(expectedId) || "minecraft:void_air".equals(expectedId)) {
                continue;
            }
            totalExpected++;
            IntVec3 worldCoord = e.getKey().add(anchorOrigin);
            expectedWorldCoords.add(worldCoord);

            BlockData live = liveBlocks.get(worldCoord);
            if (live == null || live.air()) {
                missing.add(worldCoord);
                remainingCounts.merge(expectedId, 1, Integer::sum);
            } else if (expectedId.equals(live.blockId())) {
                matched.add(worldCoord);
            } else {
                mismatched.add(worldCoord);
                remainingCounts.merge(expectedId, 1, Integer::sum);
            }
        }

        for (Map.Entry<IntVec3, BlockData> e : liveBlocks.entrySet()) {
            if (!e.getValue().air() && !expectedWorldCoords.contains(e.getKey())) {
                extra.add(e.getKey());
            }
        }

        float pct = totalExpected == 0 ? 100.0f : (matched.size() * 100.0f) / totalExpected;
        List<TelemetryCalculator.BomEntry> bom = new ArrayList<>(remainingCounts.size());
        for (Map.Entry<String, Integer> e : remainingCounts.entrySet()) {
            bom.add(new TelemetryCalculator.BomEntry(e.getKey(), e.getValue()));
        }
        bom.sort(Comparator.comparingInt(TelemetryCalculator.BomEntry::count).reversed()
            .thenComparing(TelemetryCalculator.BomEntry::blockId));

        return new DiffResult(
            Collections.unmodifiableSet(matched),
            Collections.unmodifiableSet(missing),
            Collections.unmodifiableSet(mismatched),
            Collections.unmodifiableSet(extra),
            pct,
            Collections.unmodifiableList(bom)
        );
    }
}
