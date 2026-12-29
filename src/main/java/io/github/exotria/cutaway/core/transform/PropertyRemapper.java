package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.Direction3D;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java block property remapper for Y-axis rotations, X/Z pitch/roll rotations, and X/Z mirrors.
 * Handles FACING, AXIS, slab/stair HALF/TYPE, and warns on non-tiltable blocks during X/Z pitch/roll
 * (keeping them upright as specified in Design Doc Section 7C).
 */
public final class PropertyRemapper {

    public record RemapResult(BlockData blockData, boolean nonTiltableWarning) {}

    private PropertyRemapper() {}

    public static RemapResult rotate(BlockData block, Axis3D axis, int quarterTurns) {
        int steps = Math.floorMod(quarterTurns, 4);
        if (steps == 0 || block.air()) {
            return new RemapResult(block, false);
        }

        // Non-tiltable blocks (torches, redstone, repeaters, rails, chests) stay upright on X/Z pitch/roll
        if (axis != Axis3D.Y && !block.tiltable()) {
            return new RemapResult(block, true);
        }

        if (block.properties().isEmpty()) {
            return new RemapResult(block, false);
        }

        Map<String, String> out = new LinkedHashMap<>(block.properties());
        boolean warn = false;

        if (out.containsKey("facing")) {
            Direction3D dir = parseDirection(out.get("facing"));
            if (dir != null) {
                Direction3D rotated = dir.rotateAround(axis, steps);
                if (axis != Axis3D.Y && !rotated.isHorizontal() && "true".equals(out.get("horizontal_only"))) {
                    warn = true;
                } else {
                    out.put("facing", rotated.name().toLowerCase(Locale.ROOT));
                }
            }
        }

        if (out.containsKey("axis")) {
            Axis3D propAxis = parseAxis(out.get("axis"));
            if (propAxis != null) {
                Axis3D rotatedAxis = rotateAxis(propAxis, axis, steps);
                out.put("axis", rotatedAxis.name().toLowerCase(Locale.ROOT));
            }
        }

        // Flip vertical half/type when rotated 180 degrees around X or Z
        if (axis != Axis3D.Y && steps == 2) {
            if ("top".equals(out.get("half"))) {
                out.put("half", "bottom");
            } else if ("bottom".equals(out.get("half"))) {
                out.put("half", "top");
            }
            if ("top".equals(out.get("type"))) {
                out.put("type", "bottom");
            } else if ("bottom".equals(out.get("type"))) {
                out.put("type", "top");
            }
        }

        return new RemapResult(block.withProperties(out), warn);
    }

    public static BlockData mirror(BlockData block, Axis3D mirrorAxis) {
        if (block.air() || block.properties().isEmpty()) {
            return block;
        }
        Map<String, String> out = new LinkedHashMap<>(block.properties());
        if (out.containsKey("facing")) {
            Direction3D dir = parseDirection(out.get("facing"));
            if (dir != null) {
                out.put("facing", dir.mirror(mirrorAxis).name().toLowerCase(Locale.ROOT));
            }
        }
        if (out.containsKey("hinge") && (mirrorAxis == Axis3D.X || mirrorAxis == Axis3D.Z)) {
            if ("left".equals(out.get("hinge"))) {
                out.put("hinge", "right");
            } else if ("right".equals(out.get("hinge"))) {
                out.put("hinge", "left");
            }
        }
        return block.withProperties(out);
    }

    private static Axis3D rotateAxis(Axis3D propAxis, Axis3D rotAxis, int steps) {
        if (propAxis == rotAxis || steps % 2 == 0) {
            return propAxis;
        }
        return switch (rotAxis) {
            case Y -> propAxis == Axis3D.X ? Axis3D.Z : Axis3D.X;
            case X -> propAxis == Axis3D.Y ? Axis3D.Z : Axis3D.Y;
            case Z -> propAxis == Axis3D.X ? Axis3D.Y : Axis3D.X;
        };
    }

    private static Direction3D parseDirection(String value) {
        if (value == null) return null;
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "north" -> Direction3D.NORTH;
            case "south" -> Direction3D.SOUTH;
            case "east" -> Direction3D.EAST;
            case "west" -> Direction3D.WEST;
            case "up" -> Direction3D.UP;
            case "down" -> Direction3D.DOWN;
            default -> null;
        };
    }

    private static Axis3D parseAxis(String value) {
        if (value == null) return null;
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "x" -> Axis3D.X;
            case "y" -> Axis3D.Y;
            case "z" -> Axis3D.Z;
            default -> null;
        };
    }
}
