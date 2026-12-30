package io.github.exotria.cutaway.mc.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.item.DraftingMultitoolItem;
import io.github.exotria.cutaway.mc.item.MultitoolMode;
import io.github.exotria.cutaway.mc.network.RoomActionPayload;
import io.github.exotria.cutaway.mc.network.SetMultitoolModePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Create-styled concentric pie-chart radial menu for the Drafting Multitool:
 * <ul>
 *   <li><b>Inner Pie Ring</b>: 5 full clickable wedges with dynamic 32x32 mode icons and brass divider lines.</li>
 *   <li><b>Outer Quick-Settings Ring</b>: 5 paired outer arc slices linking directly to each mode's relevant
 *       Control Panel settings tab.</li>
 *   <li><b>Bottom Inspector Card</b>: Rich multi-line description explaining controls and behavior for
 *       whichever inner mode or outer quick-settings slice is hovered.</li>
 * </ul>
 */
public final class MultitoolRadialScreen extends Screen {

    private static final float HUB_RADIUS = 25.0f;
    private static final float INNER_RADIUS = 76.0f;
    private static final float OUTER_GAP = 3.0f;
    private static final float OUTER_RADIUS = 104.0f;
    private static final int ARC_SEGMENTS_PER_SLICE = 16;
    private static final int FULL_CIRCLE_SEGMENTS = 64;

    private final MultitoolMode equippedMode;
    private final Map<MultitoolMode, ItemStack> modeIconStacks = new EnumMap<>(MultitoolMode.class);

    private MultitoolMode hoveredMode;
    private boolean hoveringOuterSettings = false;
    private boolean hoveringCenterHub = false;

    public MultitoolRadialScreen(MultitoolMode currentMode) {
        super(Component.literal("Drafting Multitool Modes"));
        this.equippedMode = currentMode;
        this.hoveredMode = currentMode;
        for (MultitoolMode m : MultitoolMode.values()) {
            ItemStack icon = new ItemStack(CutawayRegistries.DRAFTING_MULTITOOL.get());
            DraftingMultitoolItem.setMode(icon, m);
            modeIconStacks.put(m, icon);
        }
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
        float scale = computeWheelScale();
        float hubR = HUB_RADIUS * scale;
        float innerR = INNER_RADIUS * scale;
        float outerInnerR = (INNER_RADIUS + OUTER_GAP) * scale;
        float outerR = OUTER_RADIUS * scale;

        int cx = this.width / 2;
        // Shift slightly upward so the rich description box fits comfortably below the outer ring
        int cy = Math.max((int) Math.ceil(outerR) + 12, this.height / 2 - 22);

        MultitoolMode[] modes = MultitoolMode.values();
        int count = modes.length;
        double sliceArc = (Math.PI * 2.0) / count;
        double startOffset = -Math.PI / 2.0 - sliceArc / 2.0;

        updateHoverState(cx, cy, hubR, innerR, outerInnerR, outerR, mouseX, mouseY, modes);

        // 1. Render semi-transparent concentric pie wedges + dividing lines via POSITION_COLOR triangles
        Matrix4f mat = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buf = tesselator.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        // Soft outer backdrop halo behind the gap
        addAnnulus(buf, mat, cx, cy, innerR, outerInnerR, 0.0, Math.PI * 2.0, FULL_CIRCLE_SEGMENTS, 0x66101D2B);

        // Inner pie slices & outer quick-settings arc slices
        for (int i = 0; i < count; i++) {
            double a0 = startOffset + i * sliceArc;
            double a1 = a0 + sliceArc;
            MultitoolMode mode = modes[i];
            boolean isEquipped = mode == equippedMode;
            boolean innerHot = !hoveringCenterHub && !hoveringOuterSettings && mode == hoveredMode;
            boolean outerHot = !hoveringCenterHub && hoveringOuterSettings && mode == hoveredMode;

            int innerColor = innerHot
                ? 0xDCE0B352
                : (isEquipped ? 0xCC244668 : 0xB816283C);
            addAnnulus(buf, mat, cx, cy, hubR, innerR, a0, a1, ARC_SEGMENTS_PER_SLICE, innerColor);

            int outerColor = outerHot
                ? 0xDC3C93C9
                : (mode == hoveredMode && !hoveringCenterHub ? 0xC41E3A56 : 0xA8102030);
            addAnnulus(buf, mat, cx, cy, outerInnerR, outerR, a0, a1, ARC_SEGMENTS_PER_SLICE, outerColor);
        }

        // Center hub disk
        int hubFill = hoveringCenterHub ? 0xDF26425E : 0xD8132436;
        addDisk(buf, mat, cx, cy, hubR, FULL_CIRCLE_SEGMENTS, hubFill);

        // Crisp concentric brass borders
        addRingStroke(buf, mat, cx, cy, hubR, 1.4f, FULL_CIRCLE_SEGMENTS, 0xE6D0A74B);
        addRingStroke(buf, mat, cx, cy, innerR, 1.5f, FULL_CIRCLE_SEGMENTS, 0xE6C59B43);
        addRingStroke(buf, mat, cx, cy, outerInnerR, 1.1f, FULL_CIRCLE_SEGMENTS, 0xB09E7C36);
        addRingStroke(buf, mat, cx, cy, outerR, 1.5f, FULL_CIRCLE_SEGMENTS, 0xD8C59B43);

        // Radial pie-chart divider spokes separating every section cleanly
        for (int i = 0; i < count; i++) {
            double angle = startOffset + i * sliceArc;
            addRadialLine(buf, mat, cx, cy, hubR, outerR, angle, 1.35f, 0xE0C9A14A);
        }

        MeshData mesh = buf.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
        RenderSystem.enableCull();
        RenderSystem.disableBlend();

        // 2. Render icons & labels cleanly inside each inner pie wedge and outer settings arc
        float innerMidR = (hubR + innerR) * 0.52f;
        float outerMidR = (outerInnerR + outerR) * 0.50f;
        float labelScale = Math.max(0.72f, Math.min(0.88f, scale * 0.85f));
        float outerLabelScale = Math.max(0.65f, Math.min(0.78f, scale * 0.74f));

        for (int i = 0; i < count; i++) {
            double midAngle = startOffset + (i + 0.5) * sliceArc;
            MultitoolMode mode = modes[i];
            boolean innerHot = !hoveringCenterHub && !hoveringOuterSettings && mode == hoveredMode;
            boolean outerHot = !hoveringCenterHub && hoveringOuterSettings && mode == hoveredMode;

            // Inner wedge: dynamic 32x32 mode icon + crisp short label
            int ix = cx + (int) Math.round(Math.cos(midAngle) * innerMidR);
            int iy = cy + (int) Math.round(Math.sin(midAngle) * innerMidR);
            g.renderItem(modeIconStacks.get(mode), ix - 8, iy - 11);

            int innerTextColor = innerHot ? 0xFF1D1307 : 0xFFEAF4FF;
            drawCenteredScaled(g, shortLabel(mode), ix, iy + 7, labelScale, innerTextColor, !innerHot);

            // Outer quick-settings wedge: compact gear + settings link label
            int ox = cx + (int) Math.round(Math.cos(midAngle) * outerMidR);
            int oy = cy + (int) Math.round(Math.sin(midAngle) * outerMidR);
            int outerTextColor = outerHot ? 0xFFFFFFFF : 0xFFBDD4EA;
            drawCenteredScaled(g, "\u2699 " + outerSettingsLabel(mode), ox, oy - 3, outerLabelScale, outerTextColor, true);
        }

        // 3. Center hub: hovered mode's dynamic tool icon + quick status caption
        ItemStack hubStack = modeIconStacks.get(hoveringCenterHub ? equippedMode : hoveredMode);
        g.renderItem(hubStack, cx - 8, cy - 11);
        String hubCaption = hoveringCenterHub ? "Cancel" : (hoveringOuterSettings ? "Settings" : shortLabel(hoveredMode));
        drawCenteredScaled(g, hubCaption, cx, cy + 7, 0.70f, hoveringOuterSettings ? 0xFF8BE0FF : 0xFFFFE5A8, true);

        // 4. Rich multi-line bottom description inspector card
        renderDescriptionCard(g, cx, cy + (int) Math.ceil(outerR) + 10);
    }

    private void renderDescriptionCard(GuiGraphics g, int cx, int topY) {
        int cardW = Math.min(324, this.width - 20);
        int left = cx - cardW / 2;

        String title;
        String badge;
        int badgeColor;
        String body;
        String controlsHint;

        if (hoveringCenterHub) {
            title = "Keep Current Mode (" + shortLabel(equippedMode) + ")";
            badge = "CANCEL";
            badgeColor = 0xFF9EB3C8;
            body = "Click the center hub or press Esc to close the radial menu without changing your active Drafting Multitool mode.";
            controlsHint = "Tip: Hold Alt + Mouse Wheel anytime to cycle modes quickly.";
        } else if (hoveringOuterSettings) {
            title = outerSettingsTitle(hoveredMode);
            badge = "QUICK SETTINGS";
            badgeColor = 0xFF66D1FF;
            body = outerSettingsDescription(hoveredMode);
            controlsHint = "Click outer slice to jump straight to this Control Panel tab.";
        } else {
            title = hoveredMode.displayName().getString();
            badge = hoveredMode == equippedMode ? "EQUIPPED" : "MODE";
            badgeColor = hoveredMode == equippedMode ? 0xFF7BE88C : 0xFFFFD878;
            body = modeDescription(hoveredMode);
            controlsHint = modeControlsHint(hoveredMode);
        }

        List<FormattedCharSequence> bodyLines = this.font.split(Component.literal(body), cardW - 18);
        int bodyHeight = bodyLines.size() * 10;
        int cardH = 18 + bodyHeight + 16;
        int y = Math.min(this.height - cardH - 6, topY);

        // Semi-transparent blueprint navy card with brass border
        g.fill(left, y, left + cardW, y + cardH, 0xDC112133);
        g.renderOutline(left, y, cardW, cardH, hoveringOuterSettings ? 0xFF59B6EB : 0xFFC59B43);
        g.fill(left + 1, y + 1, left + cardW - 1, y + 15, 0x881A334D);

        g.drawString(this.font, title, left + 8, y + 4, 0xFFFFE5A8, true);
        int badgeW = this.font.width(badge);
        g.drawString(this.font, badge, left + cardW - badgeW - 8, y + 4, badgeColor, true);

        int lineY = y + 19;
        for (FormattedCharSequence line : bodyLines) {
            g.drawString(this.font, line, left + 8, lineY, 0xFFE3EEF8, false);
            lineY += 10;
        }

        drawCenteredScaled(g, controlsHint, cx, y + cardH - 10, 0.80f, 0xFF9AC2E4, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            onClose();
            return true;
        }
        float scale = computeWheelScale();
        float hubR = HUB_RADIUS * scale;
        float innerR = INNER_RADIUS * scale;
        float outerInnerR = (INNER_RADIUS + OUTER_GAP) * scale;
        float outerR = OUTER_RADIUS * scale;
        int cx = this.width / 2;
        int cy = Math.max((int) Math.ceil(outerR) + 12, this.height / 2 - 22);

        updateHoverState(cx, cy, hubR, innerR, outerInnerR, outerR, (int) mouseX, (int) mouseY, MultitoolMode.values());

        if (hoveringCenterHub) {
            onClose();
            return true;
        }

        if (hoveringOuterSettings) {
            int targetTab = outerSettingsTab(hoveredMode);
            PacketDistributor.sendToServer(new RoomActionPayload(RoomActionPayload.Action.REQUEST_SYNC));
            Minecraft.getInstance().setScreen(new CutawayControlPanelScreen(targetTab));
            return true;
        }

        PacketDistributor.sendToServer(new SetMultitoolModePayload(hoveredMode));
        if (hoveredMode == MultitoolMode.OPEN_CONSOLE) {
            PacketDistributor.sendToServer(new RoomActionPayload(RoomActionPayload.Action.REQUEST_SYNC));
            Minecraft.getInstance().setScreen(new CutawayControlPanelScreen(0));
        } else {
            onClose();
        }
        return true;
    }

    private float computeWheelScale() {
        float maxByHeight = (this.height - 96.0f) / (OUTER_RADIUS * 2.0f);
        float maxByWidth = (this.width - 32.0f) / (OUTER_RADIUS * 2.0f);
        return Math.max(0.72f, Math.min(1.05f, Math.min(maxByHeight, maxByWidth)));
    }

    private void updateHoverState(
        int cx, int cy,
        float hubR, float innerR, float outerInnerR, float outerR,
        int mx, int my,
        MultitoolMode[] modes
    ) {
        double dx = mx - cx;
        double dy = my - cy;
        double dist = Math.hypot(dx, dy);

        if (dist <= hubR) {
            hoveringCenterHub = true;
            hoveringOuterSettings = false;
            return;
        }

        hoveringCenterHub = false;
        double sliceArc = (Math.PI * 2.0) / modes.length;
        double angle = Math.atan2(dy, dx) + Math.PI / 2.0 + sliceArc / 2.0;
        if (angle < 0) angle += Math.PI * 2.0;
        int idx = ((int) Math.floor(angle / sliceArc)) % modes.length;
        if (idx < 0) idx += modes.length;
        hoveredMode = modes[idx];

        // Hovering the outer ring (or just beyond the inner ring divider) targets the paired Quick-Settings slice
        hoveringOuterSettings = dist >= outerInnerR && dist <= outerR + 18.0f;
    }

    private void drawCenteredScaled(GuiGraphics g, String text, int cx, int y, float scale, int color, boolean shadow) {
        int textW = this.font.width(text);
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(scale, scale, 1.0f);
        g.drawString(this.font, text, -textW / 2, 0, color, shadow);
        g.pose().popPose();
    }

    private static void addDisk(
        BufferBuilder buf, Matrix4f mat, float cx, float cy, float r, int segments, int argb
    ) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float red = ((argb >>> 16) & 0xFF) / 255.0f;
        float grn = ((argb >>> 8) & 0xFF) / 255.0f;
        float blu = (argb & 0xFF) / 255.0f;
        for (int i = 0; i < segments; i++) {
            double a0 = (Math.PI * 2.0 * i) / segments;
            double a1 = (Math.PI * 2.0 * (i + 1)) / segments;
            buf.addVertex(mat, cx, cy, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, cx + (float) Math.cos(a1) * r, cy + (float) Math.sin(a1) * r, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, cx + (float) Math.cos(a0) * r, cy + (float) Math.sin(a0) * r, 0).setColor(red, grn, blu, a);
        }
    }

    private static void addAnnulus(
        BufferBuilder buf, Matrix4f mat, float cx, float cy,
        float rInner, float rOuter, double startAngle, double endAngle, int segments, int argb
    ) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float red = ((argb >>> 16) & 0xFF) / 255.0f;
        float grn = ((argb >>> 8) & 0xFF) / 255.0f;
        float blu = (argb & 0xFF) / 255.0f;
        for (int i = 0; i < segments; i++) {
            double t0 = startAngle + (endAngle - startAngle) * i / segments;
            double t1 = startAngle + (endAngle - startAngle) * (i + 1) / segments;
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0);
            float c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);

            float ix0 = cx + c0 * rInner, iy0 = cy + s0 * rInner;
            float ox0 = cx + c0 * rOuter, oy0 = cy + s0 * rOuter;
            float ix1 = cx + c1 * rInner, iy1 = cy + s1 * rInner;
            float ox1 = cx + c1 * rOuter, oy1 = cy + s1 * rOuter;

            buf.addVertex(mat, ix0, iy0, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, ox1, oy1, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, ox0, oy0, 0).setColor(red, grn, blu, a);

            buf.addVertex(mat, ix0, iy0, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, ix1, iy1, 0).setColor(red, grn, blu, a);
            buf.addVertex(mat, ox1, oy1, 0).setColor(red, grn, blu, a);
        }
    }

    private static void addRingStroke(
        BufferBuilder buf, Matrix4f mat, float cx, float cy, float radius, float thickness, int segments, int argb
    ) {
        float half = thickness * 0.5f;
        addAnnulus(buf, mat, cx, cy, Math.max(0.0f, radius - half), radius + half, 0.0, Math.PI * 2.0, segments, argb);
    }

    private static void addRadialLine(
        BufferBuilder buf, Matrix4f mat, float cx, float cy,
        float rInner, float rOuter, double angle, float thickness, int argb
    ) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float red = ((argb >>> 16) & 0xFF) / 255.0f;
        float grn = ((argb >>> 8) & 0xFF) / 255.0f;
        float blu = (argb & 0xFF) / 255.0f;

        float dx = (float) Math.cos(angle);
        float dy = (float) Math.sin(angle);
        float px = -dy * (thickness * 0.5f);
        float py = dx * (thickness * 0.5f);

        float x0 = cx + dx * rInner;
        float y0 = cy + dy * rInner;
        float x1 = cx + dx * rOuter;
        float y1 = cy + dy * rOuter;

        buf.addVertex(mat, x0 - px, y0 - py, 0).setColor(red, grn, blu, a);
        buf.addVertex(mat, x1 + px, y1 + py, 0).setColor(red, grn, blu, a);
        buf.addVertex(mat, x1 - px, y1 - py, 0).setColor(red, grn, blu, a);

        buf.addVertex(mat, x0 - px, y0 - py, 0).setColor(red, grn, blu, a);
        buf.addVertex(mat, x0 + px, y0 + py, 0).setColor(red, grn, blu, a);
        buf.addVertex(mat, x1 + px, y1 + py, 0).setColor(red, grn, blu, a);
    }

    private static String shortLabel(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE -> "Console";
            case PROJECT -> "Project";
            case SEAM_SEPARATOR -> "Seam Cut";
            case SELECT -> "Select";
            case TRANSFORM -> "Slide";
            case ROTATE -> "Rotate";
        };
    }

    private static String modeDescription(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE ->
                "Opens the 2D Cutaway Control Panel for projection layouts, virtual drafting floor, tick stepping, CAD transforms, and shared edit history.";
            case PROJECT ->
                "Projects a Sable contraption into a level Cutaway proxy room (Compact mode by default) while freezing physics, or joins an already-active room.";
            case SEAM_SEPARATOR ->
                "Splits a contraption open along block edges so you can work inside tight interiors. Clicking either side of an edge pushes that half outward.";
            case SELECT ->
                "Builds a multi-block selection across both real and proxy models for atomic slides, rotations, mirroring, and symmetry edits.";
            case TRANSFORM ->
                "Slides your selection (or a single block) 1 block at a time with live 3D push/pull preview arrows, without dropping container items or breaking links.";
            case ROTATE ->
                "Spins your selection (or a single block) 90\u00B0 around the aimed face's axis with a live color-coded rotation axis rod and animated spin arrows.";
        };
    }

    private static String modeControlsHint(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE -> "Click slice to open panel  |  Outer ring for Diagnostics";
            case PROJECT -> "Right-Click: Open / Join Room  |  Shift+Right-Click: Collapse & Unfreeze";
            case SEAM_SEPARATOR -> "Aim near block edge + Right-Click: Push Open  |  Shift+Right-Click: Pull Closed";
            case SELECT -> "Right-Click: Toggle Single Block  |  Shift+Right-Click: Set 3D Box Corners";
            case TRANSFORM -> "Right-Click Face: Push Away  |  Shift+Right-Click: Pull Toward You";
            case ROTATE -> "Right-Click Face: Rotate 90\u00B0 CW  |  Shift+Right-Click: Reverse (CCW)";
        };
    }

    private static String outerSettingsLabel(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE -> "Diag";
            case PROJECT -> "View";
            case SEAM_SEPARATOR -> "Seams";
            case SELECT -> "History";
            case TRANSFORM -> "Align";
            case ROTATE -> "Pivot";
        };
    }

    private static String outerSettingsTitle(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE -> "Quick Settings: Tick Control & Diagnostics";
            case PROJECT -> "Quick Settings: View & Proxy Positioning";
            case SEAM_SEPARATOR -> "Quick Settings: Seams, Stride & Ceiling Clip";
            case SELECT -> "Quick Settings: Edit Timeline & Schematics";
            case TRANSFORM -> "Quick Settings: Alignment, Mirror & Symmetry";
            case ROTATE -> "Quick Settings: Pivot (Center / Hinge) & Rotation";
        };
    }

    private static String outerSettingsDescription(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE ->
                "Step redstone & Create kinetics (+1t / +10t / Live), run Dry-Run 1t checks, toggle Support, Glue/Orphan, Belt, and CoM overlays, or run Auto-Glue.";
            case PROJECT ->
                "Switch between Compact, Stride 2, and Deck Slice layouts, toggle your walkable Drafting Floor, shift the proxy in X/Y/Z, or auto-relocate to open air.";
            case SEAM_SEPARATOR ->
                "Reset all open seam cuts, switch base stride layouts, adjust personal Y-Ceiling Clip to peer into lower decks, or toggle Mechanics-Only view filter.";
            case SELECT ->
                "Review per-player edit history with 3D hover highlights, revert or redo edits cleanly, export Create .nbt blueprints, or load a Schematic Ghost Overlay.";
            case TRANSFORM ->
                "Align selections cleanly, mirror across X/Z, clear selection, toggle Dim Unselected, or enable a Live Symmetry Plane for mirrored building.";
            case ROTATE ->
                "Toggle between Center Pivot and Hinge Pivot (rotate around the exact block you click), trigger 90\u00B0 X/Y/Z spins, or mirror selections.";
        };
    }

    private static int outerSettingsTab(MultitoolMode mode) {
        return switch (mode) {
            case OPEN_CONSOLE -> 1;
            case PROJECT, SEAM_SEPARATOR -> 0;
            case SELECT -> 3;
            case TRANSFORM, ROTATE -> 2;
        };
    }
}
