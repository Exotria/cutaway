package io.github.exotria.cutaway.core.diagnostics;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Tier 2 Separately Capped, Strictly Allowlisted 1-Tick Dry-Run Predictor
 * (Design Doc Section 8 / Milestone 4).
 * Evaluates only allowlisted vanilla redstone &amp; Create mechanical blocks in an isolated copy;
 * unknown modded BlockEntities are safely skipped and tagged for a grey "Skipped in Dry-Run" outline.
 */
public final class DryRunSimulator {

    public enum Status {
        OK,
        EXCEEDS_DRY_RUN_CAP
    }

    public record DryRunResult(
        Status status,
        String message,
        Set<IntVec3> predictedPopOffs,
        Set<IntVec3> predictedStateChanges,
        Set<IntVec3> skippedUnknownBes
    ) {}

    private DryRunSimulator() {}

    public static DryRunResult simulateOneTick(
        Map<IntVec3, BlockData> snapshot,
        int dryRunVolumeCap,
        Predicate<BlockData> isAllowlisted,
        Predicate<BlockData> hasBlockEntity
    ) {
        if (snapshot.size() > dryRunVolumeCap) {
            return new DryRunResult(
                Status.EXCEEDS_DRY_RUN_CAP,
                "Dry-Run aborted: " + snapshot.size() + " blocks exceeds Dry-Run cap (" + dryRunVolumeCap + ").",
                Set.of(), Set.of(), Set.of()
            );
        }

        Set<IntVec3> popOffs = new LinkedHashSet<>();
        Set<IntVec3> changes = new LinkedHashSet<>();
        Set<IntVec3> skipped = new LinkedHashSet<>();

        for (Map.Entry<IntVec3, BlockData> e : snapshot.entrySet()) {
            IntVec3 pos = e.getKey();
            BlockData block = e.getValue();
            if (block.air()) continue;

            if (!block.canSurvive()) {
                popOffs.add(pos);
            }

            if (!isAllowlisted.test(block)) {
                if (hasBlockEntity.test(block)) {
                    skipped.add(pos);
                }
                continue;
            }

            // Isolated 1-tick redstone propagation check for allowlisted blocks
            if (isRedstoneReceiver(block)) {
                boolean hasAdjacentPower = false;
                for (Direction3D dir : Direction3D.values()) {
                    BlockData neighbor = snapshot.get(pos.relative(dir));
                    if (neighbor != null && isRedstoneEmitter(neighbor)) {
                        hasAdjacentPower = true;
                        break;
                    }
                }
                boolean currentlyLit = "true".equals(block.property("lit"))
                    || "true".equals(block.property("powered"))
                    || "true".equals(block.property("extended"));
                if (hasAdjacentPower != currentlyLit) {
                    changes.add(pos);
                }
            }
        }

        return new DryRunResult(
            Status.OK,
            "Dry-Run 1t: " + popOffs.size() + " pop-off(s), " + changes.size() + " change(s), "
                + skipped.size() + " skipped BE(s).",
            Collections.unmodifiableSet(popOffs),
            Collections.unmodifiableSet(changes),
            Collections.unmodifiableSet(skipped)
        );
    }

    private static boolean isRedstoneEmitter(BlockData b) {
        String id = b.blockId();
        if ("minecraft:redstone_block".equals(id)) return true;
        if ("minecraft:redstone_torch".equals(id) || "minecraft:redstone_wall_torch".equals(id)) {
            return !"false".equals(b.property("lit"));
        }
        if ("minecraft:lever".equals(id)) {
            return "true".equals(b.property("powered"));
        }
        return false;
    }

    private static boolean isRedstoneReceiver(BlockData b) {
        String id = b.blockId();
        return "minecraft:redstone_lamp".equals(id)
            || "minecraft:piston".equals(id)
            || "minecraft:sticky_piston".equals(id)
            || "minecraft:repeater".equals(id)
            || "minecraft:redstone_wire".equals(id);
    }
}
