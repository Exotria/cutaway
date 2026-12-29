package io.github.exotria.cutaway.mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * Renders Cutaway's dual-model world overlays:
 * <ul>
 *   <li>Shared per-player selection boxes on both real and proxy models</li>
 *   <li>Tier 1 always-on pulsing red {@code canSurvive} warning boxes</li>
 *   <li>Brief sliding wireframe pulses along shifted seam planes</li>
 *   <li>Stride-aligned placement wireframe target (cyan when valid, red when occupied across seam)</li>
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
        List<ClientOverlayState.ActivePulse> pulses = ClientOverlayState.snapshotActivePulses();
        if (!snap.hasRoom() && pulses.isEmpty()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        float opacity = CutawayConfig.CLIENT_SPEC.isLoaded()
            ? CutawayConfig.CLIENT.overlayOpacity.get().floatValue()
            : 0.45f;
        float alpha = Math.min(1.0f, opacity + 0.35f);

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);

        // 1. Dual-model shared selection highlights (colored per player)
        if (snap.hasRoom()) {
            int col = snap.selectionColor();
            float r = ((col >> 16) & 0xFF) / 255.0f;
            float g = ((col >> 8) & 0xFF) / 255.0f;
            float b = (col & 0xFF) / 255.0f;
            for (BlockPos pos : snap.selectedRealCoords()) {
                LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.015), r, g, b, alpha);
            }
            for (BlockPos pos : snap.selectedProxyCoords()) {
                LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.015), r, g, b, alpha);
            }

            // 2. Tier 1 Always-On Pulsing Red Support Warnings (real + proxy)
            if (!snap.invalidRealCoords().isEmpty() || !snap.invalidProxyCoords().isEmpty()) {
                float pulse = 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() * 0.008);
                for (BlockPos pos : snap.invalidRealCoords()) {
                    LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.025), 1.0f, 0.15f, 0.15f, pulse);
                }
                for (BlockPos pos : snap.invalidProxyCoords()) {
                    LevelRenderer.renderLineBox(poseStack, lines, new AABB(pos).inflate(0.025), 1.0f, 0.15f, 0.15f, pulse);
                }
            }
        }

        // 3. Sliding wireframe seam pulses
        float pulseIntensity = CutawayConfig.CLIENT_SPEC.isLoaded()
            ? CutawayConfig.CLIENT.seamPulseIntensity.get().floatValue()
            : 0.85f;
        long now = System.currentTimeMillis();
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

        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }

    /**
     * Draws the stride-aligned placement target wireframe when holding a BlockItem and hovering a
     * {@code cutaway:proxy_block}: cyan if the real destination is empty, red if occupied across seam.
     */
    public static void onRenderBlockHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) return;
        if (!(player.getMainHandItem().getItem() instanceof BlockItem)) return;

        BlockHitResult hit = event.getTarget();
        BlockPos proxyPos = hit.getBlockPos();
        if (!level.getBlockState(proxyPos).is(CutawayRegistries.PROXY_BLOCK.get())) return;
        if (!(level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe)) return;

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

        PoseStack poseStack = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        VertexConsumer lines = event.getMultiBufferSource().getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        if (occupied) {
            LevelRenderer.renderLineBox(poseStack, lines, new AABB(previewProxyPos).inflate(0.01), 1.0f, 0.2f, 0.2f, 0.9f);
        } else {
            LevelRenderer.renderLineBox(poseStack, lines, new AABB(previewProxyPos).inflate(0.01), 0.25f, 0.85f, 1.0f, 0.85f);
        }
        poseStack.popPose();
    }

    private static boolean isReplaceableOrAir(BlockState state) {
        return state.isAir() || state.canBeReplaced();
    }
}
