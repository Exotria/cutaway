package io.github.exotria.cutaway.mc.room;

import io.github.exotria.cutaway.core.math.IntBounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Exports the real contraption's current block state (without exploded proxy air gaps) as a
 * standard Create-compatible schematic {@code .nbt} file under {@code schematics/}
 * (Design Doc Section 2B / Milestone 3).
 */
public final class BlueprintExporter {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    public record ExportResult(boolean success, Path path, String message) {}

    private BlueprintExporter() {}

    public static ExportResult exportRealContraption(
        ServerLevel level,
        IntBounds realBounds,
        String contraptionName,
        boolean hasAttachedChildren
    ) {
        try {
            Path schematicsDir = level.getServer().getServerDirectory().resolve("schematics");
            Files.createDirectories(schematicsDir);

            String safeName = sanitize(contraptionName);
            String fileName = "cutaway_" + safeName + "_" + LocalDateTime.now().format(TS_FMT) + ".nbt";
            Path outPath = schematicsDir.resolve(fileName);

            BlockPos origin = new BlockPos(realBounds.min().x(), realBounds.min().y(), realBounds.min().z());
            Vec3i size = new Vec3i(realBounds.sizeX(), realBounds.sizeY(), realBounds.sizeZ());

            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, origin, size, true, Blocks.STRUCTURE_VOID);
            CompoundTag nbt = template.save(new CompoundTag());
            NbtIo.writeCompressed(nbt, outPath);

            String note = hasAttachedChildren
                ? " (root sub-level exported; attached child sub-levels present)"
                : "";
            return new ExportResult(true, outPath, "Exported blueprint: schematics/" + fileName + note);
        } catch (IOException ex) {
            return new ExportResult(false, null, "Blueprint export failed: " + ex.getMessage());
        }
    }

    private static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "contraption";
        }
        String cleaned = raw.replaceAll("[^a-zA-Z0-9_-]", "_");
        return cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned;
    }
}
