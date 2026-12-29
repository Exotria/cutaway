package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.diagnostics.AutoGluePlanner;
import io.github.exotria.cutaway.core.diagnostics.DryRunSimulator;
import io.github.exotria.cutaway.core.diagnostics.OrphanAndGlueAnalyzer;
import io.github.exotria.cutaway.core.diagnostics.TelemetryCalculator;
import io.github.exotria.cutaway.core.math.IntVec3;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class Milestone4DiagnosticsTest {

    @Test
    void autoGlueGluesFloatingLShapedContraptionIntoMinimalUnifiedBoxes() {
        // L-shaped floating ship frame in mid-air (y = 80..81), disconnected from ground
        Set<IntVec3> ship = new HashSet<>();
        for (int x = 0; x < 4; x++) {
            ship.add(new IntVec3(x, 80, 0));
        }
        for (int z = 1; z < 4; z++) {
            ship.add(new IntVec3(0, 80, z));
        }
        ship.add(new IntVec3(0, 81, 0)); // mast stub

        AutoGluePlanner.BlockProbe probe = new AutoGluePlanner.BlockProbe() {
            @Override
            public boolean isAirOrReplaceable(IntVec3 pos) {
                return !ship.contains(pos);
            }

            @Override
            public boolean isGroundOrBlocker(IntVec3 pos) {
                return pos.y() <= 64;
            }
        };

        AutoGluePlanner.PlanResult result = AutoGluePlanner.plan(new IntVec3(0, 80, 0), 2048, 48, probe, List.of());
        assertTrue(result.success());
        assertEquals(ship.size(), result.structureBlocks().size());
        assertTrue(result.glueBoxes().size() < ship.size(), "Should merge into minimal boxes rather than 1 per block");
        assertEquals(1, result.survivalHoneyCost());

        // Feeding AutoGluePlanner's boxes into OrphanAndGlueAnalyzer MUST yield ZERO orphans!
        OrphanAndGlueAnalyzer.AnalysisResult analysis = OrphanAndGlueAnalyzer.analyze(ship, result.glueBoxes());
        assertEquals(1, analysis.componentCount());
        assertTrue(analysis.orphanBlocks().isEmpty(), "Every block in the floating ship must be glued together!");
    }

    @Test
    void autoGlueAbortsAndPinpointsGroundContactWhenConnectedToTerrain() {
        Set<IntVec3> ship = new HashSet<>();
        ship.add(new IntVec3(0, 66, 0));
        ship.add(new IntVec3(0, 65, 0)); // stray scaffold touching grass at y=64!

        AutoGluePlanner.BlockProbe probe = new AutoGluePlanner.BlockProbe() {
            @Override
            public boolean isAirOrReplaceable(IntVec3 pos) {
                return !ship.contains(pos) && pos.y() > 64;
            }

            @Override
            public boolean isGroundOrBlocker(IntVec3 pos) {
                return pos.y() <= 64;
            }
        };

        AutoGluePlanner.PlanResult result = AutoGluePlanner.plan(new IntVec3(0, 66, 0), 2048, 48, probe, List.of());
        assertFalse(result.success());
        assertEquals(AutoGluePlanner.Status.GROUNDED, result.status());
        assertTrue(result.groundContactCoords().contains(new IntVec3(0, 64, 0)));
    }

    @Test
    void autoGlueRespectsMaxBlocksAndSpanSafetyCaps() {
        // Line of 30 floating blocks
        Set<IntVec3> huge = new HashSet<>();
        for (int x = 0; x < 30; x++) {
            huge.add(new IntVec3(x, 100, 0));
        }
        AutoGluePlanner.BlockProbe probe = new AutoGluePlanner.BlockProbe() {
            @Override
            public boolean isAirOrReplaceable(IntVec3 pos) { return !huge.contains(pos); }
            @Override
            public boolean isGroundOrBlocker(IntVec3 pos) { return false; }
        };

        AutoGluePlanner.PlanResult tooMany = AutoGluePlanner.plan(new IntVec3(0, 100, 0), 10, 48, probe, List.of());
        assertEquals(AutoGluePlanner.Status.TOO_LARGE, tooMany.status());

        AutoGluePlanner.PlanResult tooWide = AutoGluePlanner.plan(new IntVec3(0, 100, 0), 100, 16, probe, List.of());
        assertEquals(AutoGluePlanner.Status.SPAN_TOO_WIDE, tooWide.status());
    }

    @Test
    void orphanAnalyzerFlagsUngluedBlocksAndTelemetryComputesCoMAndBom() {
        Map<IntVec3, BlockData> blocks = new HashMap<>();
        blocks.put(new IntVec3(0, 0, 0), BlockData.solid("minecraft:iron_block"));      // mass 2.5
        blocks.put(new IntVec3(2, 0, 0), BlockData.solid("minecraft:iron_block"));      // mass 2.5
        blocks.put(new IntVec3(1, 0, 0), BlockData.solid("create:white_sail"));         // mass 0.35, lift 2.5
        blocks.put(new IntVec3(5, 0, 0), BlockData.solid("minecraft:oak_planks"));      // orphan!

        // Glue covers (0,0,0)..(2,0,0) only -> (5,0,0) is orphaned
        OrphanAndGlueAnalyzer.AnalysisResult orphanRes = OrphanAndGlueAnalyzer.analyze(
            blocks.keySet(),
            List.of(new io.github.exotria.cutaway.core.math.IntBounds(new IntVec3(0, 0, 0), new IntVec3(2, 0, 0)))
        );
        assertEquals(Set.of(new IntVec3(5, 0, 0)), orphanRes.orphanBlocks());

        TelemetryCalculator.TelemetryReport report = TelemetryCalculator.compute(blocks, Set.of());
        assertEquals(4, report.blockCount());
        assertTrue(report.totalMass() > 5.0);
        assertEquals(2.5, report.estimatedLift(), 0.001);
        assertEquals("minecraft:iron_block", report.selectionBom().get(0).blockId());
        assertEquals(2, report.selectionBom().get(0).count());
    }

    @Test
    void dryRunEnforcesCapPredictsRedstoneAndSkipsUnknownModdedBes() {
        Map<IntVec3, BlockData> snap = new HashMap<>();
        snap.put(new IntVec3(0, 0, 0), BlockData.solid("minecraft:redstone_block"));
        snap.put(new IntVec3(1, 0, 0), BlockData.withProps("minecraft:redstone_lamp", Map.of("lit", "false")));
        snap.put(new IntVec3(2, 0, 0), BlockData.nonTiltable("minecraft:torch", Map.of(), false));
        snap.put(new IntVec3(3, 0, 0), BlockData.container("ae2:me_drive", "{Cells:[]}"));

        // Exceeding separate dryRunVolumeCap aborts cleanly
        DryRunSimulator.DryRunResult capped = DryRunSimulator.simulateOneTick(snap, 2, b -> true, BlockData::container);
        assertEquals(DryRunSimulator.Status.EXCEEDS_DRY_RUN_CAP, capped.status());

        // Strict allowlist runs vanilla redstone, flags pop-off, and skips AE2 ME Drive into skippedUnknownBes!
        DryRunSimulator.DryRunResult run = DryRunSimulator.simulateOneTick(
            snap, 100,
            b -> b.blockId().startsWith("minecraft:"),
            BlockData::container
        );
        assertEquals(DryRunSimulator.Status.OK, run.status());
        assertEquals(Set.of(new IntVec3(2, 0, 0)), run.predictedPopOffs());
        assertEquals(Set.of(new IntVec3(1, 0, 0)), run.predictedStateChanges());
        assertEquals(Set.of(new IntVec3(3, 0, 0)), run.skippedUnknownBes());
    }
}
