package io.github.exotria.cutaway.mc.client.ui;

import io.github.exotria.cutaway.core.room.OverlayFlag;
import io.github.exotria.cutaway.mc.client.ClientOverlayState;
import io.github.exotria.cutaway.mc.network.RoomActionPayload;
import io.github.exotria.cutaway.mc.network.RoomActionPayload.Action;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Non-pausing, Create-styled 2D Tabbed Control Panel Screen (Design Doc Section 4 / Milestone 3).
 * Features Drafting Floor, Y-Ceiling Clip, View Filters, X/Y/Z Rotation, Center/Hinge Pivot,
 * Live Symmetry, Scrollable Edit Timeline with Hover-to-Highlight + Arrows, and Blueprint Export.
 */
public final class CutawayControlPanelScreen extends Screen {

    private static final int TIMELINE_VISIBLE_ROWS = 4;

    private int activeTab = 0;
    private int timelineScrollOffset = 0;
    private int panelLeft;
    private int panelTop;
    private float animTicks = 0f;

    public CutawayControlPanelScreen() {
        super(Component.literal("Cutaway Control Panel"));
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

    private void rebuildTabWidgets() {
        clearWidgets();

        // Header close button (X)
        addRenderableWidget(Button.builder(Component.literal("X"), b -> onClose())
            .bounds(panelLeft + ControlPanelRenderer.PANEL_WIDTH - 26, panelTop + 6, 18, 18)
            .build());

        // Persistent Footer: Personal Undo | Personal Redo | Close & Unfreeze Room
        int footerY = panelTop + ControlPanelRenderer.PANEL_HEIGHT - 25;
        addRenderableWidget(Button.builder(Component.literal("Personal Undo"), b -> send(Action.PERSONAL_UNDO))
            .bounds(panelLeft + 10, footerY, 88, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Personal Redo"), b -> send(Action.PERSONAL_REDO))
            .bounds(panelLeft + 102, footerY, 88, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Close & Unfreeze"), b -> {
            send(Action.COLLAPSE_ROOM);
            onClose();
        }).bounds(panelLeft + 194, footerY, 108, 18).build());

        int bx = panelLeft + 16;
        int by = panelTop + 46;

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
        addRenderableWidget(Button.builder(Component.literal("Compact"), b -> send(Action.SET_VIEW_MODE_COMPACT))
            .bounds(bx, by, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Stride 2"), b -> send(Action.SET_VIEW_MODE_STRIDE2))
            .bounds(bx + 74, by, 70, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Deck Slice"), b -> send(Action.SET_VIEW_MODE_DECK))
            .bounds(bx + 148, by, 72, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Reset"), b -> send(Action.RESET_SEAMS))
            .bounds(bx + 224, by, 56, 18).build());

        // Personal Virtual Drafting Floor controls
        String floorLabel = snap.hasDraftingFloor() ? "Floor: Y=" + snap.draftingFloorY() : "Drafting Floor: OFF";
        addRenderableWidget(Button.builder(Component.literal(floorLabel), b -> send(Action.TOGGLE_DRAFTING_FLOOR))
            .bounds(bx, by + 22, 152, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25B2"), b -> send(Action.FLOOR_UP))
            .bounds(bx + 156, by + 22, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25BC"), b -> send(Action.FLOOR_DOWN))
            .bounds(bx + 184, by + 22, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Ping"), b -> send(Action.PING_TWIN))
            .bounds(bx + 214, by + 22, 66, 18).build());

        // Personal Y-Ceiling Clip + Filter + Clear Selection
        String clipLabel = snap.hasCeilingClip() ? "Clip: +" + snap.ceilingClipOffset() : "Ceiling Clip: OFF";
        addRenderableWidget(Button.builder(Component.literal(clipLabel), b -> send(Action.TOGGLE_CEILING_CLIP))
            .bounds(bx, by + 44, 108, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25B2"), b -> send(Action.CEILING_UP))
            .bounds(bx + 110, by + 44, 20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("\u25BC"), b -> send(Action.CEILING_DOWN))
            .bounds(bx + 132, by + 44, 20, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Filter:" + snap.viewFilterLabel()), b -> send(Action.CYCLE_VIEW_FILTER))
            .bounds(bx + 156, by + 44, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Clear Sel"), b -> send(Action.CLEAR_SELECTION))
            .bounds(bx + 226, by + 44, 54, 18).build());

        // Shift Proxy Sub-Level Position (+/-4 blocks) & Auto Open-Space Relocate
        addRenderableWidget(Button.builder(Component.literal("-X"), b -> send(Action.SHIFT_PROXY_NEG_X))
            .bounds(bx, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+X"), b -> send(Action.SHIFT_PROXY_POS_X))
            .bounds(bx + 38, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("-Y"), b -> send(Action.SHIFT_PROXY_NEG_Y))
            .bounds(bx + 76, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+Y"), b -> send(Action.SHIFT_PROXY_POS_Y))
            .bounds(bx + 114, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("-Z"), b -> send(Action.SHIFT_PROXY_NEG_Z))
            .bounds(bx + 152, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+Z"), b -> send(Action.SHIFT_PROXY_POS_Z))
            .bounds(bx + 190, by + 66, 36, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Open Air"), b -> send(Action.RELOCATE_PROXY_AUTO))
            .bounds(bx + 228, by + 66, 52, 18).build());
    }

    private void buildTickDiagTab(int bx, int by) {
        addRenderableWidget(Button.builder(Component.literal("+1t"), b -> send(Action.STEP_TICK_1))
            .bounds(bx, by, 42, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+10t"), b -> send(Action.STEP_TICK_10))
            .bounds(bx + 46, by, 46, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Live Tick"), b -> send(Action.TOGGLE_LIVE_TICK))
            .bounds(bx + 96, by, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Dry-Run 1t"), b -> send(Action.RUN_DRY_RUN_1T))
            .bounds(bx + 168, by, 112, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Support Check"), b -> send(Action.TOGGLE_OVERLAY_SUPPORT))
            .bounds(bx, by + 24, 92, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Glue / Orphans"), b -> send(Action.TOGGLE_OVERLAY_GLUE))
            .bounds(bx + 96, by + 24, 92, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Connectors"), b -> send(Action.TOGGLE_OVERLAY_CONNECTORS))
            .bounds(bx + 192, by + 24, 88, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Center of Mass"), b -> send(Action.TOGGLE_OVERLAY_COM))
            .bounds(bx, by + 48, 136, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Auto-Glue Floating"), b -> send(Action.RUN_AUTO_GLUE))
            .bounds(bx + 144, by + 48, 136, 18).build());
    }

    private void buildTransformTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        addRenderableWidget(Button.builder(Component.literal("Rot Y +90\u00B0"), b -> send(Action.ROTATE_SELECTION_Y_CW))
            .bounds(bx, by, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Rot Y -90\u00B0"), b -> send(Action.ROTATE_SELECTION_Y_CCW))
            .bounds(bx + 72, by, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Pitch X +90\u00B0"), b -> send(Action.ROTATE_SELECTION_X_CW))
            .bounds(bx + 144, by, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Roll Z +90\u00B0"), b -> send(Action.ROTATE_SELECTION_Z_CW))
            .bounds(bx + 216, by, 64, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Mirror X"), b -> send(Action.MIRROR_SELECTION_X))
            .bounds(bx, by + 24, 68, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Mirror Z"), b -> send(Action.MIRROR_SELECTION_Z))
            .bounds(bx + 72, by + 24, 68, 18).build());
        String pivotLabel = snap.useHingePivot() ? "Pivot: Hinge" : "Pivot: Center";
        addRenderableWidget(Button.builder(Component.literal(pivotLabel), b -> send(Action.TOGGLE_HINGE_PIVOT))
            .bounds(bx + 144, by + 24, 136, 18).build());

        String symLabel = snap.symmetryEnabled() ? "Symmetry: ON" : "Symmetry: OFF";
        addRenderableWidget(Button.builder(Component.literal(symLabel), b -> send(Action.TOGGLE_SYMMETRY_PLANE))
            .bounds(bx, by + 48, 136, 18).build());
        String dimLabel = snap.dimUnselected() ? "Dim Unsel: ON" : "Dim Unsel: OFF";
        addRenderableWidget(Button.builder(Component.literal(dimLabel), b -> send(Action.TOGGLE_DIM_UNSELECTED))
            .bounds(bx + 144, by + 48, 136, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Select Y-Slice"), b -> send(Action.SELECT_Y_SLICE))
            .bounds(bx, by + 74, 136, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Select Connected"), b -> send(Action.SELECT_CONNECTED))
            .bounds(bx + 144, by + 74, 136, 18).build());
    }

    private void buildTimelineTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        List<RoomSnapshotPayload.TimelineRow> rows = snap.timelineRows();
        int maxScroll = Math.max(0, rows.size() - TIMELINE_VISIBLE_ROWS);
        timelineScrollOffset = Math.min(timelineScrollOffset, maxScroll);

        // Top controls: Scroll Up/Down + Export Blueprint (.nbt) + Load/Clear Schematic Overlay
        addRenderableWidget(Button.builder(Component.literal("\u25B2"), b -> {
            if (timelineScrollOffset > 0) {
                timelineScrollOffset--;
                rebuildTabWidgets();
            }
        }).bounds(bx, by - 4, 20, 16).build());
        addRenderableWidget(Button.builder(Component.literal("\u25BC"), b -> {
            if (timelineScrollOffset < maxScroll) {
                timelineScrollOffset++;
                rebuildTabWidgets();
            }
        }).bounds(bx + 22, by - 4, 20, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Export .nbt"), b -> send(Action.EXPORT_BLUEPRINT))
            .bounds(bx + 128, by - 4, 72, 16).build());
        boolean hasOverlay = ClientOverlayState.schematicOverlay().active();
        addRenderableWidget(Button.builder(
            Component.literal(hasOverlay ? "Clear Ov." : "Load Ov."),
            b -> send(hasOverlay ? Action.CLEAR_OVERLAY : Action.LOAD_LATEST_OVERLAY)
        ).bounds(bx + 204, by - 4, 76, 16).build());

        int end = Math.min(rows.size(), timelineScrollOffset + TIMELINE_VISIBLE_ROWS);
        for (int idx = timelineScrollOffset; idx < end; idx++) {
            RoomSnapshotPayload.TimelineRow row = rows.get(idx);
            int ry = by + 18 + (idx - timelineScrollOffset) * 24;
            if (row.canRevert()) {
                long id = row.entryId();
                addRenderableWidget(Button.builder(Component.literal("Revert"), b -> send(Action.REVERT_ENTRY, id))
                    .bounds(bx + 226, ry, 54, 18).build());
            } else if (row.canRedo()) {
                long id = row.entryId();
                addRenderableWidget(Button.builder(Component.literal("Redo"), b -> send(Action.REDO_ENTRY, id))
                    .bounds(bx + 226, ry, 54, 18).build());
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
        int tabWidth = (ControlPanelRenderer.PANEL_WIDTH - 24) / 4;
        int ty = panelTop - ControlPanelRenderer.TAB_HEIGHT + 2;
        if (mouseY >= ty && mouseY <= panelTop + 2) {
            for (int i = 0; i < 4; i++) {
                int tx = panelLeft + 12 + i * tabWidth;
                if (mouseX >= tx && mouseX <= tx + tabWidth - 2) {
                    if (activeTab != i) {
                        activeTab = i;
                        ClientOverlayState.setHoveredTimelineRow(null);
                        rebuildTabWidgets();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(graphics);

        RoomSnapshotPayload snapshot = ClientOverlayState.latestSnapshot();
        ControlPanelRenderer.renderPanelChrome(graphics, this.font, panelLeft, panelTop, activeTab, snapshot, animTicks);

        int innerX = panelLeft + 16;
        int innerY = panelTop + 36;
        RoomSnapshotPayload.TimelineRow newHovered = null;

        if (activeTab == 0) {
            graphics.drawString(font, "View Modes, Personal Floor & Cutaways (Seams: " + snapshot.openSeamsCount() + ")", innerX, innerY, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 144, 280, 32,
                "Selection: " + snapshot.selectedRealCoords().size() + " | Warnings: " + snapshot.invalidRealCoords().size());
        } else if (activeTab == 1) {
            graphics.drawString(font, "Tick Control, Dry-Run & Auto-Glue", innerX, innerY, 0xFFE8F4FF, false);
            int mask = snapshot.overlayMask();
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 2, panelTop + 118, (mask & (1 << OverlayFlag.SUPPORT_CHECK.ordinal())) != 0);
            graphics.drawString(font, "Support", innerX + 14, panelTop + 119, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 70, panelTop + 118, (mask & (1 << OverlayFlag.GLUE_ORPHANS.ordinal())) != 0);
            graphics.drawString(font, "Glue", innerX + 82, panelTop + 119, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 124, panelTop + 118, (mask & (1 << OverlayFlag.CONNECTORS.ordinal())) != 0);
            graphics.drawString(font, "Belts", innerX + 136, panelTop + 119, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 182, panelTop + 118, (mask & (1 << OverlayFlag.COM_MARKER.ordinal())) != 0);
            graphics.drawString(font, "CoM", innerX + 194, panelTop + 119, 0xFFE8F4FF, false);

            String massLift = String.format("Mass: %.1f | Est. Lift: %.1f | Orphans: %d",
                snapshot.totalMass(), snapshot.estimatedLift(), snapshot.orphanRealCoords().size());
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 134, 280, 42, massLift);
            String bomText = snapshot.bomSummaryLines().isEmpty()
                ? "BOM: (empty)"
                : "BOM: " + String.join(", ", snapshot.bomSummaryLines());
            if (bomText.length() > 44) bomText = bomText.substring(0, 43) + "\u2026";
            graphics.drawString(font, bomText, innerX + 6, panelTop + 150, 0xFF3A2812, false);
            graphics.drawString(font, "Tip: Right-Click floating build with Recursive Honey Glue", innerX + 6, panelTop + 162, 0xFF6B4E23, false);
        } else if (activeTab == 2) {
            graphics.drawString(font, "CAD Transforms, Pivot & Selection Tools (" + snapshot.selectedRealCoords().size() + " sel)", innerX, innerY, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 144, 280, 32,
                "Select: Click toggle | Shift+Click Box Corners");
            graphics.drawString(font, "Transform: Click Push | Shift+Click Pull", innerX + 6, panelTop + 160, 0xFF6B4E23, false);
        } else if (activeTab == 3) {
            List<RoomSnapshotPayload.TimelineRow> rows = snapshot.timelineRows();
            graphics.drawString(font, "Edit Timeline (" + rows.size() + ")", innerX + 54, innerY + 10, 0xFFE8F4FF, false);
            if (rows.isEmpty()) {
                graphics.drawString(font, "No edits recorded in this session yet.", innerX, panelTop + 72, 0xFFB0C8E0, false);
            } else {
                int end = Math.min(rows.size(), timelineScrollOffset + TIMELINE_VISIBLE_ROWS);
                for (int idx = timelineScrollOffset; idx < end; idx++) {
                    RoomSnapshotPayload.TimelineRow r = rows.get(idx);
                    int ry = panelTop + 64 + (idx - timelineScrollOffset) * 24;
                    boolean hovered = mouseX >= innerX && mouseX <= innerX + 222 && mouseY >= ry && mouseY <= ry + 20;
                    if (hovered) {
                        newHovered = r;
                    }
                    if ("TICK_BARRIER".equals(r.kind())) {
                        graphics.fill(innerX, ry + 8, innerX + 280, ry + 10, 0xAAFF9A2E);
                        graphics.drawCenteredString(font, "\u2014 " + r.summary() + " \u2014", innerX + 140, ry + 5, 0xFFFFC978);
                        continue;
                    }
                    boolean reverted = "REVERTED".equals(r.state());
                    int bg = hovered ? 0xCC355C85 : (reverted ? 0x55222C3A : 0x88243E5C);
                    graphics.fill(innerX, ry, innerX + 222, ry + 20, bg);
                    graphics.fill(innerX, ry, innerX + 3, ry + 20, 0xFF000000 | r.actorColor());
                    String line = r.actorName() + ": " + r.summary();
                    if (line.length() > 34) line = line.substring(0, 33) + "\u2026";
                    graphics.drawString(font, line, innerX + 6, ry + 2, reverted ? 0xFF99AABB : 0xFFFFFFFF, false);
                    String badge = reverted && !r.revertedBy().isEmpty()
                        ? "Reverted by " + r.revertedBy()
                        : r.state();
                    graphics.drawString(font, badge, innerX + 6, ry + 11, 0xFFFFC978, false);
                }
            }
        }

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
}
