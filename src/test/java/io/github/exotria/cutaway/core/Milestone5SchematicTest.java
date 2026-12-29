package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.diagnostics.SchematicDiffEngine;
import io.github.exotria.cutaway.core.math.IntVec3;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class Milestone5SchematicTest {

    @Test
    void schematicDiffIdentifiesMatchedMissingMismatchedExtraAndRemainingBom() {
        Map<IntVec3, String> template = new HashMap<>();
        template.put(new IntVec3(0, 0, 0), "minecraft:spruce_planks");
        template.put(new IntVec3(1, 0, 0), "minecraft:spruce_planks");
        template.put(new IntVec3(2, 0, 0), "create:shaft");
        template.put(new IntVec3(0, 1, 0), "minecraft:glass");
        template.put(new IntVec3(1, 1, 0), "minecraft:air"); // ignored

        IntVec3 anchor = new IntVec3(10, 64, -5);
        Map<IntVec3, BlockData> live = new HashMap<>();
        live.put(new IntVec3(10, 64, -5), BlockData.solid("minecraft:spruce_planks")); // matched
        live.put(new IntVec3(11, 64, -5), BlockData.solid("minecraft:oak_planks"));    // mismatched!
        // (12, 64, -5) create:shaft -> missing!
        // (10, 65, -5) minecraft:glass -> missing!
        live.put(new IntVec3(15, 64, -5), BlockData.solid("minecraft:dirt"));          // extra!

        SchematicDiffEngine.DiffResult res = SchematicDiffEngine.diff(template, anchor, live);

        assertEquals(Set.of(new IntVec3(10, 64, -5)), res.matchedCoords());
        assertEquals(Set.of(new IntVec3(11, 64, -5)), res.mismatchedCoords());
        assertEquals(Set.of(new IntVec3(12, 64, -5), new IntVec3(10, 65, -5)), res.missingCoords());
        assertEquals(Set.of(new IntVec3(15, 64, -5)), res.extraCoords());
        assertEquals(25.0f, res.completionPercent(), 0.01f);
        assertEquals(3, res.remainingBom().size());
    }

    @Test
    void schematicDiffReports100PercentWhenFullyBuilt() {
        Map<IntVec3, String> template = Map.of(
            new IntVec3(0, 0, 0), "create:brass_casing",
            new IntVec3(0, 1, 0), "create:cogwheel"
        );
        Map<IntVec3, BlockData> live = Map.of(
            new IntVec3(0, 0, 0), BlockData.solid("create:brass_casing"),
            new IntVec3(0, 1, 0), BlockData.solid("create:cogwheel")
        );

        SchematicDiffEngine.DiffResult res = SchematicDiffEngine.diff(template, IntVec3.ZERO, live);
        assertEquals(100.0f, res.completionPercent(), 0.01f);
        assertTrue(res.missingCoords().isEmpty());
        assertTrue(res.mismatchedCoords().isEmpty());
        assertTrue(res.remainingBom().isEmpty());
    }
}
