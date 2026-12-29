package io.github.exotria.cutaway.core.adapter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Engine-agnostic snapshot of a block state + optional BlockEntity NBT fingerprint.
 * Used by the pure-logic timeline, transform, and rotation engines so all core logic
 * runs under fast headless JUnit tests.
 */
public record BlockData(
    String blockId,
    Map<String, String> properties,
    String nbtPayload,
    boolean air,
    boolean unmovable,
    boolean container,
    boolean tiltable,
    boolean canSurvive
) {

    public static final BlockData AIR = new BlockData(
        "minecraft:air",
        Map.of(),
        "",
        true,
        false,
        false,
        true,
        true
    );

    public BlockData {
        Objects.requireNonNull(blockId, "blockId");
        properties = properties == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        nbtPayload = nbtPayload == null ? "" : nbtPayload;
    }

    public static BlockData solid(String blockId) {
        return new BlockData(blockId, Map.of(), "", false, false, false, true, true);
    }

    public static BlockData withProps(String blockId, Map<String, String> props) {
        return new BlockData(blockId, props, "", false, false, false, true, true);
    }

    public static BlockData container(String blockId, String nbtPayload) {
        return new BlockData(blockId, Map.of(), nbtPayload, false, false, true, false, true);
    }

    public static BlockData nonTiltable(String blockId, Map<String, String> props, boolean canSurvive) {
        return new BlockData(blockId, props, "", false, false, false, false, canSurvive);
    }

    public BlockData withProperties(Map<String, String> newProps) {
        return new BlockData(blockId, newProps, nbtPayload, air, unmovable, container, tiltable, canSurvive);
    }

    public BlockData withNbt(String newNbt) {
        return new BlockData(blockId, properties, newNbt, air, unmovable, container, tiltable, canSurvive);
    }

    public String property(String key) {
        return properties.get(key);
    }
}
