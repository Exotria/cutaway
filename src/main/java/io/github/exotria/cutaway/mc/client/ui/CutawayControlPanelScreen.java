package io.github.exotria.cutaway.mc.client.ui;

import io.github.exotria.cutaway.core.room.OverlayFlag;
import io.github.exotria.cutaway.mc.client.ClientOverlayState;
import io.github.exotria.cutaway.mc.network.RoomActionPayload;
import io.github.exotria.cutaway.mc.network.RoomActionPayload.Action;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Non-pausing, Create-styled 2D Tabbed Control Panel Screen featuring compact auto-scaled buttons
 * (so full labels never truncate) and a live right-hand parchment explanation inspector for every
 * hovered button and tab.
 */
public final class CutawayControlPanelScreen extends Screen {

    private static final int TIMELINE_VISIBLE_ROWS = 4;

    private static final String[] TAB_HELP_TITLES = {
        "View & Proxy Positioning",
        "Tick Control & Diagnostics",
        "CAD Transforms & Selection",
        "Edit Timeline & Schematics"
    };

    private static final String[] TAB_HELP_BODIES = {
        "Switch projection modes (Compact, Stride 2, Deck Slice), adjust your personal Virtual Drafting Floor & Ceiling Clip, or shift the proxy sub-level to open air. Hover any button for details.",
        "Step redstone & Create kinetics while Sable physics stay frozen, run Allowlisted Dry-Run 1t checks, toggle Glue/Orphan/Belt/CoM overlays, or Auto-Glue floating blocks.",
        "Rotate, mirror, and align selections atomically without dropping container items. In Select mode: Right-Click toggles blocks additively; Shift+Right-Click sets 3D box corners.",
        "Inspect per-player edit history with world hover highlights, revert/redo individual teammate edits, export Create .nbt blueprints, or toggle a Schematic Ghost Overlay."
    };

    private final List<HelpButton> helpButtons = new ArrayList<>();
    private int activeTab = 0;
    private int timelineScrollOffset = 0;
    private int panelLeft;
    private int panelTop;
    private float animTicks = 0f;

    public CutawayControlPanelScreen() {
        this(0);
    }

    public CutawayControlPanelScreen(int initialTab) {
        super(Component.literal("Cutaway Control Panel"));
        this.activeTab = Math.max(0, Math.min(3, initialTab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        ClientOverlayState.setHoveredTimelineRow(null);
        super.onClose();
    }

    @Override
    protected void init() {
        this.panelLeft = (this.width - ControlPanelRenderer.PANEL_WIDTH) / 2;
        this.panelTop = (this.height - ControlPanelRenderer.PANEL_HEIGHT) / 2 + 8;
        rebuildTabWidgets();
    }

    public void onSnapshotUpdated() {
        if (this.minecraft != null && this.minecraft.screen == this) {
            rebuildTabWidgets();
        }
    }

    private void addHelpBtn(int x, int y, int w, int h, String label, String helpTitle, String helpBody, Button.OnPress onPress) {
        HelpButton btn = new HelpButton(x, y, w, h, Component.literal(label), helpTitle, helpBody, onPress);
        helpButtons.add(btn);
        addRenderableWidget(btn);
    }

    private void rebuildTabWidgets() {
        clearWidgets();
        helpButtons.clear();

        // Header close button (X)
        addHelpBtn(
            panelLeft + ControlPanelRenderer.PANEL_WIDTH - 26, panelTop + 6, 18, 18, "X",
            "Close Panel",
            "Closes the 2D Control Panel while keeping your active Cutaway room open.",
            b -> onClose()
        );

        // Persistent Footer: Personal Undo | Personal Redo | Close & Unfreeze Room
        int footerY = panelTop + ControlPanelRenderer.PANEL_HEIGHT - 25;
        addHelpBtn(
            panelLeft + 10, footerY, 126, 18, "Personal Undo",
            "Personal Undo",
            "Reverts your most recent edit in the shared room timeline without touching non-conflicting teammate edits.",
            b -> send(Action.PERSONAL_UNDO)
        );
        addHelpBtn(
            panelLeft + 140, footerY, 126, 18, "Personal Redo",
            "Personal Redo",
            "Re-applies your most recently undone edit if the affected blocks have not been modified since.",
            b -> send(Action.PERSONAL_REDO)
        );
        addHelpBtn(
            panelLeft + 270, footerY, 140, 18, "Close & Unfreeze Room",
            "Close & Unfreeze",
            "Collapses the Cutaway proxy sub-level cleanly, saves your seam preset, and restores live Sable physics on the contraption.",
            b -> {
                send(Action.COLLAPSE_ROOM);
                onClose();
            }
        );

        int bx = panelLeft + 12;
        int by = panelTop + 44;

        switch (activeTab) {
            case 0 -> buildViewTab(bx, by);
            case 1 -> buildTickDiagTab(bx, by);
            case 2 -> buildTransformTab(bx, by);
            case 3 -> buildTimelineTab(bx, by);
            default -> buildViewTab(bx, by);
        }
    }

    private void buildViewTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        addHelpBtn(bx, by, 64, 17, "Compact",
            "Compact + Seams",
            "1x1x1 contiguous layout. Best with the Seam Cut tool: aim near any block edge to push that half open along the intersection.",
            b -> send(Action.SET_VIEW_MODE_COMPACT));
        addHelpBtn(bx + 66, by, 64, 17, "Stride 2",
            "Global Stride 2",
            "Explodes every block to 2x2x2 spacing so you can inspect and edit dense internal wiring, shafts, and chests from any angle.",
            b -> send(Action.SET_VIEW_MODE_STRIDE2));
        addHelpBtn(bx + 132, by, 66, 17, "Deck Slice",
            "Deck Slice (1x2x1)",
            "Keeps horizontal floors solid while inserting 1-block vertical air gaps between every Y-layer—ideal for multi-deck ships.",
            b -> send(Action.SET_VIEW_MODE_DECK));
        addHelpBtn(bx + 200, by, 64, 17, "Reset Seams",
            "Reset All Seams",
            "Closes every custom seam cut and re-centers the proxy layout back to the base stride.",
            b -> send(Action.RESET_SEAMS));

        // Personal Virtual Drafting Floor controls
        String floorLabel = snap.hasDraftingFloor() ? "Drafting Floor: Y=" + snap.draftingFloorY() : "Drafting Floor: OFF";
        addHelpBtn(bx, by + 20, 134, 17, floorLabel,
            "Personal Drafting Floor",
            "Toggles a personal walkable invisible scaffold grid underneath the proxy room so you can stand and build in Survival without falling.",
            b -> send(Action.TOGGLE_DRAFTING_FLOOR));
        addHelpBtn(bx + 136, by + 20, 22, 17, "\u25B2",
            "Raise Drafting Floor",
            "Raises your personal Virtual Drafting Floor by +1 block.",
            b -> send(Action.FLOOR_UP));
        addHelpBtn(bx + 160, by + 20, 22, 17, "\u25BC",
            "Lower Drafting Floor",
            "Lowers your personal Virtual Drafting Floor by -1 block.",
            b -> send(Action.FLOOR_DOWN));
        addHelpBtn(bx + 186, by + 20, 78, 17, "Ping Twin",
            "Ping Twin Tracer",
            "Fires a bright tracer beam connecting your selected proxy block to its real twin on the original contraption.",
            b -> send(Action.PING_TWIN));

        // Personal Y-Ceiling Clip + View Filter
        String clipLabel = snap.hasCeilingClip() ? "Ceiling Clip: +" + snap.ceilingClipOffset() : "Ceiling Clip: OFF";
        addHelpBtn(bx, by + 40, 134, 17, clipLabel,
            "Personal Y-Ceiling Clip",
            "Visually hides proxy blocks above your floor + offset (client-only) so you can peer straight into lower decks.",
            b -> send(Action.TOGGLE_CEILING_CLIP));
        addHelpBtn(bx + 136, by + 40, 22, 17, "\u25B2",
            "Raise Ceiling Clip",
            "Increases your Y-Ceiling Clip height by +1 block.",
            b -> send(Action.CEILING_UP));
        addHelpBtn(bx + 160, by + 40, 22, 17, "\u25BC",
            "Lower Ceiling Clip",
            "Decreases your Y-Ceiling Clip height by -1 block.",
            b -> send(Action.CEILING_DOWN));
        addHelpBtn(bx + 186, by + 40, 78, 17, "Filter: " + snap.viewFilterLabel(),
            "View Filter",
            "Cycles between ALL blocks and MECHANICS_ONLY (hiding decorative hull blocks on your client to expose shafts and redstone).",
            b -> send(Action.CYCLE_VIEW_FILTER));

        // Shift Proxy Sub-Level Position (+/-4 blocks) & Auto Open-Space Relocate
        addHelpBtn(bx, by + 60, 30, 17, "-X",
            "Shift Proxy -X",
            "Moves the entire proxy sub-level 4 blocks West (-X). Use /cutaway move <dx> <dy> <dz> for exact offsets.",
            b -> send(Action.SHIFT_PROXY_NEG_X));
        addHelpBtn(bx + 32, by + 60, 30, 17, "+X",
            "Shift Proxy +X",
            "Moves the entire proxy sub-level 4 blocks East (+X).",
            b -> send(Action.SHIFT_PROXY_POS_X));
        addHelpBtn(bx + 64, by + 60, 30, 17, "-Y",
            "Shift Proxy -Y",
            "Moves the entire proxy sub-level 4 blocks Down (-Y).",
            b -> send(Action.SHIFT_PROXY_NEG_Y));
        addHelpBtn(bx + 96, by + 60, 30, 17, "+Y",
            "Shift Proxy +Y",
            "Moves the entire proxy sub-level 4 blocks Up (+Y) to clear hills or ground clutter.",
            b -> send(Action.SHIFT_PROXY_POS_Y));
        addHelpBtn(bx + 128, by + 60, 30, 17, "-Z",
            "Shift Proxy -Z",
            "Moves the entire proxy sub-level 4 blocks North (-Z).",
            b -> send(Action.SHIFT_PROXY_NEG_Z));
        addHelpBtn(bx + 160, by + 60, 30, 17, "+Z",
            "Shift Proxy +Z",
            "Moves the entire proxy sub-level 4 blocks South (+Z).",
            b -> send(Action.SHIFT_PROXY_POS_Z));
        addHelpBtn(bx + 192, by + 60, 72, 17, "Find Open Air",
            "Auto-Relocate to Open Air",
            "Sweeps all directions and altitudes around your contraption to move the proxy room into the nearest wide-open clear air space.",
            b -> send(Action.RELOCATE_PROXY_AUTO));

        // Clear Selection full-label button
        addHelpBtn(bx, by + 80, 130, 17, "Clear Selection",
            "Clear Selection",
            "Deselects all currently highlighted blocks and cancels any pending Box Corner 1 anchor.",
            b -> send(Action.CLEAR_SELECTION));
    }

    private void buildTickDiagTab(int bx, int by) {
        addHelpBtn(bx, by, 40, 17, "+1t",
            "Step +1 Tick",
            "Advances block entities and redstone inside the frozen contraption by exactly 1 tick while Sable physics remain locked.",
            b -> send(Action.STEP_TICK_1));
        addHelpBtn(bx + 42, by, 44, 17, "+10t",
            "Step +10 Ticks",
            "Advances redstone & Create kinetics by 10 ticks (0.5s) under locked physics, inserting a timeline tick barrier.",
            b -> send(Action.STEP_TICK_10));
        addHelpBtn(bx + 88, by, 76, 17, "Live Tick",
            "Toggle Live Locked Tick",
            "Runs contraption block entities & kinetics continuously while keeping the physics rigid body frozen in mid-air.",
            b -> send(Action.TOGGLE_LIVE_TICK));
        addHelpBtn(bx + 166, by, 98, 17, "Dry-Run 1t",
            "Allowlisted Dry-Run 1t",
            "Simulates 1 safe tick on allowlisted vanilla/Create blocks and flashes predicted state changes (amber) and skipped modded BEs (grey).",
            b -> send(Action.RUN_DRY_RUN_1T));

        addHelpBtn(bx, by + 20, 86, 17, "Support Check",
            "Support Check Overlay",
            "Toggles pulsing red warning boxes around blocks that would fail canSurvive() (torches, redstone, rails) once unfrozen.",
            b -> send(Action.TOGGLE_OVERLAY_SUPPORT));
        addHelpBtn(bx + 88, by + 20, 88, 17, "Glue & Orphans",
            "Glue & Orphan Overlay",
            "Highlights Create Super Glue / Honey Glue volumes in green and unglued orphan blocks in amber on both models.",
            b -> send(Action.TOGGLE_OVERLAY_GLUE));
        addHelpBtn(bx + 178, by + 20, 86, 17, "Connectors",
            "Belt & Chain Connectors",
            "Draws crisp cyan connector beams between Create Mechanical Belt endpoints across exploded stride or seam air gaps.",
            b -> send(Action.TOGGLE_OVERLAY_CONNECTORS));

        addHelpBtn(bx, by + 40, 130, 17, "Center of Mass",
            "Center of Mass Marker",
            "Renders synchronized 3D Center-of-Mass crosshairs on both the real contraption and proxy view to help balance airships.",
            b -> send(Action.TOGGLE_OVERLAY_COM));
        addHelpBtn(bx + 134, by + 40, 130, 17, "Auto-Glue Floating",
            "Recursive Auto-Glue",
            "Decomposes the contraption into minimal overlapping Honey/Super Glue boxes automatically so nothing falls off on unfreeze.",
            b -> send(Action.RUN_AUTO_GLUE));
    }

    private void buildTransformTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        addHelpBtn(bx, by, 64, 17, "Rotate Y +90\u00B0",
            "Rotate Y +90\u00B0 (CW)",
            "Atomically rotates the selected blocks 90 degrees clockwise around the Y axis without spilling chest or shulker contents.",
            b -> send(Action.ROTATE_SELECTION_Y_CW));
        addHelpBtn(bx + 66, by, 64, 17, "Rotate Y -90\u00B0",
            "Rotate Y -90\u00B0 (CCW)",
            "Atomically rotates the selected blocks 90 degrees counter-clockwise around the Y axis.",
            b -> send(Action.ROTATE_SELECTION_Y_CCW));
        addHelpBtn(bx + 132, by, 64, 17, "Pitch X +90\u00B0",
            "Pitch X +90\u00B0",
            "Rotates the selection 90 degrees around the X axis (warns if upright-only blocks cannot tilt).",
            b -> send(Action.ROTATE_SELECTION_X_CW));
        addHelpBtn(bx + 198, by, 66, 17, "Roll Z +90\u00B0",
            "Roll Z +90\u00B0",
            "Rotates the selection 90 degrees around the Z axis.",
            b -> send(Action.ROTATE_SELECTION_Z_CW));

        addHelpBtn(bx, by + 20, 64, 17, "Mirror X",
            "Mirror Across X",
            "Mirrors the selected blocks across their snapped X center plane, flipping facing properties automatically.",
            b -> send(Action.MIRROR_SELECTION_X));
        addHelpBtn(bx + 66, by + 20, 64, 17, "Mirror Z",
            "Mirror Across Z",
            "Mirrors the selected blocks across their snapped Z center plane.",
            b -> send(Action.MIRROR_SELECTION_Z));
        String pivotLabel = snap.useHingePivot() ? "Pivot: Hinge Edge" : "Pivot: Selection Center";
        addHelpBtn(bx + 132, by + 20, 132, 17, pivotLabel,
            "Rotation Pivot Mode",
            "Switches rotations between the center of your selection and the hinge edge facing you.",
            b -> send(Action.TOGGLE_HINGE_PIVOT));

        String symLabel = snap.symmetryEnabled() ? "Symmetry Plane: ON" : "Symmetry Plane: OFF";
        addHelpBtn(bx, by + 40, 130, 17, symLabel,
            "Live Symmetry Plane",
            "Toggles a personal mirror symmetry plane along the contraption's X centerline.",
            b -> send(Action.TOGGLE_SYMMETRY_PLANE));
        String dimLabel = snap.dimUnselected() ? "Dim Unselected: ON" : "Dim Unselected: OFF";
        addHelpBtn(bx + 134, by + 40, 130, 17, dimLabel,
            "Dim Unselected Blocks",
            "Visually dims unselected blocks on your client to spotlight the active selection.",
            b -> send(Action.TOGGLE_DIM_UNSELECTED));

        addHelpBtn(bx, by + 60, 86, 17, "Select Y-Slice",
            "Select Y-Slice",
            "Selects all non-air blocks sharing the Y layer of your current selection (or the lowest deck if nothing is selected).",
            b -> send(Action.SELECT_Y_SLICE));
        addHelpBtn(bx + 88, by + 60, 88, 17, "Select Connected",
            "Select Connected",
            "Flood-fills all 6-connected blocks matching your first selected block's type (up to 512 blocks).",
            b -> send(Action.SELECT_CONNECTED));
        addHelpBtn(bx + 178, by + 60, 86, 17, "Clear Selection",
            "Clear Selection",
            "Clears all selected blocks and resets any pending 2-corner box selection anchor.",
            b -> send(Action.CLEAR_SELECTION));
    }

    private void buildTimelineTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        List<RoomSnapshotPayload.TimelineRow> rows = snap.timelineRows();
        int maxScroll = Math.max(0, rows.size() - TIMELINE_VISIBLE_ROWS);
        timelineScrollOffset = Math.min(timelineScrollOffset, maxScroll);

        addHelpBtn(bx, by, 20, 17, "\u25B2",
            "Scroll Timeline Up",
            "Scrolls to newer entries in the shared room edit timeline.",
            b -> {
                if (timelineScrollOffset > 0) {
                    timelineScrollOffset--;
                    rebuildTabWidgets();
                }
            });
        addHelpBtn(bx + 22, by, 20, 17, "\u25BC",
            "Scroll Timeline Down",
            "Scrolls to older entries in the shared room edit timeline.",
            b -> {
                if (timelineScrollOffset < maxScroll) {
                    timelineScrollOffset++;
                    rebuildTabWidgets();
                }
            });
        addHelpBtn(bx + 46, by, 92, 17, "Export Blueprint",
            "Export Create Blueprint",
            "Saves a compact Create-compatible .nbt schematic snapshot of the real contraption to your schematics folder.",
            b -> send(Action.EXPORT_BLUEPRINT));
        addHelpBtn(bx + 140, by, 72, 17, "Load Overlay",
            "Load Schematic Overlay",
            "Loads the latest .nbt schematic and overlays missing blocks (cyan) and mismatched blocks (amber) on your proxy.",
            b -> send(Action.LOAD_LATEST_OVERLAY));
        addHelpBtn(bx + 214, by, 50, 17, "Clear",
            "Clear Schematic Overlay",
            "Removes the active Schematic Ghost Overlay from your client.",
            b -> send(Action.CLEAR_OVERLAY));

        int end = Math.min(rows.size(), timelineScrollOffset + TIMELINE_VISIBLE_ROWS);
        for (int idx = timelineScrollOffset; idx < end; idx++) {
            RoomSnapshotPayload.TimelineRow row = rows.get(idx);
            if ("TICK_BARRIER".equals(row.kind())) {
                continue;
            }
            int ry = by + 22 + (idx - timelineScrollOffset) * 24;
            if (row.canRevert()) {
                long id = row.entryId();
                addHelpBtn(bx + 210, ry, 54, 18, "Revert",
                    "Revert Edit #" + id,
                    "Safely reverts this specific timeline edit if no newer edits conflict with its footprint.",
                    b -> send(Action.REVERT_ENTRY, id));
            } else if (row.canRedo()) {
                long id = row.entryId();
                addHelpBtn(bx + 210, ry, 54, 18, "Redo",
                    "Redo Edit #" + id,
                    "Re-applies this previously reverted timeline edit.",
                    b -> send(Action.REDO_ENTRY, id));
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (activeTab == 3) {
            List<RoomSnapshotPayload.TimelineRow> rows = ClientOverlayState.latestSnapshot().timelineRows();
            int maxScroll = Math.max(0, rows.size() - TIMELINE_VISIBLE_ROWS);
            int next = Math.max(0, Math.min(maxScroll, timelineScrollOffset + (scrollY > 0 ? -1 : 1)));
            if (next != timelineScrollOffset) {
                timelineScrollOffset = next;
                rebuildTabWidgets();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int hoveredTab = findHoveredTab((int) mouseX, (int) mouseY);
        if (hoveredTab >= 0) {
            if (activeTab != hoveredTab) {
                activeTab = hoveredTab;
                ClientOverlayState.setHoveredTimelineRow(null);
                rebuildTabWidgets();
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private int findHoveredTab(int mouseX, int mouseY) {
        int tabWidth = (ControlPanelRenderer.PANEL_WIDTH - 24) / 4;
        int ty = panelTop - ControlPanelRenderer.TAB_HEIGHT + 2;
        if (mouseY >= ty && mouseY <= panelTop + 2) {
            for (int i = 0; i < 4; i++) {
                int tx = panelLeft + 12 + i * tabWidth;
                if (mouseX >= tx && mouseX <= tx + tabWidth - 2) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(graphics);

        RoomSnapshotPayload snapshot = ClientOverlayState.latestSnapshot();
        ControlPanelRenderer.renderPanelChrome(graphics, this.font, panelLeft, panelTop, activeTab, snapshot, animTicks);

        int innerX = panelLeft + 12;
        int innerY = panelTop + 34;
        int colW = ControlPanelRenderer.CONTROLS_WIDTH;
        RoomSnapshotPayload.TimelineRow newHovered = null;

        if (activeTab == 0) {
            ControlPanelRenderer.drawScaledString(
                graphics, font,
                "View Modes, Drafting Floor & Proxy Offset (Seams: " + snapshot.openSeamsCount() + ")",
                innerX, innerY, colW, 0xFFE8F4FF, 0.90f
            );
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 146, colW, 34,
                "Selected: " + snapshot.selectedRealCoords().size()
                    + " | Warnings: " + snapshot.invalidRealCoords().size()
                    + " | Open Seams: " + snapshot.openSeamsCount());
            ControlPanelRenderer.drawScaledString(
                graphics, font,
                "Seam Cut: Click block edge to push that half; Shift+Click to close.",
                innerX + 5, panelTop + 162, colW - 10, 0xFF6B4E23, 0.80f
            );
        } else if (activeTab == 1) {
            ControlPanelRenderer.drawScaledString(
                graphics, font, "Tick Control, Dry-Run & Auto-Glue",
                innerX, innerY, colW, 0xFFE8F4FF, 0.90f
            );
            int mask = snapshot.overlayMask();
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 2, panelTop + 108, (mask & (1 << OverlayFlag.SUPPORT_CHECK.ordinal())) != 0);
            graphics.drawString(font, "Support", innerX + 14, panelTop + 109, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 68, panelTop + 108, (mask & (1 << OverlayFlag.GLUE_ORPHANS.ordinal())) != 0);
            graphics.drawString(font, "Glue", innerX + 80, panelTop + 109, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 120, panelTop + 108, (mask & (1 << OverlayFlag.CONNECTORS.ordinal())) != 0);
            graphics.drawString(font, "Belts", innerX + 132, panelTop + 109, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 176, panelTop + 108, (mask & (1 << OverlayFlag.COM_MARKER.ordinal())) != 0);
            graphics.drawString(font, "CoM", innerX + 188, panelTop + 109, 0xFFE8F4FF, false);

            String massLift = String.format("Mass: %.1f | Est. Lift: %.1f | Orphans: %d",
                snapshot.totalMass(), snapshot.estimatedLift(), snapshot.orphanRealCoords().size());
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 124, colW, 56, massLift);
            String bomText = snapshot.bomSummaryLines().isEmpty()
                ? "Selection BOM: (select blocks to inspect materials)"
                : "BOM: " + String.join(", ", snapshot.bomSummaryLines());
            ControlPanelRenderer.drawScaledString(graphics, font, bomText, innerX + 5, panelTop + 142, colW - 10, 0xFF3A2812, 0.80f);
            ControlPanelRenderer.drawScaledString(
                graphics, font,
                "Tip: Right-Click floating build with Recursive Honey Glue.",
                innerX + 5, panelTop + 158, colW - 10, 0xFF6B4E23, 0.80f
            );
        } else if (activeTab == 2) {
            ControlPanelRenderer.drawScaledString(
                graphics, font,
                "CAD Transforms, Pivot & Selection (" + snapshot.selectedRealCoords().size() + " selected)",
                innerX, innerY, colW, 0xFFE8F4FF, 0.90f
            );
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 146, colW, 34,
                "Select Mode: Click toggle block | Shift+Click Box Corners");
            ControlPanelRenderer.drawScaledString(
                graphics, font,
                "Transform Mode: Click Push | Shift+Click Pull",
                innerX + 5, panelTop + 162, colW - 10, 0xFF6B4E23, 0.80f
            );
        } else if (activeTab == 3) {
            List<RoomSnapshotPayload.TimelineRow> rows = snapshot.timelineRows();
            ControlPanelRenderer.drawScaledString(
                graphics, font, "Edit Timeline (" + rows.size() + " entries)",
                innerX, innerY, colW, 0xFFE8F4FF, 0.90f
            );
            if (rows.isEmpty()) {
                graphics.drawString(font, "No edits recorded in this session yet.", innerX, panelTop + 74, 0xFFB0C8E0, false);
            } else {
                int end = Math.min(rows.size(), timelineScrollOffset + TIMELINE_VISIBLE_ROWS);
                for (int idx = timelineScrollOffset; idx < end; idx++) {
                    RoomSnapshotPayload.TimelineRow r = rows.get(idx);
                    int ry = panelTop + 66 + (idx - timelineScrollOffset) * 24;
                    boolean hovered = mouseX >= innerX && mouseX <= innerX + 206 && mouseY >= ry && mouseY <= ry + 20;
                    if (hovered) {
                        newHovered = r;
                    }
                    if ("TICK_BARRIER".equals(r.kind())) {
                        graphics.fill(innerX, ry + 8, innerX + colW, ry + 10, 0xAAFF9A2E);
                        graphics.drawCenteredString(font, "\u2014 " + r.summary() + " \u2014", innerX + colW / 2, ry + 5, 0xFFFFC978);
                        continue;
                    }
                    boolean reverted = "REVERTED".equals(r.state());
                    int bg = hovered ? 0xCC355C85 : (reverted ? 0x55222C3A : 0x88243E5C);
                    graphics.fill(innerX, ry, innerX + 206, ry + 20, bg);
                    graphics.fill(innerX, ry, innerX + 3, ry + 20, 0xFF000000 | r.actorColor());
                    String line = r.actorName() + ": " + r.summary();
                    ControlPanelRenderer.drawScaledString(
                        graphics, font, line, innerX + 6, ry + 2, 196,
                        reverted ? 0xFF99AABB : 0xFFFFFFFF, 0.85f
                    );
                    String badge = reverted && !r.revertedBy().isEmpty()
                        ? "Reverted by " + r.revertedBy()
                        : r.state();
                    ControlPanelRenderer.drawScaledString(
                        graphics, font, badge, innerX + 6, ry + 11, 196, 0xFFFFC978, 0.78f
                    );
                }
            }
        }

        // Right-hand hover explanation inspector card
        String helpTitle = TAB_HELP_TITLES[activeTab];
        String helpBody = TAB_HELP_BODIES[activeTab];

        int hoveredTab = findHoveredTab(mouseX, mouseY);
        if (hoveredTab >= 0) {
            helpTitle = TAB_HELP_TITLES[hoveredTab];
            helpBody = TAB_HELP_BODIES[hoveredTab];
        } else if (newHovered != null) {
            helpTitle = "Timeline Entry #" + newHovered.entryId();
            helpBody = newHovered.actorName() + " \u2014 " + newHovered.summary()
                + " (" + newHovered.state() + "). Affected blocks are highlighted in-world while hovering this row.";
        } else {
            for (HelpButton btn : helpButtons) {
                if (btn.isMouseOver(mouseX, mouseY)) {
                    helpTitle = btn.helpTitle;
                    helpBody = btn.helpBody;
                    break;
                }
            }
        }

        ControlPanelRenderer.drawInspectorCard(
            graphics, font,
            panelLeft + ControlPanelRenderer.HELP_X_OFFSET,
            panelTop + 34,
            ControlPanelRenderer.HELP_WIDTH,
            146,
            helpTitle,
            helpBody
        );

        ClientOverlayState.setHoveredTimelineRow(newHovered);
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.animTicks += partialTick;
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void send(Action action) {
        send(action, 0L);
    }

    private void send(Action action, long param) {
        PacketDistributor.sendToServer(new RoomActionPayload(action, param));
    }

    /**
     * Compact button that automatically scales down its label font when needed so full descriptive
     * button names always fit cleanly inside the button without awkward abbreviations.
     */
    private static final class HelpButton extends Button {
        final String helpTitle;
        final String helpBody;

        HelpButton(int x, int y, int w, int h, Component message, String helpTitle, String helpBody, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.helpTitle = helpTitle;
            this.helpBody = helpBody;
        }

        @Override
        public void renderString(@NotNull GuiGraphics graphics, @NotNull Font font, int color) {
            String text = this.getMessage().getString();
            int rawW = font.width(text);
            int maxW = Math.max(8, this.getWidth() - 6);
            float scale = rawW > maxW ? Math.max(0.60f, (float) maxW / (float) rawW) : 1.0f;
            float scaledW = rawW * scale;
            float scaledH = font.lineHeight * scale;
            float drawX = this.getX() + (this.getWidth() - scaledW) / 2.0f;
            float drawY = this.getY() + (this.getHeight() - scaledH) / 2.0f + 0.5f;

            graphics.pose().pushPose();
            graphics.pose().translate(drawX, drawY, 0.0f);
            graphics.pose().scale(scale, scale, 1.0f);
            graphics.drawString(font, text, 0, 0, color, true);
            graphics.pose().popPose();
        }
    }
}
