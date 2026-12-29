package io.github.exotria.cutaway.mc.room;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.diagnostics.SchematicDiffEngine;
import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.network.SchematicOverlayPayload;
import io.github.exotria.cutaway.mc.sable.SableSublevelAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Loads standard Create / Minecraft {@code StructureTemplate} {@code .nbt} files from
 * {@code schematics/} and diffs them against the active room's contraption to project a
 * stride-aligned ghost overlay onto the exploded {@code ProxyView}.
 */
public final class SchematicOverlayLoader {

    public record LoadOutcome(boolean success, String message, SchematicOverlayPayload payload) {}

    private SchematicOverlayLoader() {}

    public static Optional<Path> findLatestSchematic(ServerLevel level) {
        Path dir = level.getServer().getServerDirectory().resolve("schematics");
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream
                .filter(p -> p.getFileName().toString().endsWith(".nbt"))
                .max(Comparator.comparingLong(p -> {
                    try {
                        return Files.getLastModifiedTime(p).toMillis();
                    } catch (IOException e) {
                        return 0L;
                    }
                }));
        } catch (IOException ex) {
            return Optional.empty();
        }
    }

    public static LoadOutcome loadAndDiff(
        ServerLevel level,
        String requestedFileName,
        IntVec3 anchorOrigin,
        CoordinateMapper mapper,
        Map<IntVec3, BlockData> liveRealBlocks,
        java.util.function.Function<IntVec3, BlockPos> proxyLocalToWorld
    ) {
        Path dir = level.getServer().getServerDirectory().resolve("schematics");
        Path filePath;
        if (requestedFileName == null || requestedFileName.isBlank()) {
            Optional<Path> latest = findLatestSchematic(level);
            if (latest.isEmpty()) {
                return new LoadOutcome(false, "No .nbt schematics found in schematics/.", SchematicOverlayPayload.cleared());
            }
            filePath = latest.get();
        } else {
            String cleanName = Path.of(requestedFileName).getFileName().toString();
            if (!cleanName.endsWith(".nbt")) {
                cleanName = cleanName + ".nbt";
            }
            filePath = dir.resolve(cleanName);
            if (!Files.isRegularFile(filePath)) {
                return new LoadOutcome(false, "Schematic not found: schematics/" + cleanName, SchematicOverlayPayload.cleared());
            }
        }

        try {
            CompoundTag root = NbtIo.readCompressed(filePath, NbtAccounter.unlimitedHeap());
            Map<IntVec3, String> schematicBlocks = parseStructureTemplateBlocks(root);
            SchematicDiffEngine.DiffResult diff = SchematicDiffEngine.diff(schematicBlocks, anchorOrigin, liveRealBlocks);

            List<BlockPos> missingProxy = new ArrayList<>(diff.missingCoords().size());
            for (IntVec3 c : diff.missingCoords()) {
                missingProxy.add(proxyLocalToWorld.apply(mapper.toProxy(c)));
            }
            List<BlockPos> mismatchedProxy = new ArrayList<>(diff.mismatchedCoords().size());
            for (IntVec3 c : diff.mismatchedCoords()) {
                mismatchedProxy.add(proxyLocalToWorld.apply(mapper.toProxy(c)));
            }

            String name = filePath.getFileName().toString();
            SchematicOverlayPayload payload = new SchematicOverlayPayload(
                true, name, diff.completionPercent(), missingProxy, mismatchedProxy
            );
            String msg = String.format(
                "Loaded overlay %s (%.0f%% built | %d missing, %d mismatched)",
                name, diff.completionPercent(), missingProxy.size(), mismatchedProxy.size()
            );
            return new LoadOutcome(true, msg, payload);
        } catch (IOException ex) {
            return new LoadOutcome(false, "Failed to read schematic: " + ex.getMessage(), SchematicOverlayPayload.cleared());
        }
    }

    private static Map<IntVec3, String> parseStructureTemplateBlocks(CompoundTag root) {
        ListTag paletteTag = root.getList("palette", Tag.TAG_COMPOUND);
        List<String> palette = new ArrayList<>(paletteTag.size());
        for (int i = 0; i < paletteTag.size(); i++) {
            palette.add(paletteTag.getCompound(i).getString("Name"));
        }

        Map<IntVec3, String> blocks = new LinkedHashMap<>();
        ListTag blocksTag = root.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocksTag.size(); i++) {
            CompoundTag entry = blocksTag.getCompound(i);
            ListTag posList = entry.getList("pos", Tag.TAG_INT);
            int stateIdx = entry.getInt("state");
            if (posList.size() == 3 && stateIdx >= 0 && stateIdx < palette.size()) {
                String blockId = palette.get(stateIdx);
                blocks.put(new IntVec3(posList.getInt(0), posList.getInt(1), posList.getInt(2)), blockId);
            }
        }
        return blocks;
    }
}
