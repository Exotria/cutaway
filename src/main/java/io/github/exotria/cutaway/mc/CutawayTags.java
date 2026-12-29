package io.github.exotria.cutaway.mc;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * Standard BlockTags controlling unmovable blocks, decorative hull filtering, Tier 2 Dry-Run
 * allowlisting, and Recursive Auto-Glue ground/terrain contact blockers.
 */
public final class CutawayTags {

    public static final TagKey<Block> UNMOVABLE = blockTag("unmovable");
    public static final TagKey<Block> HULL_DECORATIVE = blockTag("hull_decorative");
    public static final TagKey<Block> DRY_RUN_ALLOWLIST = blockTag("dry_run_allowlist");
    public static final TagKey<Block> AUTO_GLUE_GROUND_BLOCKER = blockTag("auto_glue_ground_blocker");

    private CutawayTags() {}

    private static TagKey<Block> blockTag(String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, path));
    }
}
