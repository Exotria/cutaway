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

    private static final int RADIUS = 62;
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
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int cx = this.width / 2;
        int cy = this.height / 2;

        MultitoolMode[] modes = MultitoolMode.values();
        hoveredMode = pickHoveredMode(cx, cy, mouseX, mouseY, modes);

        // Center hub badge
        g.fill(cx - 46, cy - 12, cx + 46, cy + 12, 0xCC1A3552);
        g.renderOutline(cx - 46, cy - 12, 92, 24, 0xFFC59B43);
        g.drawCenteredString(this.font, hoveredMode.displayName(), cx, cy - 4, 0xFFFFE5A8);

        for (int i = 0; i < modes.length; i++) {
            double angle = -Math.PI / 2.0 + (Math.PI * 2.0 * i) / modes.length;
            int sx = cx + (int) Math.round(Math.cos(angle) * RADIUS);
            int sy = cy + (int) Math.round(Math.sin(angle) * RADIUS);
            boolean active = modes[i] == hoveredMode;

            int boxW = 94;
            int boxH = 20;
            int fill = active ? 0xE6D9B258 : 0xCC22364D;
            int border = active ? 0xFFFFF2C2 : 0xFFC59B43;
            int textColor = active ? 0xFF1F160A : 0xFFE8F4FF;

            g.fill(sx - boxW / 2, sy - boxH / 2, sx + boxW / 2, sy + boxH / 2, fill);
            g.renderOutline(sx - boxW / 2, sy - boxH / 2, boxW, boxH, border);
            g.drawCenteredString(this.font, modes[i].displayName(), sx, sy - 4, textColor);
        }

        g.drawCenteredString(this.font, "Click a slice to select (Esc to cancel)", cx, cy + RADIUS + 22, 0xFFCBD9E8);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        MultitoolMode chosen = pickHoveredMode(cx, cy, (int) mouseX, (int) mouseY, MultitoolMode.values());
        PacketDistributor.sendToServer(new SetMultitoolModePayload(chosen));
        if (chosen == MultitoolMode.OPEN_CONSOLE) {
            PacketDistributor.sendToServer(new RoomActionPayload(RoomActionPayload.Action.REQUEST_SYNC));
            Minecraft.getInstance().setScreen(new CutawayControlPanelScreen());
        } else {
            onClose();
        }
        return true;
    }

    private MultitoolMode pickHoveredMode(int cx, int cy, int mx, int my, MultitoolMode[] modes) {
        double dx = mx - cx;
        double dy = my - cy;
        if (dx * dx + dy * dy < 16 * 16) {
            return hoveredMode;
        }
        double angle = Math.atan2(dy, dx) + Math.PI / 2.0;
        if (angle < 0) angle += Math.PI * 2.0;
        double slice = (Math.PI * 2.0) / modes.length;
        int idx = (int) Math.floor((angle + slice / 2.0) / slice) % modes.length;
        return modes[idx];
    }
}
