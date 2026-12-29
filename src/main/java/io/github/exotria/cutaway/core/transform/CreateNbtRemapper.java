package io.github.exotria.cutaway.core.transform;

import io.github.exotria.cutaway.core.math.IntVec3;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remaps position-dependent Create multiblock / link NBT coordinates (Mechanical Belts, Fluid
 * Tanks, Item Vaults, Display Links, Redstone Links) during atomic transforms and detects when a
 * selection slices across part of a multiblock (Design Doc Section 7C / Milestone 3).
 */
public final class CreateNbtRemapper {

    private static final List<String> POS_COMPOUND_KEYS = List.of(
        "Controller", "TargetPosition", "TargetPos", "BoundPos", "BeltController", "SourcePos"
    );

    private static final Pattern POS_PATTERN = Pattern.compile(
        "(\\b(?:" + String.join("|", POS_COMPOUND_KEYS) + ")\\s*:\\s*\\{[^}]*?X\\s*:\\s*)(-?\\d+)([^}]*?Y\\s*:\\s*)(-?\\d+)([^}]*?Z\\s*:\\s*)(-?\\d+)([^}]*?\\})"
    );

    public record MultiblockCheck(boolean partialCut, Set<IntVec3> externalLinkedCoords) {}

    private CreateNbtRemapper() {}

    /**
     * Remaps any known Create {@code {X:...,Y:...,Z:...}} coordinate compounds inside an SNBT payload
     * according to {@code op}.
     */
    public static String remapSnbtPositions(String snbt, TransformOp op) {
        if (snbt == null || snbt.isEmpty()) {
            return snbt;
        }
        Matcher m = POS_PATTERN.matcher(snbt);
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        while (m.find()) {
            found = true;
            int x = Integer.parseInt(m.group(2));
            int y = Integer.parseInt(m.group(4));
            int z = Integer.parseInt(m.group(6));
            IntVec3 mapped = op.mapPosition(new IntVec3(x, y, z));
            String replacement = Matcher.quoteReplacement(
                m.group(1) + mapped.x() + m.group(3) + mapped.y() + m.group(5) + mapped.z() + m.group(7)
            );
            m.appendReplacement(sb, replacement);
        }
        if (!found) {
            return snbt;
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Inspects SNBT payloads across a selection to detect if any Create multiblock/controller
     * reference points outside {@code selectedCoords} (allowing a 1-click "Expand Selection to
     * Include Full Multiblock" warning).
     */
    public static MultiblockCheck detectPartialMultiblockCut(Map<IntVec3, String> selectedSnbt) {
        Set<IntVec3> external = new LinkedHashSet<>();
        for (String snbt : selectedSnbt.values()) {
            if (snbt == null || snbt.isEmpty()) continue;
            Matcher m = POS_PATTERN.matcher(snbt);
            while (m.find()) {
                IntVec3 ref = new IntVec3(
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(4)),
                    Integer.parseInt(m.group(6))
                );
                if (!selectedSnbt.containsKey(ref)) {
                    external.add(ref);
                }
            }
        }
        return new MultiblockCheck(!external.isEmpty(), external);
    }

    public static Map<IntVec3, String> extractRemappedMap(Map<IntVec3, String> input, TransformOp op) {
        Map<IntVec3, String> out = new LinkedHashMap<>(input.size());
        for (Map.Entry<IntVec3, String> e : input.entrySet()) {
            out.put(op.mapPosition(e.getKey()), remapSnbtPositions(e.getValue(), op));
        }
        return out;
    }
}
