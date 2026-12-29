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
 * Non-pausing, Create-styled 2D Tabbed Control Panel Screen (Design Doc Section 4).
 * Opened via a Drafting Console block or the Drafting Multitool's radial wheel.
 */
public final class CutawayControlPanelScreen extends Screen {

    private int activeTab = 0;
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
            .bounds(panelLeft + 10, footerY, 88, 18)
            .build());
        addRenderableWidget(Button.builder(Component.literal("Personal Redo"), b -> send(Action.PERSONAL_REDO))
            .bounds(panelLeft + 102, footerY, 88, 18)
            .build());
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
        addRenderableWidget(Button.builder(Component.literal("Compact + Seams"), b -> send(Action.SET_VIEW_MODE_COMPACT))
            .bounds(bx, by, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Global Stride 2"), b -> send(Action.SET_VIEW_MODE_STRIDE2))
            .bounds(bx + 96, by, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Deck Slice"), b -> send(Action.SET_VIEW_MODE_DECK))
            .bounds(bx + 192, by, 88, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Reset All Seams"), b -> send(Action.RESET_SEAMS))
            .bounds(bx, by + 28, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear Selection"), b -> send(Action.CLEAR_SELECTION))
            .bounds(bx + 144, by + 28, 136, 20).build());
    }

    private void buildTickDiagTab(int bx, int by) {
        addRenderableWidget(Button.builder(Component.literal("+1t Step"), b -> send(Action.STEP_TICK_1))
            .bounds(bx, by, 86, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+10t Step"), b -> send(Action.STEP_TICK_10))
            .bounds(bx + 92, by, 86, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Live Tick"), b -> send(Action.TOGGLE_LIVE_TICK))
            .bounds(bx + 184, by, 96, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Support Warnings"), b -> send(Action.TOGGLE_OVERLAY_SUPPORT))
            .bounds(bx, by + 32, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Super Glue / Orphans"), b -> send(Action.TOGGLE_OVERLAY_GLUE))
            .bounds(bx + 144, by + 32, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Belt / Chain Beams"), b -> send(Action.TOGGLE_OVERLAY_CONNECTORS))
            .bounds(bx, by + 58, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Center of Mass"), b -> send(Action.TOGGLE_OVERLAY_COM))
            .bounds(bx + 144, by + 58, 136, 20).build());
    }

    private void buildTransformTab(int bx, int by) {
        addRenderableWidget(Button.builder(Component.literal("Rotate Y +90\u00B0"), b -> send(Action.ROTATE_SELECTION_Y_CW))
            .bounds(bx, by, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Rotate Y -90\u00B0"), b -> send(Action.ROTATE_SELECTION_Y_CCW))
            .bounds(bx + 144, by, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mirror Across X"), b -> send(Action.MIRROR_SELECTION_X))
            .bounds(bx, by + 28, 136, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mirror Across Z"), b -> send(Action.MIRROR_SELECTION_Z))
            .bounds(bx + 144, by + 28, 136, 20).build());
    }

    private void buildTimelineTab(int bx, int by) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        List<RoomSnapshotPayload.TimelineRow> rows = snap.timelineRows();
        int maxRows = Math.min(5, rows.size());
        for (int i = 0; i < maxRows; i++) {
            RoomSnapshotPayload.TimelineRow row = rows.get(i);
            int ry = by + i * 24;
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
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Handle clicks on the 4 brass folder tabs along the top edge
        int tabWidth = (ControlPanelRenderer.PANEL_WIDTH - 24) / 4;
        int ty = panelTop - ControlPanelRenderer.TAB_HEIGHT + 2;
        if (mouseY >= ty && mouseY <= panelTop + 2) {
            for (int i = 0; i < 4; i++) {
                int tx = panelLeft + 12 + i * tabWidth;
                if (mouseX >= tx && mouseX <= tx + tabWidth - 2) {
                    if (activeTab != i) {
                        activeTab = i;
                        rebuildTabWidgets();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.animTicks += partialTick;
        renderTransparentBackground(graphics);

        RoomSnapshotPayload snapshot = ClientOverlayState.latestSnapshot();
        ControlPanelRenderer.renderPanelChrome(graphics, this.font, panelLeft, panelTop, activeTab, snapshot, animTicks);

        int innerX = panelLeft + 16;
        int innerY = panelTop + 36;
        if (activeTab == 0) {
            graphics.drawString(font, "View Stride & Seams (Open Seams: " + snapshot.openSeamsCount() + ")", innerX, innerY, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 106, 280, 62,
                "Active Selection: " + snapshot.selectedRealCoords().size() + " block(s)");
            graphics.drawString(font, "Support Warnings: " + snapshot.invalidRealCoords().size() + " block(s)", innerX + 6, panelTop + 124, 0xFF8C1D18, false);
            graphics.drawString(font, "Tip: Use Multitool Radial Wheel to switch modes.", innerX + 6, panelTop + 142, 0xFF4A3820, false);
        } else if (activeTab == 1) {
            graphics.drawString(font, "Locked-Physics Tick Control & Live Overlays", innerX, innerY, 0xFFE8F4FF, false);
            int mask = snapshot.overlayMask();
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 2, panelTop + 138, (mask & (1 << OverlayFlag.SUPPORT_CHECK.ordinal())) != 0);
            graphics.drawString(font, "Red Support Check", innerX + 16, panelTop + 139, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawToggleIndicator(graphics, innerX + 144, panelTop + 138, (mask & (1 << OverlayFlag.GLUE_ORPHANS.ordinal())) != 0);
            graphics.drawString(font, "Glue & Orphans", innerX + 158, panelTop + 139, 0xFFE8F4FF, false);
        } else if (activeTab == 2) {
            graphics.drawString(font, "Atomic Selection Transforms (1-to-1 Survival Safe)", innerX, innerY, 0xFFE8F4FF, false);
            ControlPanelRenderer.drawParchmentSection(graphics, font, innerX, panelTop + 106, 280, 62,
                "Selected: " + snapshot.selectedRealCoords().size() + " block(s)");
            graphics.drawString(font, "Right-Click face in Transform mode: Push (-face)", innerX + 6, panelTop + 124, 0xFF3A2812, false);
            graphics.drawString(font, "Shift+Right-Click face: Pull (+face)", innerX + 6, panelTop + 138, 0xFF3A2812, false);
        } else if (activeTab == 3) {
            graphics.drawString(font, "Unified Edit Timeline (Symmetric Undo/Redo)", innerX, innerY, 0xFFE8F4FF, false);
            List<RoomSnapshotPayload.TimelineRow> rows = snapshot.timelineRows();
            if (rows.isEmpty()) {
                graphics.drawString(font, "No edits recorded in this session yet.", innerX, panelTop + 56, 0xFFB0C8E0, false);
            } else {
                int maxRows = Math.min(5, rows.size());
                for (int i = 0; i < maxRows; i++) {
                    RoomSnapshotPayload.TimelineRow r = rows.get(i);
                    int ry = panelTop + 46 + i * 24;
                    boolean reverted = "REVERTED".equals(r.state());
                    int bg = reverted ? 0x55222C3A : 0x88243E5C;
                    graphics.fill(innerX, ry, innerX + 222, ry + 20, bg);
                    graphics.fill(innerX, ry, innerX + 3, ry + 20, 0xFF000000 | r.actorColor());
                    String line = r.actorName() + ": " + r.summary();
                    if (line.length() > 34) line = line.substring(0, 33) + "\u2026";
                    graphics.drawString(font, line, innerX + 6, ry + 3, reverted ? 0xFF99AABB : 0xFFFFFFFF, false);
                    String badge = reverted && !r.revertedBy().isEmpty()
                        ? "Reverted by " + r.revertedBy()
                        : r.state();
                    graphics.drawString(font, badge, innerX + 6, ry + 12, 0xFFFFC978, false);
                }
            }
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void send(Action action) {
        send(action, 0L);
    }

    private void send(Action action, long param) {
        PacketDistributor.sendToServer(new RoomActionPayload(action, param));
    }
}
