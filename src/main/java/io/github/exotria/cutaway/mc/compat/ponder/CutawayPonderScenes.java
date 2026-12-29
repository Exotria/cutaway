package io.github.exotria.cutaway.mc.compat.ponder;

import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Four focused Ponder onboarding chapters matching Design Doc Section 8 &amp; Milestone 5:
 * <ol>
 *   <li>View Modes &amp; Personal Drafting Floor</li>
 *   <li>Seams &amp; Stride-Aligned Placement</li>
 *   <li>Push/Pull, Mirror &amp; Rotation</li>
 *   <li>Tick Control, Diagnostics &amp; Recursive Honey Glue</li>
 * </ol>
 */
public final class CutawayPonderScenes {

    private CutawayPonderScenes() {}

    public static void viewModes(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("view_modes", "View Modes & Drafting Floor");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(2, 2, 2, 4, 3, 4), net.minecraft.core.Direction.DOWN);
        scene.idle(15);

        scene.overlay().showText(70)
            .text("Use the Drafting Multitool on a Sable contraption to open an ownerless Cutaway Room.")
            .pointAt(util.vector().centerOf(3, 2, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(80);

        scene.overlay().chaseBoundingBoxOutline(
            PonderPalette.BLUE, "proxy_view",
            new AABB(1.5, 1.8, 1.5, 5.5, 4.2, 5.5), 75
        );
        scene.overlay().showText(75)
            .text("Switch between Compact + Seams, Global Stride 2, and Deck Slice from the 2D Control Panel.")
            .pointAt(util.vector().centerOf(3, 3, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(85);

        scene.overlay().showText(70)
            .text("Toggle your personal Virtual Drafting Floor & Ceiling Clip to walk upper decks in Survival.")
            .pointAt(new Vec3(3.5, 2.1, 3.5))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(80);
        scene.markAsFinished();
    }

    public static void seamsAndPlacement(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("seams_placement", "Seams & Stride Placement");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(2, 2, 2, 4, 3, 4), net.minecraft.core.Direction.DOWN);
        scene.idle(15);

        scene.overlay().showLine(PonderPalette.MEDIUM, new Vec3(3.5, 1.5, 1.5), new Vec3(3.5, 4.0, 5.5), 75);
        scene.overlay().showText(75)
            .text("In Seam Separator mode, Right-Click a face to widen a seam; Shift+Right-Click to close it.")
            .pointAt(new Vec3(3.5, 2.5, 3.5))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(85);

        scene.overlay().showText(75)
            .text("Placing blocks across an open seam jumps cleanly to the real neighbor—or warns red if occupied.")
            .pointAt(util.vector().centerOf(4, 2, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(85);
        scene.markAsFinished();
    }

    public static void transforms(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("transforms", "Push/Pull, Mirror & Rotation");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(2, 2, 2, 4, 3, 4), net.minecraft.core.Direction.DOWN);
        scene.idle(15);

        scene.overlay().chaseBoundingBoxOutline(
            PonderPalette.GREEN, "selection",
            new AABB(2, 2, 2, 5, 3, 5), 75
        );
        scene.overlay().showText(75)
            .text("Select blocks with Single, Y-Slice, or Connected Flood-Fill—highlighted on both models.")
            .pointAt(util.vector().centerOf(3, 2, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(85);

        scene.overlay().showText(80)
            .text("Push/Pull, Rotate (X/Y/Z), and Mirror run atomically without spilling chest contents, backed by symmetric Undo/Redo.")
            .pointAt(util.vector().centerOf(3, 3, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(90);
        scene.markAsFinished();
    }

    public static void tickDiagnosticsAndHoneyGlue(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("tick_honey_glue", "Tick Control, Diagnostics & Recursive Honey Glue");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(2, 2, 2, 4, 3, 4), net.minecraft.core.Direction.DOWN);
        scene.idle(15);

        scene.overlay().showText(75)
            .text("Step redstone & Create kinetics (+1t, +10t, Live Tick) while Sable physics stay frozen.")
            .pointAt(util.vector().centerOf(3, 3, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(85);

        scene.overlay().chaseBoundingBoxOutline(
            PonderPalette.FAST, "honey_glue",
            new AABB(2, 2, 2, 5, 4, 5), 85
        );
        scene.overlay().showText(85)
            .text("Right-Click any floating build with Recursive Honey Glue to check ground clearance and Honey Glue it in one click.")
            .pointAt(util.vector().centerOf(3, 2, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(95);
        scene.markAsFinished();
    }
}
