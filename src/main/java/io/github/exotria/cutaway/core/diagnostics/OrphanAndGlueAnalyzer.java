package io.github.exotria.cutaway.core.diagnostics;

import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Analyzes Super Glue coverage across a contraption's blocks and identifies orphaned / unglued
 * blocks that would detach upon reassembly or activation (Design Doc Section 6 / Milestone 4).
 */
public final class OrphanAndGlueAnalyzer {

    public record AnalysisResult(
        Set<IntVec3> primaryGluedComponent,
        Set<IntVec3> orphanBlocks,
        int componentCount
    ) {}

    private OrphanAndGlueAnalyzer() {}

    /**
     * Partitions {@code blocks} into glue-connected components (two adjacent blocks are linked iff
     * at least one {@code glueBoxes} volume contains both), treating the largest component as the
     * primary hull and flagging all remaining blocks as orphans.
     */
    public static AnalysisResult analyze(Set<IntVec3> blocks, List<IntBounds> glueBoxes) {
        if (blocks == null || blocks.isEmpty()) {
            return new AnalysisResult(Set.of(), Set.of(), 0);
        }
        if (blocks.size() == 1) {
            return new AnalysisResult(Collections.unmodifiableSet(new LinkedHashSet<>(blocks)), Set.of(), 1);
        }

        List<IntBounds> safeGlue = glueBoxes == null ? List.of() : glueBoxes;
        Set<IntVec3> visited = new HashSet<>(blocks.size());
        List<Set<IntVec3>> components = new ArrayList<>();

        for (IntVec3 seed : blocks) {
            if (!visited.add(seed)) continue;
            Set<IntVec3> comp = new LinkedHashSet<>();
            Deque<IntVec3> q = new ArrayDeque<>();
            comp.add(seed);
            q.add(seed);

            while (!q.isEmpty()) {
                IntVec3 cur = q.removeFirst();
                for (Direction3D dir : Direction3D.values()) {
                    IntVec3 next = cur.relative(dir);
                    if (!blocks.contains(next) || visited.contains(next)) continue;
                    if (isGluedPair(cur, next, safeGlue)) {
                        visited.add(next);
                        comp.add(next);
                        q.addLast(next);
                    }
                }
            }
            components.add(comp);
        }

        Set<IntVec3> primary = components.get(0);
        for (Set<IntVec3> comp : components) {
            if (comp.size() > primary.size()) {
                primary = comp;
            }
        }

        Set<IntVec3> orphans = new LinkedHashSet<>();
        for (IntVec3 p : blocks) {
            if (!primary.contains(p)) {
                orphans.add(p);
            }
        }

        return new AnalysisResult(
            Collections.unmodifiableSet(primary),
            Collections.unmodifiableSet(orphans),
            components.size()
        );
    }

    private static boolean isGluedPair(IntVec3 a, IntVec3 b, List<IntBounds> glueBoxes) {
        for (IntBounds box : glueBoxes) {
            if (box.contains(a) && box.contains(b)) {
                return true;
            }
        }
        return false;
    }
}
