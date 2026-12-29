package io.github.exotria.cutaway.core.diagnostics;

import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Recursive Floating Auto-Glue ("honey glue") planner.
 * <ol>
 *   <li>Flood-fills 6-connected blocks from a seed block up to {@code maxBlocks} and {@code maxSpan}.</li>
 *   <li>Verifies the contraption is truly floating and disconnected from terrain/ground/unmovable blocks;
 *       if grounded, aborts and returns the exact grounding contact coordinates so they highlight in red.</li>
 *   <li>Decomposes the floating block set into a minimal set of solid 3D glue boxes plus minimal
 *       2-block adjacency bridges so Create's {@code SuperGlueEntity} graph unifies the entire
 *       contraption without gluing across empty internal cavities.</li>
 * </ol>
 */
public final class AutoGluePlanner {

    public interface BlockProbe {
        boolean isAirOrReplaceable(IntVec3 pos);
        boolean isGroundOrBlocker(IntVec3 pos);
    }

    public enum Status {
        OK,
        SEED_EMPTY,
        TRIVIAL_SINGLE_BLOCK,
        GROUNDED,
        TOO_LARGE,
        SPAN_TOO_WIDE
    }

    public record PlanResult(
        Status status,
        String message,
        Set<IntVec3> structureBlocks,
        List<IntBounds> glueBoxes,
        Set<IntVec3> groundContactCoords,
        int survivalHoneyCost
    ) {
        public boolean success() {
            return status == Status.OK;
        }
    }

    private AutoGluePlanner() {}

    public static PlanResult plan(
        IntVec3 seed,
        int maxBlocks,
        int maxSpan,
        BlockProbe probe,
        List<IntBounds> existingGlueBoxes
    ) {
        if (probe.isAirOrReplaceable(seed)) {
            return new PlanResult(Status.SEED_EMPTY, "Aim at a solid block on your floating contraption.", Set.of(), List.of(), Set.of(), 0);
        }
        if (probe.isGroundOrBlocker(seed)) {
            return new PlanResult(
                Status.GROUNDED,
                "Auto-Glue aborted: clicked block is terrain or unmovable ground.",
                Set.of(), List.of(), Set.of(seed), 0
            );
        }

        // Phase 1: Bounded 6-connected BFS checking floating status and size/span safety caps
        Set<IntVec3> visited = new LinkedHashSet<>();
        Set<IntVec3> groundContacts = new LinkedHashSet<>();
        Deque<IntVec3> queue = new ArrayDeque<>();

        visited.add(seed);
        queue.add(seed);

        int minX = seed.x(), maxX = seed.x();
        int minY = seed.y(), maxY = seed.y();
        int minZ = seed.z(), maxZ = seed.z();

        while (!queue.isEmpty()) {
            IntVec3 cur = queue.removeFirst();
            for (Direction3D dir : Direction3D.values()) {
                IntVec3 next = cur.relative(dir);
                if (visited.contains(next)) continue;
                if (probe.isAirOrReplaceable(next)) continue;

                if (probe.isGroundOrBlocker(next)) {
                    groundContacts.add(next);
                    // Keep scanning a tiny bit to report up to 8 grounding contacts for visual clarity
                    if (groundContacts.size() >= 8) {
                        return groundedResult(groundContacts);
                    }
                    continue;
                }

                if (visited.size() >= maxBlocks) {
                    return new PlanResult(
                        Status.TOO_LARGE,
                        "Auto-Glue aborted: structure exceeds safety cap of " + maxBlocks + " blocks.",
                        Set.of(), List.of(), Set.of(), 0
                    );
                }

                minX = Math.min(minX, next.x());
                maxX = Math.max(maxX, next.x());
                minY = Math.min(minY, next.y());
                maxY = Math.max(maxY, next.y());
                minZ = Math.min(minZ, next.z());
                maxZ = Math.max(maxZ, next.z());

                if ((maxX - minX + 1) > maxSpan || (maxY - minY + 1) > maxSpan || (maxZ - minZ + 1) > maxSpan) {
                    return new PlanResult(
                        Status.SPAN_TOO_WIDE,
                        "Auto-Glue aborted: structure span exceeds " + maxSpan + " blocks.",
                        Set.of(), List.of(), Set.of(), 0
                    );
                }

                visited.add(next);
                queue.addLast(next);
            }
        }

        if (!groundContacts.isEmpty()) {
            return groundedResult(groundContacts);
        }
        if (visited.size() < 2) {
            return new PlanResult(
                Status.TRIVIAL_SINGLE_BLOCK,
                "Auto-Glue skipped: single isolated block needs no glue.",
                visited, List.of(), Set.of(), 0
            );
        }

        // Phase 2: Greedy maximal 3D solid box decomposition + adjacency bridge connections
        List<IntBounds> boxes = decomposeAndBridge(visited, existingGlueBoxes == null ? List.of() : existingGlueBoxes);
        int honeyCost = Math.max(1, (int) Math.ceil(visited.size() / 64.0));

        return new PlanResult(
            Status.OK,
            "Auto-Glued " + visited.size() + " floating block(s) with " + boxes.size() + " glue volume(s).",
            Collections.unmodifiableSet(visited),
            Collections.unmodifiableList(boxes),
            Set.of(),
            honeyCost
        );
    }

    private static PlanResult groundedResult(Set<IntVec3> contacts) {
        IntVec3 first = contacts.iterator().next();
        return new PlanResult(
            Status.GROUNDED,
            "Auto-Glue aborted: attached to ground/terrain at (" + first.x() + ", " + first.y() + ", " + first.z() + ")!",
            Set.of(), List.of(), Collections.unmodifiableSet(contacts), 0
        );
    }

    /**
     * Decomposes {@code blocks} into greedy maximal solid boxes, then ensures every adjacent pair
     * of blocks sitting in different boxes is joined by a minimal 2-block bridge box (skipping
     * pairs already unified by {@code existingGlue}).
     */
    private static List<IntBounds> decomposeAndBridge(Set<IntVec3> blocks, List<IntBounds> existingGlue) {
        TreeSet<IntVec3> uncovered = new TreeSet<>(blocks);
        List<IntBounds> boxes = new ArrayList<>();
        Map<IntVec3, Integer> blockToBox = new HashMap<>(blocks.size());

        while (!uncovered.isEmpty()) {
            IntVec3 start = uncovered.first();
            int x0 = start.x(), y0 = start.y(), z0 = start.z();
            int x1 = x0, y1 = y0, z1 = z0;

            // Expand +X
            while (uncovered.contains(new IntVec3(x1 + 1, y0, z0))) {
                x1++;
            }
            // Expand +Z keeping full [x0..x1] strip solid
            expandZ:
            while (true) {
                int nz = z1 + 1;
                for (int x = x0; x <= x1; x++) {
                    if (!uncovered.contains(new IntVec3(x, y0, nz))) {
                        break expandZ;
                    }
                }
                z1 = nz;
            }
            // Expand +Y keeping full [x0..x1] x [z0..z1] rectangle solid
            expandY:
            while (true) {
                int ny = y1 + 1;
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        if (!uncovered.contains(new IntVec3(x, ny, z))) {
                            break expandY;
                        }
                    }
                }
                y1 = ny;
            }

            int boxIndex = boxes.size();
            IntBounds box = new IntBounds(new IntVec3(x0, y0, z0), new IntVec3(x1, y1, z1));
            boxes.add(box);
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        IntVec3 p = new IntVec3(x, y, z);
                        uncovered.remove(p);
                        blockToBox.put(p, boxIndex);
                    }
                }
            }
        }

        // Union-Find over boxes to emit minimal bridge glue between touching distinct boxes
        int n = boxes.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;

        List<IntBounds> finalBoxes = new ArrayList<>();
        for (IntBounds b : boxes) {
            if (!isBoxFullyCovered(b, existingGlue)) {
                finalBoxes.add(b);
            }
        }

        // Pre-union any boxes already bridged by existing glue
        for (IntVec3 p : blocks) {
            int bi = blockToBox.get(p);
            for (Direction3D dir : new Direction3D[] { Direction3D.EAST, Direction3D.UP, Direction3D.SOUTH }) {
                IntVec3 q = p.relative(dir);
                Integer bj = blockToBox.get(q);
                if (bj == null || bi == bj) continue;
                if (areBothInsideAnyBox(p, q, existingGlue)) {
                    union(parent, bi, bj);
                }
            }
        }

        // Emit minimal 2-block bridge glue whenever two touching boxes are not yet connected
        for (IntVec3 p : blocks) {
            int bi = blockToBox.get(p);
            for (Direction3D dir : new Direction3D[] { Direction3D.EAST, Direction3D.UP, Direction3D.SOUTH }) {
                IntVec3 q = p.relative(dir);
                Integer bj = blockToBox.get(q);
                if (bj == null || find(parent, bi) == find(parent, bj)) continue;
                IntBounds bridge = new IntBounds(
                    new IntVec3(Math.min(p.x(), q.x()), Math.min(p.y(), q.y()), Math.min(p.z(), q.z())),
                    new IntVec3(Math.max(p.x(), q.x()), Math.max(p.y(), q.y()), Math.max(p.z(), q.z()))
                );
                finalBoxes.add(bridge);
                union(parent, bi, bj);
            }
        }

        return finalBoxes;
    }

    private static boolean isBoxFullyCovered(IntBounds candidate, List<IntBounds> existing) {
        for (IntBounds e : existing) {
            if (e.contains(candidate.min()) && e.contains(candidate.max())) {
                return true;
            }
        }
        return false;
    }

    private static boolean areBothInsideAnyBox(IntVec3 a, IntVec3 b, List<IntBounds> boxes) {
        for (IntBounds box : boxes) {
            if (box.contains(a) && box.contains(b)) {
                return true;
            }
        }
        return false;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[ra] = rb;
        }
    }
}
