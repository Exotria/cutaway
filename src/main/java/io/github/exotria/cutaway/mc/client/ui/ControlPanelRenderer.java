package io.github.exotria.cutaway.mc.client.ui;

import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Decoupled Create-styled 2D Control Panel renderer (Design Doc Section 4).
 * Separated completely from {@link net.minecraft.client.gui.screens.Screen} input handling so
 * Ponder scenes can embed an animated, non-interactive mockup of the exact same panel.
 */
public final class ControlPanelRenderer {

    public static final int PANEL_WIDTH = 420;
    public static final int PANEL_HEIGHT = 218;
    public static final int TAB_HEIGHT = 20;
    public static final int CONTROLS_WIDTH = 264;
    public static final int HELP_X_OFFSET = 282;
    public static final int HELP_WIDTH = 128;

    // Create-inspired riveted brass & blueprint-parchment palette
    private static final int BRASS_DARK = 0xFF5A3F1A;
    private static final int BRASS_MID = 0xFFC59B43;
    private static final int BRASS_LIGHT = 0xFFE8C86E;
    private static final int RIVET_COLOR = 0xFF3E2A0F;
    private static final int BLUEPRINT_BG = 0xFF1A3552;
    private static final int BLUEPRINT_GRID = 0xFF234569;
    private static final int PARCHMENT_CARD = 0xFFEFE4C8;
    private static final int PARCHMENT_HEADER = 0xFFE2D1A8;
    private static final int PARCHMENT_BORDER = 0xFFB89E6E;
    private static final int NIXIE_BG = 0xFF14110E;
    private static final int NIXIE_GLOW = 0xFFFF9A2E;
    private static final int TAB_INACTIVE = 0xFF8B6A2E;
    private static final int TAB_ACTIVE = 0xFFD9B258;

    public static final String[] TAB_LABELS = { "View", "Tick & Diag", "Transform", "Timeline" };

    private ControlPanelRenderer() {}

    public static void renderPanelChrome(
        GuiGraphics g,
        Font font,
        int left,
        int top,
        int activeTab,
        RoomSnapshotPayload snapshot,
        float animTicks
    ) {
        // 1. Folder Tabs across top edge
        int tabWidth = (PANEL_WIDTH - 24) / TAB_LABELS.length;
        for (int i = 0; i < TAB_LABELS.length; i++) {
            int tx = left + 12 + i * tabWidth;
            int ty = top - TAB_HEIGHT + 2;
            boolean active = (i == activeTab);
            int fill = active ? TAB_ACTIVE : TAB_INACTIVE;
            int yShift = active ? 0 : 2;
            g.fill(tx, ty + yShift, tx + tabWidth - 2, top + 2, BRASS_DARK);
            g.fill(tx + 1, ty + yShift + 1, tx + tabWidth - 3, top + 2, fill);
            g.fill(tx + 2, ty + yShift + 1, tx + tabWidth - 4, ty + yShift + 2, BRASS_LIGHT);
            // Tiny brass rivets on each tab
            g.fill(tx + 3, ty + yShift + 4, tx + 5, ty + yShift + 6, RIVET_COLOR);
            g.fill(tx + tabWidth - 7, ty + yShift + 4, tx + tabWidth - 5, ty + yShift + 6, RIVET_COLOR);
            int labelColor = active ? 0xFF1F160A : 0xFFEEDDBB;
            String tabLabel = TAB_LABELS[i];
            int labelX = tx + (tabWidth - 2 - font.width(tabLabel)) / 2;
            g.drawString(font, tabLabel, labelX, ty + yShift + 6, labelColor, !active);
        }

        // 2. Riveted Brass Outer Frame
        g.fill(left - 2, top - 2, left + PANEL_WIDTH + 2, top + PANEL_HEIGHT + 2, BRASS_DARK);
        g.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, BRASS_MID);
        g.fill(left + 1, top + 1, left + PANEL_WIDTH - 1, top + 3, BRASS_LIGHT);
        g.fill(left + 1, top + 1, left + 3, top + PANEL_HEIGHT - 1, BRASS_LIGHT);

        // Corner rivets
        drawRivet(g, left + 4, top + 4);
        drawRivet(g, left + PANEL_WIDTH - 7, top + 4);
        drawRivet(g, left + 4, top + PANEL_HEIGHT - 7);
        drawRivet(g, left + PANEL_WIDTH - 7, top + PANEL_HEIGHT - 7);

        // 3. Blueprint-Blue Faceplate + subtle CAD grid
        int innerL = left + 8;
        int innerT = top + 30;
        int innerR = left + PANEL_WIDTH - 8;
        int innerB = top + PANEL_HEIGHT - 32;
        g.fill(innerL - 1, innerT - 1, innerR + 1, innerB + 1, BRASS_DARK);
        g.fill(innerL, innerT, innerR, innerB, BLUEPRINT_BG);
        for (int gx = innerL + 12; gx < innerR; gx += 12) {
            g.fill(gx, innerT, gx + 1, innerB, BLUEPRINT_GRID);
        }
        for (int gy = innerT + 12; gy < innerB; gy += 12) {
            g.fill(innerL, gy, innerR, gy + 1, BLUEPRINT_GRID);
        }

        // 4. Decorative Spinning Brass Cogwheel Accent (bottom-right of blueprint plate)
        drawSpinningCog(g, left + CONTROLS_WIDTH - 2, innerB - 14, 10, animTicks * 0.08f);

        // 5. Persistent Nixie-Tube Header Readout
        int nixieL = left + 12;
        int nixieT = top + 6;
        int nixieR = left + PANEL_WIDTH - 32;
        int nixieB = top + 24;
        g.fill(nixieL - 1, nixieT - 1, nixieR + 1, nixieB + 1, BRASS_DARK);
        g.fill(nixieL, nixieT, nixieR, nixieB, NIXIE_BG);

        String nixieText = snapshot.hasRoom()
            ? String.format("ROOM:%s | %s (%dx%dx%d) | %s",
                snapshot.roomState(), snapshot.viewModeLabel(),
                snapshot.strideX(), snapshot.strideY(), snapshot.strideZ(),
                snapshot.tickModeLabel())
            : "NO ACTIVE CUTAWAY ROOM  [USE PROJECT MODE ON A CONTRAPTION]";
        g.drawString(font, nixieText, nixieL + 6, nixieT + 5, NIXIE_GLOW, false);

        // 6. Persistent Footer Brass Bar
        g.fill(left + 8, top + PANEL_HEIGHT - 29, left + PANEL_WIDTH - 8, top + PANEL_HEIGHT - 28, BRASS_DARK);
    }

    public static void drawParchmentSection(GuiGraphics g, Font font, int x, int y, int w, int h, String heading) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, PARCHMENT_BORDER);
        g.fill(x, y, x + w, y + h, PARCHMENT_CARD);
        if (heading != null && !heading.isEmpty()) {
            drawScaledString(g, font, heading, x + 5, y + 4, w - 10, 0xFF3A2812, 0.85f);
        }
    }

    /**
     * Renders the right-hand hover explanation inspector card with a brass-framed parchment look
     * and crisp word-wrapped documentation for whichever control or tab is hovered.
     */
    public static void drawInspectorCard(GuiGraphics g, Font font, int x, int y, int w, int h, String title, String body) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, BRASS_DARK);
        g.fill(x, y, x + w, y + h, PARCHMENT_CARD);
        g.fill(x, y, x + w, y + 18, PARCHMENT_HEADER);
        g.fill(x, y + 18, x + w, y + 19, PARCHMENT_BORDER);

        drawScaledString(g, font, title == null ? "" : title, x + 5, y + 5, w - 10, 0xFF2B1B0A, 0.90f);

        if (body != null && !body.isEmpty()) {
            float scale = 0.82f;
            int wrapWidth = Math.max(40, (int) ((w - 10) / scale));
            List<FormattedCharSequence> lines = font.split(Component.literal(body), wrapWidth);
            int maxLines = Math.max(1, (int) ((h - 26) / (10.0f * scale)));
            g.pose().pushPose();
            g.pose().translate(x + 5, y + 23, 0);
            g.pose().scale(scale, scale, 1.0f);
            for (int i = 0; i < Math.min(lines.size(), maxLines); i++) {
                g.drawString(font, lines.get(i), 0, i * 10, 0xFF3A2812, false);
            }
            g.pose().popPose();
        }
    }

    public static void drawScaledString(
        GuiGraphics g,
        Font font,
        String text,
        int x,
        int y,
        int maxWidth,
        int color,
        float baseScale
    ) {
        int rawW = font.width(text);
        float scale = baseScale;
        if (rawW * scale > maxWidth && rawW > 0) {
            scale = Math.max(0.55f, (float) maxWidth / (float) rawW);
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1.0f);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    public static void drawToggleIndicator(GuiGraphics g, int x, int y, boolean enabled) {
        g.fill(x, y, x + 10, y + 10, BRASS_DARK);
        g.fill(x + 1, y + 1, x + 9, y + 9, enabled ? 0xFF4BE36D : 0xFF4A3B2A);
    }

    private static void drawRivet(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 3, y + 3, RIVET_COLOR);
        g.fill(x, y, x + 1, y + 1, BRASS_LIGHT);
    }

    private static void drawSpinningCog(GuiGraphics g, int cx, int cy, int radius, float angleRad) {
        int teeth = 8;
        for (int i = 0; i < teeth; i++) {
            double a = angleRad + (Math.PI * 2.0 * i) / teeth;
            int tx = cx + (int) Math.round(Math.cos(a) * radius);
            int ty = cy + (int) Math.round(Math.sin(a) * radius);
            g.fill(tx - 2, ty - 2, tx + 2, ty + 2, 0x55E8C86E);
        }
        g.fill(cx - 6, cy - 6, cx + 6, cy + 6, 0x44C59B43);
        g.fill(cx - 2, cy - 2, cx + 2, cy + 2, BLUEPRINT_BG);
    }
}
