package io.github.exotria.cutaway.mc.client.ui;

import io.github.exotria.cutaway.mc.item.MultitoolMode;
import io.github.exotria.cutaway.mc.network.RoomActionPayload;
import io.github.exotria.cutaway.mc.network.SetMultitoolModePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

/**
 * Create-style radial mode selector for the single zero-durability Drafting Multitool
 * (Design Doc Section 3A). Places {@code Open Console} at top-center for zero-misfire access.
 */
public final class MultitoolRadialScreen extends Screen {

    private static final int DEFAULT_RADIUS_X = 122;
    private static final int DEFAULT_RADIUS_Y = 82;
    private static final int SLICE_HEIGHT = 22;
    private static final int HUB_HEIGHT = 20;
    private MultitoolMode hoveredMode;

    public MultitoolRadialScreen(MultitoolMode currentMode) {
        super(Component.literal("Drafting Multitool Modes"));
        this.hoveredMode = currentMode;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Keep the world crisp behind the non-pausing radial wheel (skip 1.21 menu blur)
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        int radiusX = computeRadiusX();
        int radiusY = computeRadiusY();

        MultitoolMode[] modes = MultitoolMode.values();
        hoveredMode = pickHoveredMode(cx, cy, radiusX, radiusY, mouseX, mouseY, modes);

        // Center hub badge sized dynamically to hovered mode label
        Component hubLabel = hoveredMode.displayName();
        int hubTextW = this.font.width(hubLabel);
        int hubW = Math.max(108, hubTextW + 18);
        int hubLeft = cx - hubW / 2;
        int hubTop = cy - HUB_HEIGHT / 2;
        g.fill(hubLeft, hubTop, hubLeft + hubW, hubTop + HUB_HEIGHT, 0xDD1A3552);
        g.renderOutline(hubLeft, hubTop, hubW, HUB_HEIGHT, 0xFFC59B43);
        g.drawString(this.font, hubLabel, cx - hubTextW / 2, cy - 4, 0xFFFFE5A8, true);

        for (int i = 0; i < modes.length; i++) {
            Component label = modes[i].displayName();
            int textW = this.font.width(label);
            int boxW = Math.max(96, textW + 16);
            int[] pos = sliceCenter(cx, cy, radiusX, radiusY, i, modes.length, boxW);
            int sx = pos[0];
            int sy = pos[1];
            boolean active = modes[i] == hoveredMode;

            int left = sx - boxW / 2;
            int top = sy - SLICE_HEIGHT / 2;
            int fill = active ? 0xE6D9B258 : 0xCC22364D;
            int border = active ? 0xFFFFF2C2 : 0xFFC59B43;
            int textColor = active ? 0xFF1F160A : 0xFFE8F4FF;

            g.fill(left, top, left + boxW, top + SLICE_HEIGHT, fill);
            g.renderOutline(left, top, boxW, SLICE_HEIGHT, border);
            // Disable drop shadow on dark text over bright gold highlight so it stays crisp
            g.drawString(this.font, label, sx - textW / 2, sy - 4, textColor, !active);
        }

        int hintY = Math.min(this.height - 14, cy + radiusY + 24);
        g.drawCenteredString(this.font, "Click a slice to select (Esc to cancel)", cx, hintY, 0xFFCBD9E8);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        MultitoolMode chosen = pickHoveredMode(
            cx, cy, computeRadiusX(), computeRadiusY(), (int) mouseX, (int) mouseY, MultitoolMode.values()
        );
        PacketDistributor.sendToServer(new SetMultitoolModePayload(chosen));
        if (chosen == MultitoolMode.OPEN_CONSOLE) {
            PacketDistributor.sendToServer(new RoomActionPayload(RoomActionPayload.Action.REQUEST_SYNC));
            Minecraft.getInstance().setScreen(new CutawayControlPanelScreen());
        } else {
            onClose();
        }
        return true;
    }

    private int computeRadiusX() {
        return Math.max(88, Math.min(DEFAULT_RADIUS_X, this.width / 2 - 96));
    }

    private int computeRadiusY() {
        return Math.max(66, Math.min(DEFAULT_RADIUS_Y, this.height / 2 - 36));
    }

    private int[] sliceCenter(int cx, int cy, int radiusX, int radiusY, int index, int count, int boxW) {
        double angle = -Math.PI / 2.0 + (Math.PI * 2.0 * index) / count;
        int sx = cx + (int) Math.round(Math.cos(angle) * radiusX);
        int sy = cy + (int) Math.round(Math.sin(angle) * radiusY);
        int halfW = boxW / 2;
        sx = Math.max(halfW + 6, Math.min(this.width - halfW - 6, sx));
        sy = Math.max(SLICE_HEIGHT / 2 + 6, Math.min(this.height - SLICE_HEIGHT / 2 - 20, sy));
        return new int[] { sx, sy };
    }

    private MultitoolMode pickHoveredMode(int cx, int cy, int radiusX, int radiusY, int mx, int my, MultitoolMode[] modes) {
        // Direct pill hit-test first so hovering any slice box selects that exact mode
        for (int i = 0; i < modes.length; i++) {
            int boxW = Math.max(96, this.font.width(modes[i].displayName()) + 16);
            int[] pos = sliceCenter(cx, cy, radiusX, radiusY, i, modes.length, boxW);
            int left = pos[0] - boxW / 2;
            int top = pos[1] - SLICE_HEIGHT / 2;
            if (mx >= left && mx <= left + boxW && my >= top && my <= top + SLICE_HEIGHT) {
                return modes[i];
            }
        }

        double dx = mx - cx;
        double dy = my - cy;
        if (dx * dx + dy * dy < 16 * 16) {
            return hoveredMode;
        }
        double nx = dx / Math.max(1.0, radiusX);
        double ny = dy / Math.max(1.0, radiusY);
        double angle = Math.atan2(ny, nx) + Math.PI / 2.0;
        if (angle < 0) angle += Math.PI * 2.0;
        double slice = (Math.PI * 2.0) / modes.length;
        int idx = (int) Math.floor((angle + slice / 2.0) / slice) % modes.length;
        return modes[idx];
    }
}
