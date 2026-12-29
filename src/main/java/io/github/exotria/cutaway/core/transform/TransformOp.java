package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.timeline.TimelineEntry;

/**
 * Sealed hierarchy of 1-to-1 conserving spatial transformations executable by {@link TransformEngine}.
 */
public sealed interface TransformOp permits TransformOp.Translate, TransformOp.Rotate, TransformOp.Mirror {

    IntVec3 mapPosition(IntVec3 source);

    String describe(int blockCount);

    TimelineEntry.VisualHint visualHint();

    record Translate(IntVec3 delta) implements TransformOp {
        public static Translate push(Direction3D clickedFace, int distance) {
            return new Translate(IntVec3.ZERO.relative(clickedFace.opposite(), distance));
        }

        public static Translate pull(Direction3D clickedFace, int distance) {
            return new Translate(IntVec3.ZERO.relative(clickedFace, distance));
        }

        @Override
        public IntVec3 mapPosition(IntVec3 source) {
            return source.add(delta);
        }

        @Override
        public String describe(int blockCount) {
            return "Shift " + blockCount + " block" + (blockCount == 1 ? "" : "s")
                + " by (" + delta.x() + ", " + delta.y() + ", " + delta.z() + ")";
        }

        @Override
        public TimelineEntry.VisualHint visualHint() {
            return TimelineEntry.VisualHint.translate(delta);
        }
    }

    record Rotate(Axis3D axis, IntVec3 pivot, int quarterTurns) implements TransformOp {
        @Override
        public IntVec3 mapPosition(IntVec3 source) {
            return source.rotateAround(pivot, axis, quarterTurns);
        }

        @Override
        public String describe(int blockCount) {
            int degrees = Math.floorMod(quarterTurns, 4) * 90;
            return "Rotate " + blockCount + " block" + (blockCount == 1 ? "" : "s")
                + " " + degrees + "\u00B0 around " + axis;
        }

        @Override
        public TimelineEntry.VisualHint visualHint() {
            return TimelineEntry.VisualHint.rotate(axis, pivot, quarterTurns);
        }
    }

    record Mirror(Axis3D mirrorAxis, int planeCoord) implements TransformOp {
        @Override
        public IntVec3 mapPosition(IntVec3 source) {
            return source.mirrorAcross(mirrorAxis, planeCoord);
        }

        @Override
        public String describe(int blockCount) {
            return "Mirror " + blockCount + " block" + (blockCount == 1 ? "" : "s")
                + " across " + mirrorAxis + "=" + planeCoord;
        }

        @Override
        public TimelineEntry.VisualHint visualHint() {
            return TimelineEntry.VisualHint.mirror(mirrorAxis, IntVec3.ZERO.with(mirrorAxis, planeCoord));
        }
    }
}
