package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.Seam;
import io.github.exotria.cutaway.core.math.TerrainClearanceSolver;
import io.github.exotria.cutaway.core.math.ViewMode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CoordinateMapperTest {

    @Test
    void globalStride2RoundTripsAndRejectsAirGaps() {
        CoordinateMapper mapper = CoordinateMapper.of(new IntVec3(10, 64, -5), ViewMode.GLOBAL_STRIDE_2);

        for (int x = -4; x <= 4; x++) {
            for (int y = -2; y <= 3; y++) {
                for (int z = -3; z <= 3; z++) {
                    IntVec3 real = new IntVec3(x, y, z);
                    IntVec3 proxy = mapper.toProxy(real);
                    assertEquals(new IntVec3(10 + x * 2, 64 + y * 2, -5 + z * 2), proxy);
                    assertEquals(Optional.of(real), mapper.toReal(proxy));

                    // Odd offset on any axis falls inside the 1-block stride air gap
                    assertTrue(mapper.toReal(proxy.add(1, 0, 0)).isEmpty());
                    assertTrue(mapper.toReal(proxy.add(0, 1, 0)).isEmpty());
                    assertTrue(mapper.toReal(proxy.add(0, 0, 1)).isEmpty());
                }
            }
        }
    }

    @Test
    void unifiedStridePlusMultipleSeamsRoundTripsAccurately() {
        CoordinateMapper mapper = CoordinateMapper.of(new IntVec3(0, 0, 0), ViewMode.DECK_SLICE)
            .widenSeam(Axis3D.X, 2, 2)
            .widenSeam(Axis3D.X, 5, 3)
            .widenSeam(Axis3D.Y, 1, 2)
            .widenSeam(Axis3D.Z, -1, 1);

        // X=1 (< 2): 1*1 + 0 = 1
        // X=2 (>= 2, < 5): 2*1 + 2 = 4  (proxy X=2,3 are seam air gaps)
        // X=5 (>= 5): 5*1 + 2 + 3 = 10  (proxy X=7,8,9 are seam air gaps)
        assertEquals(new IntVec3(1, 0, -2), mapper.toProxy(new IntVec3(1, 0, -2)));
        assertEquals(new IntVec3(4, 4, 0), mapper.toProxy(new IntVec3(2, 1, -1)));
        assertEquals(new IntVec3(10, 6, 1), mapper.toProxy(new IntVec3(5, 2, 0)));

        // Verify exact inversion across range including negative coords
        for (int x = -3; x <= 8; x++) {
            for (int y = -2; y <= 4; y++) {
                for (int z = -3; z <= 3; z++) {
                    IntVec3 real = new IntVec3(x, y, z);
                    IntVec3 proxy = mapper.toProxy(real);
                    assertEquals(Optional.of(real), mapper.toReal(proxy), "Failed inverse for real=" + real);
                }
            }
        }

        // Verify seam air gap returns empty
        assertTrue(mapper.toReal(new IntVec3(2, 0, 0)).isEmpty());
        assertTrue(mapper.toReal(new IntVec3(3, 0, 0)).isEmpty());
        assertTrue(mapper.toReal(new IntVec3(8, 0, 0)).isEmpty());
    }

    @Test
    void seamReduceReturnsEmptyWhenNoSeamExistsAndRemovesAtZero() {
        CoordinateMapper base = CoordinateMapper.of(IntVec3.ZERO, ViewMode.COMPACT_SEAMS);
        assertTrue(base.reduceSeam(Axis3D.X, 3, 1).isEmpty());

        CoordinateMapper widened = base.widenSeam(Axis3D.X, 3, 2);
        assertEquals(List.of(new Seam(3, 2)), widened.seams(Axis3D.X));

        CoordinateMapper reduced = widened.reduceSeam(Axis3D.X, 3, 1).orElseThrow();
        assertEquals(List.of(new Seam(3, 1)), reduced.seams(Axis3D.X));

        CoordinateMapper closed = reduced.reduceSeam(Axis3D.X, 3, 1).orElseThrow();
        assertFalse(closed.hasAnySeams());
    }

    @Test
    void seamCutIndexForFaceMatchesPositiveAndNegativeFaces() {
        IntVec3 pos = new IntVec3(4, 2, -1);
        assertEquals(5, CoordinateMapper.seamCutIndexForFace(pos, Direction3D.EAST));
        assertEquals(4, CoordinateMapper.seamCutIndexForFace(pos, Direction3D.WEST));
        assertEquals(3, CoordinateMapper.seamCutIndexForFace(pos, Direction3D.UP));
        assertEquals(2, CoordinateMapper.seamCutIndexForFace(pos, Direction3D.DOWN));
    }

    @Test
    void terrainClearanceSolverAutoNudgesAndBlocksWhenBoxedIn() {
        IntBounds proposed = new IntBounds(new IntVec3(0, 0, 0), new IntVec3(4, 4, 4));
        IntBounds floorWall = new IntBounds(new IntVec3(-10, -2, -10), new IntVec3(10, 1, 10));

        // Needs +2 Y upward lift to clear floorWall
        TerrainClearanceSolver.ClearanceResult nudged = TerrainClearanceSolver.solve(
            proposed,
            b -> b.intersects(floorWall),
            4
        );
        assertEquals(TerrainClearanceSolver.Status.AUTO_NUDGED, nudged.status());
        assertEquals(new IntVec3(0, 2, 0), nudged.nudgeOffset());
        assertFalse(nudged.resolvedBounds().intersects(floorWall));

        // Completely boxed in everywhere -> BLOCKED
        TerrainClearanceSolver.ClearanceResult blocked = TerrainClearanceSolver.solve(
            proposed,
            b -> true,
            4
        );
        assertEquals(TerrainClearanceSolver.Status.BLOCKED, blocked.status());
        assertFalse(blocked.isAllowed());
    }
}
