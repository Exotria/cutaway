package io.github.exotria.cutaway.core.math;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Immutable coordinate mapper implementing the unified stride + seam projection formula:
 * <pre>
 * proxyAxis = originAxis + realAxis * baseStrideAxis + sum(gapSize for cutIndex <= realAxis)
 * </pre>
 */
public final class CoordinateMapper {

    private final IntVec3 proxyOrigin;
    private final IntVec3 baseStride;
    private final NavigableMap<Integer, Integer> xSeams;
    private final NavigableMap<Integer, Integer> ySeams;
    private final NavigableMap<Integer, Integer> zSeams;

    public CoordinateMapper(
        IntVec3 proxyOrigin,
        IntVec3 baseStride,
        List<Seam> xSeams,
        List<Seam> ySeams,
        List<Seam> zSeams
    ) {
        if (baseStride.x() < 1 || baseStride.y() < 1 || baseStride.z() < 1) {
            throw new IllegalArgumentException("Base stride components must be >= 1: " + baseStride);
        }
        this.proxyOrigin = proxyOrigin;
        this.baseStride = baseStride;
        this.xSeams = toMap(xSeams);
        this.ySeams = toMap(ySeams);
        this.zSeams = toMap(zSeams);
    }

    public static CoordinateMapper of(IntVec3 proxyOrigin, ViewMode mode) {
        return new CoordinateMapper(proxyOrigin, mode.baseStride(), List.of(), List.of(), List.of());
    }

    private static NavigableMap<Integer, Integer> toMap(List<Seam> seams) {
        TreeMap<Integer, Integer> map = new TreeMap<>();
        if (seams != null) {
            for (Seam seam : seams) {
                map.merge(seam.cutIndex(), seam.gapSize(), Integer::sum);
            }
        }
        return Collections.unmodifiableNavigableMap(map);
    }

    public IntVec3 proxyOrigin() {
        return proxyOrigin;
    }

    public IntVec3 baseStride() {
        return baseStride;
    }

    public List<Seam> seams(Axis3D axis) {
        NavigableMap<Integer, Integer> map = seamMap(axis);
        List<Seam> list = new ArrayList<>(map.size());
        for (Map.Entry<Integer, Integer> entry : map.entrySet()) {
            list.add(new Seam(entry.getKey(), entry.getValue()));
        }
        return Collections.unmodifiableList(list);
    }

    public boolean hasAnySeams() {
        return !xSeams.isEmpty() || !ySeams.isEmpty() || !zSeams.isEmpty();
    }

    public IntVec3 toProxy(IntVec3 realLocal) {
        return new IntVec3(
            forwardAxis(realLocal.x(), proxyOrigin.x(), baseStride.x(), xSeams),
            forwardAxis(realLocal.y(), proxyOrigin.y(), baseStride.y(), ySeams),
            forwardAxis(realLocal.z(), proxyOrigin.z(), baseStride.z(), zSeams)
        );
    }

    /**
     * Inverts a proxy coordinate back to its real local coordinate, or {@link Optional#empty()}
     * if {@code proxyPos} falls inside a stride air-gap or an open seam gap.
     */
    public Optional<IntVec3> toReal(IntVec3 proxyPos) {
        Integer rx = inverseAxis(proxyPos.x(), proxyOrigin.x(), baseStride.x(), xSeams);
        if (rx == null) return Optional.empty();
        Integer ry = inverseAxis(proxyPos.y(), proxyOrigin.y(), baseStride.y(), ySeams);
        if (ry == null) return Optional.empty();
        Integer rz = inverseAxis(proxyPos.z(), proxyOrigin.z(), baseStride.z(), zSeams);
        if (rz == null) return Optional.empty();
        return Optional.of(new IntVec3(rx, ry, rz));
    }

    public IntBounds computeExpandedBounds(IntBounds realBounds) {
        return new IntBounds(toProxy(realBounds.min()), toProxy(realBounds.max()));
    }

    public CoordinateMapper withBaseStride(IntVec3 newStride) {
        return new CoordinateMapper(proxyOrigin, newStride, seams(Axis3D.X), seams(Axis3D.Y), seams(Axis3D.Z));
    }

    public CoordinateMapper withViewMode(ViewMode mode) {
        return withBaseStride(mode.baseStride());
    }

    public CoordinateMapper withProxyOrigin(IntVec3 newOrigin) {
        return new CoordinateMapper(newOrigin, baseStride, seams(Axis3D.X), seams(Axis3D.Y), seams(Axis3D.Z));
    }

    public CoordinateMapper resetAllSeams() {
        return new CoordinateMapper(proxyOrigin, baseStride, List.of(), List.of(), List.of());
    }

    /**
     * Widens (or opens) a seam at {@code cutIndex} along {@code axis} by {@code delta} blocks.
     */
    public CoordinateMapper widenSeam(Axis3D axis, int cutIndex, int delta) {
        if (delta <= 0) {
            throw new IllegalArgumentException("Seam widen delta must be positive, got: " + delta);
        }
        TreeMap<Integer, Integer> updated = new TreeMap<>(seamMap(axis));
        updated.merge(cutIndex, delta, Integer::sum);
        return copyWithAxisSeams(axis, updated);
    }

    /**
     * Reduces an existing seam at {@code cutIndex} along {@code axis} by {@code delta} blocks,
     * removing it if its gap reaches 0. Returns empty if no open seam exists at {@code cutIndex}.
     */
    public Optional<CoordinateMapper> reduceSeam(Axis3D axis, int cutIndex, int delta) {
        if (delta <= 0) {
            throw new IllegalArgumentException("Seam reduce delta must be positive, got: " + delta);
        }
        NavigableMap<Integer, Integer> existing = seamMap(axis);
        Integer currentGap = existing.get(cutIndex);
        if (currentGap == null || currentGap <= 0) {
            return Optional.empty();
        }
        TreeMap<Integer, Integer> updated = new TreeMap<>(existing);
        int remaining = currentGap - delta;
        if (remaining <= 0) {
            updated.remove(cutIndex);
        } else {
            updated.put(cutIndex, remaining);
        }
        return Optional.of(copyWithAxisSeams(axis, updated));
    }

    /**
     * Computes the cutIndex triggered when clicking {@code face} of a block at {@code realPos}.
     * Positive faces cut between {@code realCoord} and {@code realCoord + 1} (cutIndex = realCoord + 1);
     * negative faces cut between {@code realCoord - 1} and {@code realCoord} (cutIndex = realCoord).
     */
    public static int seamCutIndexForFace(IntVec3 realPos, Direction3D face) {
        int coord = realPos.get(face.axis());
        return face.sign() > 0 ? coord + 1 : coord;
    }

    /**
     * Computes the exact gap (in proxy blocks) separating {@code realFrom} and its neighbor in
     * direction {@code face}. A gap of 1 means directly adjacent in proxy space; > 1 means a stride
     * or seam gap lies between them.
     */
    public int proxyStepDistance(IntVec3 realFrom, Direction3D face) {
        IntVec3 pA = toProxy(realFrom);
        IntVec3 pB = toProxy(realFrom.relative(face));
        return Math.abs(pB.get(face.axis()) - pA.get(face.axis()));
    }

    private NavigableMap<Integer, Integer> seamMap(Axis3D axis) {
        return switch (axis) {
            case X -> xSeams;
            case Y -> ySeams;
            case Z -> zSeams;
        };
    }

    private CoordinateMapper copyWithAxisSeams(Axis3D axis, TreeMap<Integer, Integer> updated) {
        List<Seam> list = new ArrayList<>(updated.size());
        for (Map.Entry<Integer, Integer> entry : updated.entrySet()) {
            list.add(new Seam(entry.getKey(), entry.getValue()));
        }
        return switch (axis) {
            case X -> new CoordinateMapper(proxyOrigin, baseStride, list, seams(Axis3D.Y), seams(Axis3D.Z));
            case Y -> new CoordinateMapper(proxyOrigin, baseStride, seams(Axis3D.X), list, seams(Axis3D.Z));
            case Z -> new CoordinateMapper(proxyOrigin, baseStride, seams(Axis3D.X), seams(Axis3D.Y), list);
        };
    }

    private static int forwardAxis(int realCoord, int origin, int stride, NavigableMap<Integer, Integer> seams) {
        int seamOffset = 0;
        for (Integer gap : seams.headMap(realCoord, true).values()) {
            seamOffset += gap;
        }
        return origin + realCoord * stride + seamOffset;
    }

    /**
     * Strictly monotonic piecewise-linear inversion over the seam map.
     */
    private static Integer inverseAxis(int proxyCoord, int origin, int stride, NavigableMap<Integer, Integer> seams) {
        int cumulativeGap = 0;
        Integer prevCut = null;

        for (Map.Entry<Integer, Integer> entry : seams.entrySet()) {
            int cut = entry.getKey();
            // Interval [prevCut, cut - 1] has offset == cumulativeGap
            int shifted = proxyCoord - origin - cumulativeGap;
            if (Math.floorMod(shifted, stride) == 0) {
                int candidate = Math.floorDiv(shifted, stride);
                if (candidate < cut && (prevCut == null || candidate >= prevCut)) {
                    return candidate;
                }
            }
            // Check if proxyCoord fell inside this seam's gap itself:
            int lastBeforeCutProxy = origin + (cut - 1) * stride + cumulativeGap;
            int firstAtCutProxy = origin + cut * stride + cumulativeGap + entry.getValue();
            if (proxyCoord > lastBeforeCutProxy && proxyCoord < firstAtCutProxy) {
                return null;
            }
            cumulativeGap += entry.getValue();
            prevCut = cut;
        }

        // Tail interval [prevCut, +inf)
        int shifted = proxyCoord - origin - cumulativeGap;
        if (Math.floorMod(shifted, stride) == 0) {
            int candidate = Math.floorDiv(shifted, stride);
            if (prevCut == null || candidate >= prevCut) {
                return candidate;
            }
        }
        return null;
    }
}
