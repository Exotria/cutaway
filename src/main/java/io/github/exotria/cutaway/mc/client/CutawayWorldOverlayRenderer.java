package io.github.exotria.cutaway.mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import io.github.exotria.cutaway.core.math.DraftingFloorMath;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.room.OverlayFlag;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * Renders Cutaway's dual-model world overlays:
 * <ul>
 *   <li>Shared per-player selection boxes on both real and proxy models</li>
 *   <li>Tier 1 always-on pulsing red {@code canSurvive} warning boxes</li>
 *   <li>Stride-scaled green Super Glue wireframes + amber Orphan block outlines</li>
 *   <li>Cyan/gold Belt &amp; Chain connector beams across exploded air gaps</li>
 *   <li>Synchronized 3D Center of Mass (CoM) crosshairs (real + proxy)</li>
 *   <li>Timed Diagnostic Flashes (Auto-Glue ground blockers, Auto-Glue boxes, Dry-Run changes &amp; grey skipped BEs)</li>
 *   <li>Personal translucent {@code Drafting Floor} grid, Ping Twin tracers, Timeline arrows, and seam pulses</li>
 *   <li>External 3D blueprint boundary, tether, floating nameplate, and HUD banner for outsiders near active rooms</li>
 * </ul>
 */
public final class CutawayWorldOverlayRenderer {

    private CutawayWorldOverlayRenderer() {}

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        List<ActiveRoomsBeaconPayload.RoomBeacon> beacons = ClientOverlayState.roomBeacons();
        List<ClientOverlayState.ActivePulse> pulses = ClientOverlayState.snapshotActivePulses();
        List<ClientOverlayState.ActivePing> pings = ClientOverlayState.snapshotActivePings();
        List<ClientOverlayState.ActiveFlash> flashes = ClientOverlayState.snapshotActiveFlashes();
        RoomSnapshotPayload.TimelineRow hoveredRow = ClientOverlayState.hoveredTimelineRow();

        boolean hasExternalBeacons = false;
        for (ActiveRoomsBeaconPayload.RoomBeacon b : beacons) {
            if (!b.localPlayerJoined()) {
                hasExternalBeacons = true;
                break;
            }
        }

        if (!snap.hasRoom() && !hasExternalBeacons && pulses.isEmpty() && pings.isEmpty() && flashes.isEmpty() && hoveredRow == null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        float opacity = CutawayConfig.CLIENT_SPEC.isLoaded()
            ? CutawayConfig.CLIENT.overlayOpacity.get().floatValue()
            : 0.45f;
        float alpha = Math.min(1.0f, opacity + 0.35f);
        long now = System.currentTimeMillis();

        // Sublevel-aligned pass (camera-relative in double precision, oriented to each Sable sublevel's renderPose)
        if (snap.hasRoom()) {
            // 1. Dual-model shared selection highlights (aligned to rotated/tilted contraption + proxy)
            int col = snap.selectionColor();
            float r = ((col >> 16) & 0xFF) / 255.0f;
            float g = ((col >> 8) & 0xFF) / 255.0f;
            float b = (col & 0xFF) / 255.0f;
            for (BlockPos pos : snap.selectedRealCoords()) {
                renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.015, r, g, b, alpha);
            }
            for (BlockPos pos : snap.selectedProxyCoords()) {
                renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.015, r, g, b, alpha);
            }

            // 2. Tier 1 Always-On Pulsing Red Support Warnings
            if (!snap.invalidRealCoords().isEmpty() || !snap.invalidProxyCoords().isEmpty()) {
                float pulse = 0.55f + 0.45f * (float) Math.sin(now * 0.008);
                for (BlockPos pos : snap.invalidRealCoords()) {
                    renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.025, 1.0f, 0.15f, 0.15f, pulse);
                }
                for (BlockPos pos : snap.invalidProxyCoords()) {
                    renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.025, 1.0f, 0.15f, 0.15f, pulse);
                }
            }

            // 3b. Amber Orphan block outlines (aligned to rotated/tilted contraption + proxy)
            for (BlockPos pos : snap.orphanRealCoords()) {
                renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.02, 1.0f, 0.68f, 0.12f, alpha);
            }
            for (BlockPos pos : snap.orphanProxyCoords()) {
                renderSublevelAlignedBox(poseStack, lines, cam, partialTick, pos, 0.02, 1.0f, 0.68f, 0.12f, alpha);
            }
        }

        // 8. Ping Twin tracer beams (real <-> proxy, aligned to rotated/tilted contraption)
        for (ClientOverlayState.ActivePing ping : pings) {
            float fade = Math.max(0.0f, 1.0f - (now - ping.createdAtMs()) / 1600.0f);
            float r = ((ping.color() >> 16) & 0xFF) / 255.0f;
            float g = ((ping.color() >> 8) & 0xFF) / 255.0f;
            float b = (ping.color() & 0xFF) / 255.0f;
            renderSublevelAlignedBox(poseStack, lines, cam, partialTick, ping.realPos(), 0.04, r, g, b, fade);
            renderSublevelAlignedBox(poseStack, lines, cam, partialTick, ping.proxyPos(), 0.04, r, g, b, fade);
            Vec3 realCenter = sublevelBlockCenterToWorld(ping.realPos(), partialTick);
            Vec3 proxyCenter = sublevelBlockCenterToWorld(ping.proxyPos(), partialTick);
            drawSegment(
                poseStack, lines,
                (float) (realCenter.x - cam.x), (float) (realCenter.y - cam.y), (float) (realCenter.z - cam.z),
                (float) (proxyCenter.x - cam.x), (float) (proxyCenter.y - cam.y), (float) (proxyCenter.z - cam.z),
                r, g, b, fade
            );
        }

        // World-space pass
        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);

        if (snap.hasRoom()) {
            // 3a. Stride-scaled green Super Glue wireframes
            int glueCount = Math.min(snap.glueProxyMins().size(), snap.glueProxyMaxs().size());
            for (int i = 0; i < glueCount; i++) {
                BlockPos lo = snap.glueProxyMins().get(i);
                BlockPos hi = snap.glueProxyMaxs().get(i);
                AABB box = new AABB(lo.getX(), lo.getY(), lo.getZ(), hi.getX() + 1, hi.getY() + 1, hi.getZ() + 1).inflate(0.03);
                LevelRenderer.renderLineBox(poseStack, lines, box, 0.25f, 0.92f, 0.42f, alpha);
            }

            // 4. Cyan/gold Belt & Chain connector beams across exploded air gaps
            int connCount = Math.min(snap.connectorStarts().size(), snap.connectorEnds().size());
            for (int i = 0; i < connCount; i++) {
                BlockPos s = snap.connectorStarts().get(i);
                BlockPos e = snap.connectorEnds().get(i);
                drawSegment(
                    poseStack, lines,
                    s.getX() + 0.5f, s.getY() + 0.5f, s.getZ() + 0.5f,
                    e.getX() + 0.5f, e.getY() + 0.5f, e.getZ() + 0.5f,
                    0.20f, 0.92f, 0.95f, 0.95f
                );
            }

            // 5. Synchronized 3D Center of Mass (CoM) crosshairs
            if ((snap.overlayMask() & (1 << OverlayFlag.COM_MARKER.ordinal())) != 0) {
                drawCrosshair(poseStack, lines, (float) snap.comRealX(), (float) snap.comRealY(), (float) snap.comRealZ(), 0.75f);
                drawCrosshair(poseStack, lines, (float) snap.comProxyX(), (float) snap.comProxyY(), (float) snap.comProxyZ(), 1.15f);
            }

            // 6. Personal Virtual Drafting Floor blueprint grid
            CutawayRoomManager.VirtualFloorSpec floorSpec = ClientOverlayState.virtualFloorSpec();
            if (floorSpec != null && floorSpec.floorY() != null && floorSpec.proxyWorldBounds() != null) {
                renderDraftingFloorGrid(poseStack, lines, floorSpec.proxyWorldBounds(), floorSpec.floorY(), alpha * 0.7f);
            }

            // 6b. Very faint open-seam gap indicators so open cuts remain subtly visible
            int seamPlanes = Math.min(snap.seamPlaneMins().size(), snap.seamPlaneMaxs().size());
            for (int i = 0; i < seamPlanes; i++) {
                BlockPos lo = snap.seamPlaneMins().get(i);
                BlockPos hi = snap.seamPlaneMaxs().get(i);
                AABB seamBox = new AABB(
                    lo.getX(), lo.getY(), lo.getZ(),
                    hi.getX() + 1.0, hi.getY() + 1.0, hi.getZ() + 1.0
                ).deflate(0.04);
                LevelRenderer.renderLineBox(poseStack, lines, seamBox, 0.95f, 0.80f, 0.35f, 0.22f);
            }
        }

        // 7. Diagnostic Flashes (Auto-Glue ground blockers, newly spawned glue boxes, Dry-Run changes & grey skipped BEs)
        for (ClientOverlayState.ActiveFlash flash : flashes) {
            float fade = Math.max(0.15f, 1.0f - (float) (now - flash.createdAtMs()) / (float) flash.durationMs());
            float fr = ((flash.colorRgb() >> 16) & 0xFF) / 255.0f;
            float fg = ((flash.colorRgb() >> 8) & 0xFF) / 255.0f;
            float fb = (flash.colorRgb() & 0xFF) / 255.0f;
            int n = Math.min(flash.mins().size(), flash.maxs().size());
            for (int i = 0; i < n; i++) {
                BlockPos lo = flash.mins().get(i);
                BlockPos hi = flash.maxs().get(i);
                AABB box = new AABB(lo.getX(), lo.getY(), lo.getZ(), hi.getX() + 1, hi.getY() + 1, hi.getZ() + 1).inflate(0.035);
                LevelRenderer.renderLineBox(poseStack, lines, box, fr, fg, fb, fade);
            }
        }

        // 7b. Schematic Ghost Overlay (missing = blueprint cyan, mismatched = amber)
        io.github.exotria.cutaway.mc.network.SchematicOverlayPayload schem = ClientOverlayState.schematicOverlay();
        if (schem.active()) {
            for (BlockPos pos : schem.missingProxyCoords()) {
                LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).deflate(0.06), 0.20f, 0.85f, 1.0f, alpha * 0.85f);
            }
            for (BlockPos pos : schem.mismatchedProxyCoords()) {
                LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.02), 1.0f, 0.70f, 0.15f, alpha);
            }
        }

        // 9. Timeline Hover-to-Highlight + Arrows & Rotation Arcs
        if (hoveredRow != null) {
            renderTimelineHoverOverlay(poseStack, lines, hoveredRow);
        }

        // 10. Sliding wireframe seam pulses
        float pulseIntensity = CutawayConfig.CLIENT_SPEC.isLoaded()
            ? CutawayConfig.CLIENT.seamPulseIntensity.get().floatValue()
            : 0.85f;
        for (ClientOverlayState.ActivePulse p : pulses) {
            float progress = Math.min(1.0f, (now - p.createdAtMs()) / 400.0f);
            float fade = (1.0f - progress) * pulseIntensity;
            float slide = (p.widened() ? 1.0f : -1.0f) * progress * 0.75f;
            double ox = p.originPos().getX() + (p.axisOrdinal() == 0 ? slide : 0);
            double oy = p.originPos().getY() + (p.axisOrdinal() == 1 ? slide : 0);
            double oz = p.originPos().getZ() + (p.axisOrdinal() == 2 ? slide : 0);
            AABB plane = switch (p.axisOrdinal()) {
                case 0 -> new AABB(ox, oy - 2, oz - 2, ox + 0.08, oy + 3, oz + 3);
                case 1 -> new AABB(ox - 2, oy, oz - 2, ox + 3, oy + 0.08, oz + 3);
                default -> new AABB(ox - 2, oy - 2, oz, ox + 3, oy + 3, oz + 0.08);
            };
            LevelRenderer.renderLineBox(poseStack, lines, plane, 0.95f, 0.78f, 0.30f, fade);
        }

        // 11. External Room Indicator (3D perimeter frame + dashed tether) for players NOT in the room
        if (hasExternalBeacons) {
            float pulse = 0.60f + 0.30f * (float) Math.sin(now * 0.004);
            for (ActiveRoomsBeaconPayload.RoomBeacon beacon : beacons) {
                if (beacon.localPlayerJoined()) continue;
                renderExternalRoomBoundary(poseStack, lines, beacon, pulse);
            }
        }

        poseStack.popPose();
        buffers.endBatch(RenderType.lines());

        // 12. Floating billboarded world-space entrance label over active rooms for outsiders
        if (hasExternalBeacons) {
            Camera camera = event.getCamera();
            for (ActiveRoomsBeaconPayload.RoomBeacon beacon : beacons) {
                if (beacon.localPlayerJoined()) continue;
                renderExternalRoomBillboard(poseStack, buffers, mc.font, camera, beacon);
            }
            buffers.endBatch();
        }
    }

    /**
     * Renders a compact Create-styled proximity HUD prompt at the top of the screen when the player
     * is near (or looking at) an active Cutaway room that they have not yet entered.
     */
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui) {
            return;
        }
        List<ActiveRoomsBeaconPayload.RoomBeacon> beacons = ClientOverlayState.roomBeacons();
        if (beacons.isEmpty()) {
            return;
        }

        boolean lookingAtProxy = false;
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            lookingAtProxy = mc.level.getBlockState(bhr.getBlockPos()).is(CutawayRegistries.PROXY_BLOCK.get());
        }

        ActiveRoomsBeaconPayload.RoomBeacon nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        Vec3 eye = mc.player.getEyePosition();
        for (ActiveRoomsBeaconPayload.RoomBeacon b : beacons) {
            if (b.localPlayerJoined()) continue;
            double cx = (b.proxyMin().getX() + b.proxyMax().getX() + 1.0) * 0.5;
            double cy = (b.proxyMin().getY() + b.proxyMax().getY() + 1.0) * 0.5;
            double cz = (b.proxyMin().getZ() + b.proxyMax().getZ() + 1.0) * 0.5;
            double dSq = eye.distanceToSqr(cx, cy, cz);
            double realSq = eye.distanceToSqr(
                b.realCenter().getX() + 0.5, b.realCenter().getY() + 0.5, b.realCenter().getZ() + 0.5
            );
            double best = Math.min(dSq, realSq);
            if (best < nearestDistSq) {
                nearestDistSq = best;
                nearest = b;
            }
        }

        if (nearest == null || (!lookingAtProxy && nearestDistSq > 32.0 * 32.0)) {
            return;
        }

        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;
        int distMeters = (int) Math.round(Math.sqrt(nearestDistSq));
        String title = lookingAtProxy
            ? "\u2726 Active Cutaway Drafting Room"
            : "\u2726 Cutaway Drafting Room Nearby (" + distMeters + "m)";
        String subtitle = lookingAtProxy
            ? "Right-Click this proxy block to enter & collaborate"
            : "Right-Click the glowing proxy workspace or contraption to enter";
        String members = nearest.memberCount() > 0 ? "Active: " + nearest.membersLabel() : "Open workspace";

        int textW = Math.max(font.width(title), Math.max(font.width(subtitle), font.width(members)));
        int boxW = Math.min(g.guiWidth() - 16, textW + 22);
        int boxH = 34;
        int left = (g.guiWidth() - boxW) / 2;
        int top = 12;

        g.fill(left, top, left + boxW, top + boxH, 0xCC112235);
        g.renderOutline(left, top, boxW, boxH, lookingAtProxy ? 0xFF5EC8FF : 0xFFD2A84C);
        g.fill(left + 1, top + 1, left + boxW - 1, top + 13, 0x771C3854);

        g.drawCenteredString(font, title, left + boxW / 2, top + 3, 0xFFFFE5A8);
        g.drawCenteredString(font, subtitle, left + boxW / 2, top + 15, lookingAtProxy ? 0xFF8BE4FF : 0xFFE3EEF8);

        g.pose().pushPose();
        g.pose().translate(left + boxW / 2.0f, top + 25.5f, 0);
        g.pose().scale(0.80f, 0.80f, 1.0f);
        g.drawString(font, members, -font.width(members) / 2, 0, 0xFF9EC4E2, false);
        g.pose().popPose();
    }

    private static void renderExternalRoomBoundary(
        PoseStack poseStack,
        VertexConsumer lines,
        ActiveRoomsBeaconPayload.RoomBeacon beacon,
        float pulse
    ) {
        BlockPos lo = beacon.proxyMin();
        BlockPos hi = beacon.proxyMax();
        double minX = lo.getX() - 0.35;
        double minY = lo.getY() - 0.35;
        double minZ = lo.getZ() - 0.35;
        double maxX = hi.getX() + 1.35;
        double maxY = hi.getY() + 1.35;
        double maxZ = hi.getZ() + 1.35;

        // Soft blueprint cyan outer perimeter + warm brass inner trim
        LevelRenderer.renderLineBox(
            poseStack, lines, new AABB(minX, minY, minZ, maxX, maxY, maxZ),
            0.30f, 0.82f, 1.0f, pulse * 0.72f
        );
        LevelRenderer.renderLineBox(
            poseStack, lines, new AABB(minX + 0.08, minY + 0.08, minZ + 0.08, maxX - 0.08, maxY - 0.08, maxZ - 0.08),
            0.95f, 0.78f, 0.32f, pulse * 0.45f
        );

        // Dashed tether linking the original frozen contraption to the active proxy workspace
        float rx = beacon.realCenter().getX() + 0.5f;
        float ry = beacon.realCenter().getY() + 0.5f;
        float rz = beacon.realCenter().getZ() + 0.5f;
        float px = (float) ((minX + maxX) * 0.5);
        float py = (float) ((minY + maxY) * 0.5);
        float pz = (float) ((minZ + maxZ) * 0.5);
        int dashes = 10;
        for (int i = 0; i < dashes; i += 2) {
            float t0 = (float) i / dashes;
            float t1 = (float) Math.min(dashes, i + 1) / dashes;
            drawSegment(
                poseStack, lines,
                rx + (px - rx) * t0, ry + (py - ry) * t0, rz + (pz - rz) * t0,
                rx + (px - rx) * t1, ry + (py - ry) * t1, rz + (pz - rz) * t1,
                0.40f, 0.88f, 1.0f, pulse * 0.65f
            );
        }
    }

    private static void renderExternalRoomBillboard(
        PoseStack poseStack,
        MultiBufferSource buffers,
        Font font,
        Camera camera,
        ActiveRoomsBeaconPayload.RoomBeacon beacon
    ) {
        double cx = (beacon.proxyMin().getX() + beacon.proxyMax().getX() + 1.0) * 0.5;
        double cy = beacon.proxyMax().getY() + 1.85;
        double cz = (beacon.proxyMin().getZ() + beacon.proxyMax().getZ() + 1.0) * 0.5;
        Vec3 cam = camera.getPosition();
        double distSq = cam.distanceToSqr(cx, cy, cz);
        if (distSq > 64.0 * 64.0) {
            return;
        }

        String line1 = beacon.memberCount() > 0
            ? "\u2726 Cutaway Drafting Room (" + beacon.membersLabel() + ")"
            : "\u2726 Cutaway Drafting Room";
        String line2 = "Right-Click to Enter";

        float scale = (float) Math.max(0.025, Math.min(0.055, Math.sqrt(distSq) * 0.0024));
        poseStack.pushPose();
        poseStack.translate(cx - cam.x, cy - cam.y, cz - cam.z);
        poseStack.mulPose(camera.rotation());
        poseStack.scale(scale, -scale, scale);

        int bg = 0xB8112235;
        float x1 = -font.width(line1) / 2.0f;
        float x2 = -font.width(line2) / 2.0f;
        font.drawInBatch(
            Component.literal(line1), x1, -10, 0xFFFFE5A8, false,
            poseStack.last().pose(), buffers, Font.DisplayMode.NORMAL, bg, LightTexture.FULL_BRIGHT
        );
        font.drawInBatch(
            Component.literal(line2), x2, 1, 0xFF7BE3FF, false,
            poseStack.last().pose(), buffers, Font.DisplayMode.NORMAL, bg, LightTexture.FULL_BRIGHT
        );
        poseStack.popPose();
    }

    /**
     * Renders a unit block wireframe box aligned exactly to the containing Sable sub-level's
     * interpolated {@code renderPose(partialTick)} (handling arbitrary yaw/pitch/roll/scale and
     * fractional sub-block offsets in double precision), or falls back to world-space when not
     * inside a Sable plot.
     */
    private static void renderSublevelAlignedBox(
        PoseStack poseStack,
        VertexConsumer lines,
        Vec3 cam,
        float partialTick,
        BlockPos pos,
        double inflate,
        float r, float g, float b, float a
    ) {
        ClientSubLevelAccess sub = Sable.HELPER.getContainingClient(pos);
        if (sub != null) {
            Pose3dc pose = sub.renderPose(partialTick);
            Vector3d worldOrigin = pose.transformPosition(
                new Vector3d(pos.getX(), pos.getY(), pos.getZ()),
                new Vector3d()
            );
            Quaterniondc q = pose.orientation();
            Vector3dc s = pose.scale();
            poseStack.pushPose();
            poseStack.translate(worldOrigin.x - cam.x, worldOrigin.y - cam.y, worldOrigin.z - cam.z);
            poseStack.mulPose(new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w()));
            poseStack.scale((float) s.x(), (float) s.y(), (float) s.z());
            LevelRenderer.renderLineBox(
                poseStack, lines,
                new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0).inflate(inflate),
                r, g, b, a
            );
            poseStack.popPose();
        } else {
            poseStack.pushPose();
            poseStack.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
            LevelRenderer.renderLineBox(
                poseStack, lines,
                new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0).inflate(inflate),
                r, g, b, a
            );
            poseStack.popPose();
        }
    }

    private static Vec3 sublevelBlockCenterToWorld(BlockPos pos, float partialTick) {
        ClientSubLevelAccess sub = Sable.HELPER.getContainingClient(pos);
        if (sub != null) {
            Vector3d c = sub.renderPose(partialTick).transformPosition(
                new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
                new Vector3d()
            );
            return new Vec3(c.x, c.y, c.z);
        }
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private static void drawCrosshair(PoseStack poseStack, VertexConsumer lines, float cx, float cy, float cz, float arm) {
        drawSegment(poseStack, lines, cx - arm, cy, cz, cx + arm, cy, cz, 1.0f, 0.85f, 0.15f, 1.0f);
        drawSegment(poseStack, lines, cx, cy - arm, cz, cx, cy + arm, cz, 1.0f, 0.85f, 0.15f, 1.0f);
        drawSegment(poseStack, lines, cx, cy, cz - arm, cx, cy, cz + arm, 1.0f, 0.85f, 0.15f, 1.0f);
        LevelRenderer.renderLineBox(poseStack, lines, new AABB(cx - 0.18, cy - 0.18, cz - 0.18, cx + 0.18, cy + 0.18, cz + 0.18), 1.0f, 0.55f, 0.10f, 1.0f);
    }

    private static void renderDraftingFloorGrid(
        PoseStack poseStack,
        VertexConsumer lines,
        IntBounds proxyBounds,
        int floorY,
        float alpha
    ) {
        IntBounds fp = DraftingFloorMath.floorFootprint(proxyBounds, floorY);
        float y = floorY + 0.0625f;
        float minX = fp.min().x();
        float maxX = fp.max().x() + 1.0f;
        float minZ = fp.min().z();
        float maxZ = fp.max().z() + 1.0f;

        LevelRenderer.renderLineBox(poseStack, lines, new AABB(minX, floorY, minZ, maxX, y, maxZ), 0.90f, 0.72f, 0.28f, alpha);
        for (int x = fp.min().x(); x <= fp.max().x() + 1; x += 2) {
            drawSegment(poseStack, lines, x, y, minZ, x, y, maxZ, 0.35f, 0.78f, 1.0f, alpha * 0.65f);
        }
        for (int z = fp.min().z(); z <= fp.max().z() + 1; z += 2) {
            drawSegment(poseStack, lines, minX, y, z, maxX, y, z, 0.35f, 0.78f, 1.0f, alpha * 0.65f);
        }
    }

    private static void renderTimelineHoverOverlay(
        PoseStack poseStack,
        VertexConsumer lines,
        RoomSnapshotPayload.TimelineRow row
    ) {
        float r = ((row.actorColor() >> 16) & 0xFF) / 255.0f;
        float g = ((row.actorColor() >> 8) & 0xFF) / 255.0f;
        float b = (row.actorColor() & 0xFF) / 255.0f;
        List<BlockPos> coords = row.footprintProxyCoords();
        if (coords.isEmpty()) return;

        double sumX = 0, sumY = 0, sumZ = 0;
        for (BlockPos pos : coords) {
            LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.03), r, g, b, 0.95f);
            sumX += pos.getX() + 0.5;
            sumY += pos.getY() + 0.5;
            sumZ += pos.getZ() + 0.5;
        }
        float cx = (float) (sumX / coords.size());
        float cy = (float) (sumY / coords.size());
        float cz = (float) (sumZ / coords.size());

        if ("TRANSLATE".equals(row.visualOpType())) {
            BlockPos d = row.visualDeltaOrPivot();
            float ex = cx + d.getX() * 1.6f;
            float ey = cy + d.getY() * 1.6f;
            float ez = cz + d.getZ() * 1.6f;
            drawSegment(poseStack, lines, cx, cy, cz, ex, ey, ez, 1.0f, 0.85f, 0.25f, 1.0f);
            LevelRenderer.renderLineBox(poseStack, lines, new AABB(ex - 0.12, ey - 0.12, ez - 0.12, ex + 0.12, ey + 0.12, ez + 0.12), 1.0f, 0.85f, 0.25f, 1.0f);
        } else if ("ROTATE".equals(row.visualOpType())) {
            BlockPos pivot = row.visualDeltaOrPivot();
            float px = pivot.getX() + 0.5f;
            float py = pivot.getY() + 0.5f;
            float pz = pivot.getZ() + 0.5f;
            float ar = row.visualAxisOrdinal() == 0 ? 1.0f : 0.25f;
            float ag = row.visualAxisOrdinal() == 1 ? 1.0f : 0.25f;
            float ab = row.visualAxisOrdinal() == 2 ? 1.0f : 0.25f;
            int segments = 12;
            float radius = 1.6f;
            double sweep = (Math.PI / 2.0) * (row.visualQuarterTurns() == 0 ? 1 : row.visualQuarterTurns());
            for (int i = 0; i < segments; i++) {
                double a0 = (sweep * i) / segments;
                double a1 = (sweep * (i + 1)) / segments;
                float[] p0 = arcPoint(row.visualAxisOrdinal(), px, py, pz, radius, a0);
                float[] p1 = arcPoint(row.visualAxisOrdinal(), px, py, pz, radius, a1);
                drawSegment(poseStack, lines, p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], ar, ag, ab, 1.0f);
            }
        }
    }

    private static float[] arcPoint(int axisOrdinal, float px, float py, float pz, float radius, double angle) {
        float c = (float) Math.cos(angle) * radius;
        float s = (float) Math.sin(angle) * radius;
        return switch (axisOrdinal) {
            case 0 -> new float[] { px, py + c, pz + s };
            case 2 -> new float[] { px + c, py + s, pz };
            default -> new float[] { px + c, py, pz + s };
        };
    }

    private static void drawSegment(
        PoseStack poseStack,
        VertexConsumer lines,
        float x0, float y0, float z0,
        float x1, float y1, float z1,
        float r, float g, float b, float a
    ) {
        PoseStack.Pose pose = poseStack.last();
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1e-4f ? dx / len : 0f;
        float ny = len > 1e-4f ? dy / len : 1f;
        float nz = len > 1e-4f ? dz / len : 0f;
        lines.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        lines.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }

    public static void onRenderBlockHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return;

        BlockHitResult hit = event.getTarget();
        BlockPos proxyPos = hit.getBlockPos();
        if (!level.getBlockState(proxyPos).is(CutawayRegistries.PROXY_BLOCK.get())) return;
        if (!(level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe)) return;

        net.minecraft.world.item.ItemStack held = player.getMainHandItem();
        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        VertexConsumer lines = event.getMultiBufferSource().getBuffer(RenderType.lines());

        // 1. Live Drafting Multitool previews (Seam Separator, Slide Push/Pull, Rotate)
        if (held.is(CutawayRegistries.DRAFTING_MULTITOOL.get())) {
            io.github.exotria.cutaway.mc.item.MultitoolMode mode =
                io.github.exotria.cutaway.mc.item.DraftingMultitoolItem.getMode(held);
            if (mode == io.github.exotria.cutaway.mc.item.MultitoolMode.SEAM_SEPARATOR) {
                Direction seamDir = io.github.exotria.cutaway.mc.item.DraftingMultitoolItem.resolveSeamDirection(
                    proxyPos, hit.getDirection(), hit.getLocation()
                );
                boolean reducing = player.isShiftKeyDown();
                float r = reducing ? 0.25f : 1.0f;
                float g = reducing ? 0.85f : 0.78f;
                float b = reducing ? 1.0f : 0.18f;

                // Compute camera-relative translation in double precision before passing to float PoseStack
                // (Sable plot coordinates are ~10^7 where 32-bit float loses sub-block precision).
                poseStack.pushPose();
                poseStack.translate(proxyPos.getX() - cam.x, proxyPos.getY() - cam.y, proxyPos.getZ() - cam.z);

                double planeCoord = seamDir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0;
                double pad = 0.22;
                double t = 0.025;
                AABB seamPlane = switch (seamDir.getAxis()) {
                    case X -> new AABB(planeCoord - t, -pad, -pad, planeCoord + t, 1.0 + pad, 1.0 + pad);
                    case Y -> new AABB(-pad, planeCoord - t, -pad, 1.0 + pad, planeCoord + t, 1.0 + pad);
                    case Z -> new AABB(-pad, -pad, planeCoord - t, 1.0 + pad, 1.0 + pad, planeCoord + t);
                };
                LevelRenderer.renderLineBox(poseStack, lines, seamPlane, r, g, b, 0.95f);

                // Highlight the exact intersection line on the clicked face for unmistakable edge feedback
                Direction clickedFace = hit.getDirection();
                if (clickedFace.getAxis() != seamDir.getAxis()) {
                    double fc = clickedFace.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.015 : -0.015;
                    float x0 = 0, y0 = 0, z0 = 0, x1 = 1, y1 = 1, z1 = 1;
                    switch (seamDir.getAxis()) {
                        case X -> x0 = x1 = (float) planeCoord;
                        case Y -> y0 = y1 = (float) planeCoord;
                        case Z -> z0 = z1 = (float) planeCoord;
                    }
                    switch (clickedFace.getAxis()) {
                        case X -> x0 = x1 = (float) fc;
                        case Y -> y0 = y1 = (float) fc;
                        case Z -> z0 = z1 = (float) fc;
                    }
                    drawSegment(poseStack, lines, x0, y0, z0, x1, y1, z1, 1.0f, 1.0f, 1.0f, 1.0f);
                }
                poseStack.popPose();
                return;
            }
            if (mode == io.github.exotria.cutaway.mc.item.MultitoolMode.TRANSFORM) {
                renderSlideTransformPreview(poseStack, lines, cam, proxyPos, hit.getDirection(), player.isShiftKeyDown());
                return;
            }
            if (mode == io.github.exotria.cutaway.mc.item.MultitoolMode.ROTATE) {
                renderRotatePreview(poseStack, lines, cam, proxyPos, hit.getDirection(), player.isShiftKeyDown());
                return;
            }
        }

        // 2. Stride-aligned BlockItem placement preview highlight (double-precision relative offset)
        if (!(held.getItem() instanceof BlockItem)) return;

        Direction face = hit.getDirection();
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        int step = switch (face.getAxis()) {
            case X -> Math.max(1, snap.strideX());
            case Y -> Math.max(1, snap.strideY());
            case Z -> Math.max(1, snap.strideZ());
        };

        BlockPos previewProxyPos = proxyPos.relative(face, step);
        BlockPos realTargetPos = proxyBe.getTargetLocalPos().relative(face);
        boolean occupied = level.isLoaded(realTargetPos) && !isReplaceableOrAir(level.getBlockState(realTargetPos));

        poseStack.pushPose();
        poseStack.translate(previewProxyPos.getX() - cam.x, previewProxyPos.getY() - cam.y, previewProxyPos.getZ() - cam.z);
        AABB unitBox = new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0).inflate(0.01);
        if (occupied) {
            LevelRenderer.renderLineBox(poseStack, lines, unitBox, 1.0f, 0.2f, 0.2f, 0.9f);
        } else {
            LevelRenderer.renderLineBox(poseStack, lines, unitBox, 0.25f, 0.85f, 1.0f, 0.85f);
        }
        poseStack.popPose();
    }

    /**
     * Renders live 3D push/pull preview arrows and destination ghost wireframes when aiming at a
     * proxy block in Slide / Transform mode.
     */
    private static void renderSlideTransformPreview(
        PoseStack poseStack,
        VertexConsumer lines,
        Vec3 cam,
        BlockPos proxyPos,
        Direction clickedFace,
        boolean pull
    ) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        Direction moveDir = pull ? clickedFace : clickedFace.getOpposite();
        int step = switch (moveDir.getAxis()) {
            case X -> Math.max(1, snap.strideX());
            case Y -> Math.max(1, snap.strideY());
            case Z -> Math.max(1, snap.strideZ());
        };

        List<BlockPos> scope = snap.selectedProxyCoords().contains(proxyPos)
            ? snap.selectedProxyCoords()
            : List.of(proxyPos);

        // Warm gold for Push, crisp aqua-cyan for Shift-Pull
        float r = pull ? 0.25f : 1.0f;
        float g = pull ? 0.90f : 0.78f;
        float b = pull ? 1.0f : 0.22f;

        float fx = clickedFace.getStepX();
        float fy = clickedFace.getStepY();
        float fz = clickedFace.getStepZ();
        float mx = moveDir.getStepX();
        float my = moveDir.getStepY();
        float mz = moveDir.getStepZ();

        long now = System.currentTimeMillis();
        float anim = ((now % 950L) / 950.0f);
        float glide = anim * 0.35f;

        poseStack.pushPose();
        poseStack.translate(proxyPos.getX() - cam.x, proxyPos.getY() - cam.y, proxyPos.getZ() - cam.z);

        // 1. Primary 3D directional arrow anchored right on the aimed face (always unobstructed)
        float baseX = 0.5f + fx * 0.54f;
        float baseY = 0.5f + fy * 0.54f;
        float baseZ = 0.5f + fz * 0.54f;
        if (pull) {
            // Pull: arrow springs outward from face along clickedFace
            draw3DArrow(
                poseStack, lines,
                baseX, baseY, baseZ,
                baseX + mx * 0.95f, baseY + my * 0.95f, baseZ + mz * 0.95f,
                0.22f, r, g, b, 0.98f
            );
            // Animated leading chevron gliding outward
            drawChevron(
                poseStack, lines,
                baseX + mx * (0.72f + glide), baseY + my * (0.72f + glide), baseZ + mz * (0.72f + glide),
                mx, my, mz, 0.20f, r, g, b, (1.0f - anim) * 0.9f
            );
        } else {
            // Push: arrow points inward toward the clicked face to show pushing the block away
            float tailX = 0.5f + fx * 1.48f;
            float tailY = 0.5f + fy * 1.48f;
            float tailZ = 0.5f + fz * 1.48f;
            draw3DArrow(
                poseStack, lines,
                tailX, tailY, tailZ,
                baseX, baseY, baseZ,
                0.22f, r, g, b, 0.98f
            );
            // Animated chevron gliding into the face
            drawChevron(
                poseStack, lines,
                tailX + mx * (0.20f + glide), tailY + my * (0.20f + glide), tailZ + mz * (0.20f + glide),
                mx, my, mz, 0.20f, r, g, b, (1.0f - anim) * 0.9f
            );
        }

        // 2. Compute selection bounds relative to proxyPos & draw an exit arrow on the leading side of the selection
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        int ghostLimit = Math.min(scope.size(), 256);
        for (int i = 0; i < scope.size(); i++) {
            BlockPos p = scope.get(i);
            int rx = p.getX() - proxyPos.getX();
            int ry = p.getY() - proxyPos.getY();
            int rz = p.getZ() - proxyPos.getZ();
            if (rx < minX) minX = rx;
            if (ry < minY) minY = ry;
            if (rz < minZ) minZ = rz;
            if (rx > maxX) maxX = rx;
            if (ry > maxY) maxY = ry;
            if (rz > maxZ) maxZ = rz;

            if (i < ghostLimit) {
                AABB dest = new AABB(
                    rx + mx * step, ry + my * step, rz + mz * step,
                    rx + mx * step + 1.0, ry + my * step + 1.0, rz + mz * step + 1.0
                ).deflate(0.06);
                LevelRenderer.renderLineBox(poseStack, lines, dest, r, g, b, 0.34f);
            }
        }

        // Secondary exit arrow emerging from the leading face of the selection bounds when pushing or moving >1 block
        if (!pull || scope.size() > 1) {
            float cx = (minX + maxX + 1.0f) * 0.5f;
            float cy = (minY + maxY + 1.0f) * 0.5f;
            float cz = (minZ + maxZ + 1.0f) * 0.5f;
            float ex = mx > 0 ? (maxX + 1.08f) : (mx < 0 ? (minX - 0.08f) : cx);
            float ey = my > 0 ? (maxY + 1.08f) : (my < 0 ? (minY - 0.08f) : cy);
            float ez = mz > 0 ? (maxZ + 1.08f) : (mz < 0 ? (minZ - 0.08f) : cz);
            draw3DArrow(
                poseStack, lines,
                ex, ey, ez,
                ex + mx * 0.90f, ey + my * 0.90f, ez + mz * 0.90f,
                0.20f, r, g, b, 0.85f
            );
        }

        poseStack.popPose();
    }

    /**
     * Renders a live 3D rotation preview when aiming at a proxy block in Rotate mode:
     * <ul>
     *   <li>Color-coded Axis of Rotation rod (Red = X, Green = Y, Blue = Z) through the exact pivot</li>
     *   <li>Gold pivot diamond/cube distinguishing Center Pivot vs Hinge Pivot</li>
     *   <li>Animated curved 3D spin arrows orbiting around the axis in the exact click direction
     *       (reversing instantaneously when holding Shift)</li>
     *   <li>Subtle rotated destination ghost wireframes when stride is uniform</li>
     * </ul>
     */
    private static void renderRotatePreview(
        PoseStack poseStack,
        VertexConsumer lines,
        Vec3 cam,
        BlockPos proxyPos,
        Direction clickedFace,
        boolean reverse
    ) {
        RoomSnapshotPayload snap = ClientOverlayState.latestSnapshot();
        List<BlockPos> scope = snap.selectedProxyCoords().contains(proxyPos)
            ? snap.selectedProxyCoords()
            : List.of(proxyPos);

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : scope) {
            int rx = p.getX() - proxyPos.getX();
            int ry = p.getY() - proxyPos.getY();
            int rz = p.getZ() - proxyPos.getZ();
            if (rx < minX) minX = rx;
            if (ry < minY) minY = ry;
            if (rz < minZ) minZ = rz;
            if (rx > maxX) maxX = rx;
            if (ry > maxY) maxY = ry;
            if (rz > maxZ) maxZ = rz;
        }

        // Exact pivot matching server CutawayRoomManager#handleRotateClick
        int pivX;
        int pivY;
        int pivZ;
        if (scope.size() == 1 || snap.useHingePivot()) {
            pivX = 0;
            pivY = 0;
            pivZ = 0;
        } else {
            pivX = Math.floorDiv(minX + maxX, 2);
            pivY = Math.floorDiv(minY + maxY, 2);
            pivZ = Math.floorDiv(minZ + maxZ, 2);
        }
        float px = pivX + 0.5f;
        float py = pivY + 0.5f;
        float pz = pivZ + 0.5f;

        Direction.Axis axis = clickedFace.getAxis();
        int baseSign = clickedFace.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
        int quarterTurns = reverse ? -baseSign : baseSign;

        // Color-coded CAD axis rod: X = red-coral, Y = emerald-green, Z = sapphire-blue
        float axR = axis == Direction.Axis.X ? 1.0f : 0.25f;
        float axG = axis == Direction.Axis.Y ? 0.96f : 0.32f;
        float axB = axis == Direction.Axis.Z ? 1.0f : 0.26f;

        // Spin arrow color: warm gold-amber for CW, bright aqua-cyan when holding Shift (CCW)
        float arR = reverse ? 0.28f : 1.0f;
        float arG = reverse ? 0.92f : 0.84f;
        float arB = reverse ? 1.0f : 0.24f;

        // Basis vectors (u, v) in the plane perpendicular to axis matching IntVec3#rotateAround(+1)
        float ux, uy, uz, vx, vy, vz, axDx, axDy, axDz;
        float halfSpanPlane;
        float axisLo, axisHi;
        switch (axis) {
            case X -> {
                axDx = 1; axDy = 0; axDz = 0;
                ux = 0; uy = 1; uz = 0;
                vx = 0; vy = 0; vz = -1;
                axisLo = minX - 1.15f;
                axisHi = maxX + 2.15f;
                halfSpanPlane = Math.max(
                    Math.max(Math.abs(minY - pivY), Math.abs(maxY - pivY)),
                    Math.max(Math.abs(minZ - pivZ), Math.abs(maxZ - pivZ))
                ) + 0.5f;
            }
            case Z -> {
                axDx = 0; axDy = 0; axDz = 1;
                ux = 0; uy = 1; uz = 0;
                vx = 1; vy = 0; vz = 0;
                axisLo = minZ - 1.15f;
                axisHi = maxZ + 2.15f;
                halfSpanPlane = Math.max(
                    Math.max(Math.abs(minX - pivX), Math.abs(maxX - pivX)),
                    Math.max(Math.abs(minY - pivY), Math.abs(maxY - pivY))
                ) + 0.5f;
            }
            default -> { // Y
                axDx = 0; axDy = 1; axDz = 0;
                ux = 1; uy = 0; uz = 0;
                vx = 0; vy = 0; vz = 1;
                axisLo = minY - 1.15f;
                axisHi = maxY + 2.15f;
                halfSpanPlane = Math.max(
                    Math.max(Math.abs(minX - pivX), Math.abs(maxX - pivX)),
                    Math.max(Math.abs(minZ - pivZ), Math.abs(maxZ - pivZ))
                ) + 0.5f;
            }
        }

        long now = System.currentTimeMillis();
        double phase = quarterTurns * ((now % 2600L) / 2600.0) * Math.PI * 2.0;

        poseStack.pushPose();
        poseStack.translate(proxyPos.getX() - cam.x, proxyPos.getY() - cam.y, proxyPos.getZ() - cam.z);

        // 1. Axis of rotation rod with perpendicular end-caps
        float rx0 = axis == Direction.Axis.X ? axisLo : px;
        float ry0 = axis == Direction.Axis.Y ? axisLo : py;
        float rz0 = axis == Direction.Axis.Z ? axisLo : pz;
        float rx1 = axis == Direction.Axis.X ? axisHi : px;
        float ry1 = axis == Direction.Axis.Y ? axisHi : py;
        float rz1 = axis == Direction.Axis.Z ? axisHi : pz;
        drawSegment(poseStack, lines, rx0, ry0, rz0, rx1, ry1, rz1, axR, axG, axB, 0.98f);
        float cap = 0.16f;
        drawSegment(poseStack, lines, rx0 - ux * cap, ry0 - uy * cap, rz0 - uz * cap, rx0 + ux * cap, ry0 + uy * cap, rz0 + uz * cap, axR, axG, axB, 0.9f);
        drawSegment(poseStack, lines, rx0 - vx * cap, ry0 - vy * cap, rz0 - vz * cap, rx0 + vx * cap, ry0 + vy * cap, rz0 + vz * cap, axR, axG, axB, 0.9f);
        drawSegment(poseStack, lines, rx1 - ux * cap, ry1 - uy * cap, rz1 - uz * cap, rx1 + ux * cap, ry1 + uy * cap, rz1 + uz * cap, axR, axG, axB, 0.9f);
        drawSegment(poseStack, lines, rx1 - vx * cap, ry1 - vy * cap, rz1 - vz * cap, rx1 + vx * cap, ry1 + vy * cap, rz1 + vz * cap, axR, axG, axB, 0.9f);

        // 2. Gold pivot diamond at exact rotation pivot (pulses gently when Hinge Pivot is active)
        float pivotSize = snap.useHingePivot() ? (0.28f + 0.04f * (float) Math.sin(now * 0.008)) : 0.24f;
        drawPivotDiamond(poseStack, lines, px, py, pz, pivotSize, 1.0f, 0.88f, 0.25f, 0.98f);

        // 3. Primary animated curved 3D spin arrow ring orbiting around the axis rod
        float orbitRadius = Math.max(0.92f, halfSpanPlane + 0.45f);
        drawSpinArcRing(
            poseStack, lines,
            px, py, pz,
            ux, uy, uz, vx, vy, vz, axDx, axDy, axDz,
            orbitRadius, quarterTurns, phase,
            arR, arG, arB, 0.96f
        );

        // 4. Compact face-local spin indicator right off the aimed face so spin direction is always under crosshair
        float faceCx = 0.5f + clickedFace.getStepX() * 0.55f;
        float faceCy = 0.5f + clickedFace.getStepY() * 0.55f;
        float faceCz = 0.5f + clickedFace.getStepZ() * 0.55f;
        if (scope.size() > 1 || Math.hypot(faceCx - px, Math.hypot(faceCy - py, faceCz - pz)) > 0.2f) {
            drawSpinArcRing(
                poseStack, lines,
                faceCx, faceCy, faceCz,
                ux, uy, uz, vx, vy, vz, axDx, axDy, axDz,
                0.36f, quarterTurns, phase,
                arR, arG, arB, 0.88f
            );
        }

        // 5. Subtle rotated destination ghost wireframes when stride is uniform and selection is compact
        if (scope.size() > 1 && snap.strideX() == snap.strideY() && snap.strideY() == snap.strideZ()) {
            int ghostLimit = Math.min(scope.size(), 256);
            int steps = Math.floorMod(quarterTurns, 4);
            for (int i = 0; i < ghostLimit; i++) {
                BlockPos p = scope.get(i);
                int rx = (p.getX() - proxyPos.getX()) - pivX;
                int ry = (p.getY() - proxyPos.getY()) - pivY;
                int rz = (p.getZ() - proxyPos.getZ()) - pivZ;
                for (int s = 0; s < steps; s++) {
                    int nx = rx, ny = ry, nz = rz;
                    switch (axis) {
                        case Y -> { nx = -rz; nz = rx; }
                        case X -> { ny = rz; nz = -ry; }
                        case Z -> { nx = ry; ny = -rx; }
                    }
                    rx = nx; ry = ny; rz = nz;
                }
                int dx = pivX + rx;
                int dy = pivY + ry;
                int dz = pivZ + rz;
                AABB ghost = new AABB(dx, dy, dz, dx + 1.0, dy + 1.0, dz + 1.0).deflate(0.08);
                LevelRenderer.renderLineBox(poseStack, lines, ghost, arR, arG, arB, 0.28f);
            }
        }

        poseStack.popPose();
    }

    private static void draw3DArrow(
        PoseStack poseStack,
        VertexConsumer lines,
        float x0, float y0, float z0,
        float x1, float y1, float z1,
        float headSize,
        float r, float g, float b, float a
    ) {
        drawSegment(poseStack, lines, x0, y0, z0, x1, y1, z1, r, g, b, a);
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        dx /= len; dy /= len; dz /= len;
        drawChevron(poseStack, lines, x1, y1, z1, dx, dy, dz, headSize, r, g, b, a);
    }

    private static void drawChevron(
        PoseStack poseStack,
        VertexConsumer lines,
        float tipX, float tipY, float tipZ,
        float dx, float dy, float dz,
        float size,
        float r, float g, float b, float a
    ) {
        // Construct two unit vectors perpendicular to (dx, dy, dz)
        float px, py, pz;
        if (Math.abs(dy) < 0.9f) {
            px = -dz; py = 0; pz = dx;
        } else {
            px = 1; py = 0; pz = 0;
        }
        float plen = (float) Math.sqrt(px * px + py * py + pz * pz);
        px /= plen; py /= plen; pz /= plen;
        // Second perpendicular q = d x p
        float qx = dy * pz - dz * py;
        float qy = dz * px - dx * pz;
        float qz = dx * py - dy * px;

        float bx = tipX - dx * size;
        float by = tipY - dy * size;
        float bz = tipZ - dz * size;
        float wing = size * 0.62f;

        drawSegment(poseStack, lines, tipX, tipY, tipZ, bx + px * wing, by + py * wing, bz + pz * wing, r, g, b, a);
        drawSegment(poseStack, lines, tipX, tipY, tipZ, bx - px * wing, by - py * wing, bz - pz * wing, r, g, b, a);
        drawSegment(poseStack, lines, tipX, tipY, tipZ, bx + qx * wing, by + qy * wing, bz + qz * wing, r, g, b, a);
        drawSegment(poseStack, lines, tipX, tipY, tipZ, bx - qx * wing, by - qy * wing, bz - qz * wing, r, g, b, a);
    }

    private static void drawSpinArcRing(
        PoseStack poseStack,
        VertexConsumer lines,
        float cx, float cy, float cz,
        float ux, float uy, float uz,
        float vx, float vy, float vz,
        float axDx, float axDy, float axDz,
        float radius,
        int sign,
        double phase,
        float r, float g, float b, float a
    ) {
        int segs = 14;
        double arcSpan = Math.toRadians(125.0);
        float headSize = Math.max(0.11f, Math.min(0.24f, radius * 0.22f));

        for (int pair = 0; pair < 2; pair++) {
            double start = phase + pair * Math.PI;
            double end = start + sign * arcSpan;

            float prevX = 0, prevY = 0, prevZ = 0;
            for (int i = 0; i <= segs; i++) {
                double ang = start + (end - start) * i / segs;
                float c = (float) Math.cos(ang) * radius;
                float s = (float) Math.sin(ang) * radius;
                float x = cx + ux * c + vx * s;
                float y = cy + uy * c + vy * s;
                float z = cz + uz * c + vz * s;
                if (i > 0) {
                    float segAlpha = a * (0.45f + 0.55f * ((float) i / segs));
                    drawSegment(poseStack, lines, prevX, prevY, prevZ, x, y, z, r, g, b, segAlpha);
                }
                prevX = x; prevY = y; prevZ = z;
            }

            // Tangent unit vector at the leading tip (end) pointing in the spin direction
            float cEnd = (float) Math.cos(end);
            float sEnd = (float) Math.sin(end);
            float tx = sign * (-ux * sEnd + vx * cEnd);
            float ty = sign * (-uy * sEnd + vy * cEnd);
            float tz = sign * (-uz * sEnd + vz * cEnd);
            // Radial outward unit vector at end
            float radX = ux * cEnd + vx * sEnd;
            float radY = uy * cEnd + vy * sEnd;
            float radZ = uz * cEnd + vz * sEnd;

            float backX = prevX - tx * headSize;
            float backY = prevY - ty * headSize;
            float backZ = prevZ - tz * headSize;
            float wing = headSize * 0.60f;
            float axWing = headSize * 0.38f;

            drawSegment(poseStack, lines, prevX, prevY, prevZ, backX + radX * wing, backY + radY * wing, backZ + radZ * wing, r, g, b, a);
            drawSegment(poseStack, lines, prevX, prevY, prevZ, backX - radX * wing, backY - radY * wing, backZ - radZ * wing, r, g, b, a);
            drawSegment(poseStack, lines, prevX, prevY, prevZ, backX + axDx * axWing, backY + axDy * axWing, backZ + axDz * axWing, r, g, b, a);
            drawSegment(poseStack, lines, prevX, prevY, prevZ, backX - axDx * axWing, backY - axDy * axWing, backZ - axDz * axWing, r, g, b, a);
        }
    }

    private static void drawPivotDiamond(
        PoseStack poseStack,
        VertexConsumer lines,
        float cx, float cy, float cz,
        float s,
        float r, float g, float b, float a
    ) {
        // Octahedron wireframe centered on (cx, cy, cz)
        drawSegment(poseStack, lines, cx, cy + s, cz, cx + s, cy, cz, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy + s, cz, cx - s, cy, cz, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy + s, cz, cx, cy, cz + s, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy + s, cz, cx, cy, cz - s, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy - s, cz, cx + s, cy, cz, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy - s, cz, cx - s, cy, cz, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy - s, cz, cx, cy, cz + s, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy - s, cz, cx, cy, cz - s, r, g, b, a);
        drawSegment(poseStack, lines, cx + s, cy, cz, cx, cy, cz + s, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy, cz + s, cx - s, cy, cz, r, g, b, a);
        drawSegment(poseStack, lines, cx - s, cy, cz, cx, cy, cz - s, r, g, b, a);
        drawSegment(poseStack, lines, cx, cy, cz - s, cx + s, cy, cz, r, g, b, a);
    }

    private static boolean isReplaceableOrAir(BlockState state) {
        return state.isAir() || state.canBeReplaced();
    }
}
