package io.github.exotria.cutaway.mc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

/**
 * Delegates rendering of {@link RenderShape#ENTITYBLOCK_ANIMATED} proxy blocks (such as Shulker
 * Boxes, Chests, Ender Chests, Banners, Signs, and modded BER blocks that have no baked chunk
 * quads) to their vanilla/modded {@link BlockEntityRenderer} using a non-ticking client dummy BE.
 */
public final class ProxyBlockEntityRenderer implements BlockEntityRenderer<ProxyBlockEntity> {

    public ProxyBlockEntityRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(
        @NotNull ProxyBlockEntity proxyBe,
        float partialTick,
        @NotNull PoseStack poseStack,
        @NotNull MultiBufferSource bufferSource,
        int packedLight,
        int packedOverlay
    ) {
        BlockState cached = proxyBe.getCachedState();
        if (cached == null || cached.isAir() || cached.getRenderShape() != RenderShape.ENTITYBLOCK_ANIMATED) {
            return;
        }
        if (ProxyDynamicBakedModel.isFilteredOutForLocalPlayer(cached, proxyBe.getTargetLocalPos())) {
            return;
        }
        BlockEntity dummy = proxyBe.getOrCreateClientDummyBe();
        if (dummy == null) {
            return;
        }
        int light = (CutawayConfig.CLIENT_SPEC.isLoaded() && CutawayConfig.CLIENT.fullbrightProxyQuads.get())
            ? LightTexture.FULL_BRIGHT
            : packedLight;
        renderDelegate(dummy, poseStack, bufferSource, light, packedOverlay);
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> void renderDelegate(
        T dummy,
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        int packedOverlay
    ) {
        try {
            BlockEntityRenderer<T> delegate =
                (BlockEntityRenderer<T>) Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(dummy);
            if (delegate != null) {
                poseStack.pushPose();
                delegate.render(dummy, 0.0f, poseStack, bufferSource, packedLight, packedOverlay);
                poseStack.popPose();
            }
        } catch (Throwable ignored) {
            // Crash-safe isolation for third-party BERs
        }
    }
}
