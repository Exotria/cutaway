package io.github.exotria.cutaway.mc.compat.ponder;

import io.github.exotria.cutaway.mc.CutawayMod;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Registers Cutaway's 4 Ponder chapters on the Drafting Console, Drafting Multitool, and
 * Recursive Honey Glue items.
 */
public final class CutawayPonderPlugin implements PonderPlugin {

    private static final ResourceLocation CONSOLE_ID = ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "drafting_console");
    private static final ResourceLocation MULTITOOL_ID = ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "drafting_multitool");
    private static final ResourceLocation HONEY_GLUE_ID = ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "recursive_honey_glue");

    @Override
    public @NotNull String getModId() {
        return CutawayMod.MOD_ID;
    }

    @Override
    public void registerScenes(@NotNull PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(CONSOLE_ID, MULTITOOL_ID)
            .addStoryBoard("cutaway_demo", CutawayPonderScenes::viewModes)
            .addStoryBoard("cutaway_demo", CutawayPonderScenes::seamsAndPlacement)
            .addStoryBoard("cutaway_demo", CutawayPonderScenes::transforms)
            .addStoryBoard("cutaway_demo", CutawayPonderScenes::tickDiagnosticsAndHoneyGlue);

        helper.forComponents(HONEY_GLUE_ID)
            .addStoryBoard("cutaway_demo", CutawayPonderScenes::tickDiagnosticsAndHoneyGlue);
    }
}
