package io.github.exotria.cutaway.core.diagnostics;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-logic Aeronautics telemetry calculator computing weighted Center of Mass (CoM),
 * Mass vs. Buoyancy/Lift readout, and Selection Bill of Materials (Design Doc Section 4 & M4).
 */
public final class TelemetryCalculator {

    public record Vec3d(double x, double y, double z) {}

    public record BomEntry(String blockId, int count) {}

    public record TelemetryReport(
        Vec3d centerOfMass,
        double totalMass,
        double estimatedLift,
        int blockCount,
        List<BomEntry> selectionBom
    ) {}

    private TelemetryCalculator() {}

    public static TelemetryReport compute(
        Map<IntVec3, BlockData> contraptionBlocks,
        Set<IntVec3> selectedPositions
    ) {
        double totalMass = 0.0;
        double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
        double lift = 0.0;
        int count = 0;

        for (Map.Entry<IntVec3, BlockData> e : contraptionBlocks.entrySet()) {
            BlockData data = e.getValue();
            if (data.air()) continue;
            double m = estimateMass(data.blockId());
            IntVec3 p = e.getKey();
            totalMass += m;
            sumX += (p.x() + 0.5) * m;
            sumY += (p.y() + 0.5) * m;
            sumZ += (p.z() + 0.5) * m;
            lift += estimateLift(data.blockId());
            count++;
        }

        Vec3d com = totalMass > 1e-6
            ? new Vec3d(sumX / totalMass, sumY / totalMass, sumZ / totalMass)
            : new Vec3d(0, 0, 0);

        List<BomEntry> bom = computeBom(contraptionBlocks, selectedPositions);
        return new TelemetryReport(com, totalMass, lift, count, bom);
    }

    public static List<BomEntry> computeBom(Map<IntVec3, BlockData> allBlocks, Set<IntVec3> scope) {
        Map<String, Integer> counts = new HashMap<>();
        Iterable<IntVec3> keys = (scope == null || scope.isEmpty()) ? allBlocks.keySet() : scope;
        for (IntVec3 pos : keys) {
            BlockData b = allBlocks.get(pos);
            if (b != null && !b.air()) {
                counts.merge(b.blockId(), 1, Integer::sum);
            }
        }
        List<BomEntry> list = new ArrayList<>(counts.size());
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            list.add(new BomEntry(e.getKey(), e.getValue()));
        }
        list.sort(Comparator.comparingInt(BomEntry::count).reversed().thenComparing(BomEntry::blockId));
        return list;
    }

    public static double estimateMass(String blockId) {
        String id = blockId.toLowerCase(Locale.ROOT);
        if (id.contains("netherite") || id.contains("obsidian") || id.contains("anvil")) return 4.0;
        if (id.contains("iron") || id.contains("brass") || id.contains("gold") || id.contains("copper") || id.contains("steel")) return 2.5;
        if (id.contains("stone") || id.contains("deepslate") || id.contains("brick") || id.contains("concrete")) return 1.8;
        if (id.contains("wool") || id.contains("sail") || id.contains("balloon") || id.contains("leaves") || id.contains("glass")) return 0.35;
        if (id.contains("plank") || id.contains("wood") || id.contains("log") || id.contains("casing")) return 0.85;
        return 1.0;
    }

    public static double estimateLift(String blockId) {
        String id = blockId.toLowerCase(Locale.ROOT);
        if (id.contains("balloon") || id.contains("levitator") || id.contains("buoy")) return 6.0;
        if (id.contains("propeller") || id.contains("thruster")) return 8.0;
        if (id.contains("sail") || id.contains("airfoil") || id.contains("wing")) return 2.5;
        return 0.0;
    }
}
