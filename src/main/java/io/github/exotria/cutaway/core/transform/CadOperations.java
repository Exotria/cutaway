package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.room.PlayerRoomState;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Survival-safe CAD operations: Clone, Mirror-Clone, Palette Swap, and Live Symmetry Plane
 * (Design Doc Section 7C / Milestone 3).
 */
public final class CadOperations {

    public record CadResult(
        boolean success,
        String message,
        Set<IntVec3> affectedCoords,
        Map<String, Integer> missingMaterials
    ) {
        public static CadResult ok(String message, Set<IntVec3> affected) {
            return new CadResult(true, message, affected, Map.of());
        }

        public static CadResult fail(String message, Set<IntVec3> blocked, Map<String, Integer> missing) {
            return new CadResult(false, message, blocked, missing);
        }
    }

    public record SymmetryPlacement(IntVec3 mirroredPos, BlockData mirroredBlock) {}

    private CadOperations() {}

    /**
     * Clones (or mirror-clones when {@code mirrorAxis != null}) all non-air blocks in
     * {@code selection} to destination positions translated by {@code offset}.
     * Enforces strict collision blocking and exact Survival inventory consumption.
     */
    public static CadResult executeClone(
        UUID sublevelId,
        Set<IntVec3> selection,
        IntVec3 offset,
        Axis3D mirrorAxis,
        Integer mirrorPlaneCoord,
        MaterialInventory inventory,
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        ISublevelAdapter adapter,
        EditTimeline timeline
    ) {
        if (selection == null || selection.isEmpty()) {
            return CadResult.fail("No blocks selected to clone.", Set.of(), Map.of());
        }

        Map<IntVec3, BlockData> destinations = new LinkedHashMap<>();
        Set<IntVec3> collisions = new LinkedHashSet<>();
        Map<String, Integer> requiredCounts = new LinkedHashMap<>();

        for (IntVec3 src : selection) {
            BlockData data = adapter.getBlock(sublevelId, src);
            if (data.air()) continue;
            if (data.unmovable()) {
                return CadResult.fail("Cannot clone unmovable blocks.", Set.of(src), Map.of());
            }
            IntVec3 dst = src;
            BlockData cloned = data;
            if (mirrorAxis != null && mirrorPlaneCoord != null) {
                dst = dst.mirrorAcross(mirrorAxis, mirrorPlaneCoord);
                cloned = PropertyRemapper.mirror(cloned, mirrorAxis);
            }
            dst = dst.add(offset);

            if (!adapter.getBlock(sublevelId, dst).air()) {
                collisions.add(dst);
            }
            // Strip container NBT on clone so chests/vaults cannot duplicate stored items!
            if (cloned.container()) {
                cloned = cloned.withNbt("");
            }
            destinations.put(dst, cloned);
            requiredCounts.merge(cloned.blockId(), 1, Integer::sum);
        }

        if (destinations.isEmpty()) {
            return CadResult.fail("Selection contains only air.", Set.of(), Map.of());
        }
        if (!collisions.isEmpty()) {
            return CadResult.fail("Clone blocked: destination overlaps existing blocks.", collisions, Map.of());
        }

        // Verify exact Survival materials before mutating a single block
        Map<String, Integer> missing = checkMissingMaterials(requiredCounts, inventory);
        if (!missing.isEmpty()) {
            return CadResult.fail("Missing Survival materials for clone.", Set.of(), missing);
        }
        for (Map.Entry<String, Integer> req : requiredCounts.entrySet()) {
            inventory.consume(req.getKey(), req.getValue());
        }

        List<SublevelCoord> touched = new ArrayList<>(destinations.size());
        for (Map.Entry<IntVec3, BlockData> e : destinations.entrySet()) {
            adapter.setBlockSilent(sublevelId, e.getKey(), e.getValue());
            touched.add(new SublevelCoord(sublevelId, e.getKey()));
        }
        adapter.triggerPostTransformSync(sublevelId, destinations.keySet());

        String label = (mirrorAxis != null ? "Mirror-Cloned " : "Cloned ") + destinations.size() + " block(s)";
        timeline.recordManualEdit(actorUuid, actorName, actorColor, timestampMs, label, touched);
        return CadResult.ok(label, destinations.keySet());
    }

    /**
     * 1-to-1 atomic Palette Swap inside {@code selection}: replaces every block matching
     * {@code sourceBlockId} with {@code targetBlockId}, preserving directional properties
     * ({@code facing}, {@code axis}, {@code half}, {@code type}) and enforcing Survival item exchange.
     */
    public static CadResult executePaletteSwap(
        UUID sublevelId,
        Set<IntVec3> selection,
        String sourceBlockId,
        String targetBlockId,
        MaterialInventory inventory,
        UUID actorUuid,
        String actorName,
        int actorColor,
        long timestampMs,
        ISublevelAdapter adapter,
        EditTimeline timeline
    ) {
        if (sourceBlockId.equals(targetBlockId)) {
            return CadResult.fail("Source and target block types are identical.", Set.of(), Map.of());
        }
        Map<IntVec3, BlockData> matches = new LinkedHashMap<>();
        for (IntVec3 pos : selection) {
            BlockData data = adapter.getBlock(sublevelId, pos);
            if (!data.air() && !data.unmovable() && sourceBlockId.equals(data.blockId())) {
                matches.put(pos, data);
            }
        }
        if (matches.isEmpty()) {
            return CadResult.fail("No matching blocks of type " + sourceBlockId + " in selection.", Set.of(), Map.of());
        }

        int count = matches.size();
        Map<String, Integer> missing = checkMissingMaterials(Map.of(targetBlockId, count), inventory);
        if (!missing.isEmpty()) {
            return CadResult.fail("Missing " + missing.get(targetBlockId) + "x " + targetBlockId + " for Palette Swap.", Set.of(), missing);
        }

        inventory.consume(targetBlockId, count);
        List<SublevelCoord> touched = new ArrayList<>(count);
        for (Map.Entry<IntVec3, BlockData> e : matches.entrySet()) {
            BlockData old = e.getValue();
            BlockData replacement = new BlockData(
                targetBlockId, old.properties(), old.nbtPayload(),
                false, false, old.container(), old.tiltable(), old.canSurvive()
            );
            adapter.setBlockSilent(sublevelId, e.getKey(), replacement);
            touched.add(new SublevelCoord(sublevelId, e.getKey()));
        }
        inventory.giveOrDrop(sourceBlockId, count);
        adapter.triggerPostTransformSync(sublevelId, matches.keySet());

        String label = "Palette Swap (" + count + "x " + sourceBlockId + " -> " + targetBlockId + ")";
        timeline.recordManualEdit(actorUuid, actorName, actorColor, timestampMs, label, touched);
        return CadResult.ok(label, matches.keySet());
    }

    /**
     * Computes the mirrored placement coordinate & block properties for a player's Live Symmetry Plane.
     */
    public static SymmetryPlacement computeSymmetryMirror(
        IntVec3 placedPos,
        BlockData placedBlock,
        PlayerRoomState.SymmetryPlane plane
    ) {
        IntVec3 mirroredPos = placedPos.mirrorAcross(plane.axis(), plane.coord());
        BlockData mirroredBlock = PropertyRemapper.mirror(placedBlock, plane.axis());
        return new SymmetryPlacement(mirroredPos, mirroredBlock);
    }

    private static Map<String, Integer> checkMissingMaterials(Map<String, Integer> required, MaterialInventory inventory) {
        if (inventory.isCreative()) {
            return Map.of();
        }
        Map<String, Integer> missing = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : required.entrySet()) {
            int have = inventory.countAvailable(e.getKey());
            if (have < e.getValue()) {
                missing.put(e.getKey(), e.getValue() - have);
            }
        }
        return missing;
    }
}
