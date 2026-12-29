package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.client.ui.MultitoolRadialScreen;
import io.github.exotria.cutaway.mc.item.DraftingMultitoolItem;
import io.github.exotria.cutaway.mc.item.MultitoolMode;
import io.github.exotria.cutaway.mc.network.SetMultitoolModePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client-only initialization: registers {@link ProxyModelLoader}, delegated {@code BlockColors},
 * world overlays, radial wheel, Alt+Scroll multitool cycling, suffocation camera fix, and
 * logout/unload cache cleanup.
 */
public final class CutawayClient {

    private CutawayClient() {}

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CutawayClient::onClientSetup);
        modEventBus.addListener(CutawayClient::onRegisterGeometryLoaders);
        modEventBus.addListener(CutawayClient::onRegisterBlockColors);
        modEventBus.addListener(CutawayClient::onRegisterRenderers);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(CutawayClient::onRenderBlockScreenEffect);
        gameBus.addListener(CutawayClient::onClientLogout);
        gameBus.addListener(CutawayClient::onClientLevelUnload);
        gameBus.addListener(CutawayClient::onMouseScroll);
        gameBus.addListener(CutawayWorldOverlayRenderer::onRenderLevelStage);
        gameBus.addListener(CutawayWorldOverlayRenderer::onRenderBlockHighlight);
        gameBus.addListener(CutawayWorldOverlayRenderer::onRenderGui);
    }

    private static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            io.github.exotria.cutaway.mc.compat.ponder.PonderCompat.register();
            net.minecraft.client.renderer.item.ItemProperties.register(
                CutawayRegistries.DRAFTING_MULTITOOL.get(),
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    io.github.exotria.cutaway.mc.CutawayMod.MOD_ID, "mode"
                ),
                (stack, level, entity, seed) -> DraftingMultitoolItem.getMode(stack).ordinal() * 0.2f
            );
        });
    }

    public static void openRadialWheel(MultitoolMode currentMode) {
        Minecraft.getInstance().setScreen(new MultitoolRadialScreen(currentMode));
    }

    private static void onRegisterGeometryLoaders(ModelEvent.RegisterGeometryLoaders event) {
        event.register(ProxyModelLoader.ID, new ProxyModelLoader());
    }

    private static void onRegisterRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CutawayRegistries.PROXY_BLOCK_ENTITY.get(), ProxyBlockEntityRenderer::new);
    }

    private static void onRegisterBlockColors(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, tintIndex) -> {
            if (level == null || pos == null) {
                return -1;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof ProxyBlockEntity proxyBe) {
                BlockState cached = proxyBe.getCachedState();
                if (!cached.isAir()) {
                    try {
                        return Minecraft.getInstance().getBlockColors().getColor(cached, level, pos, tintIndex);
                    } catch (Throwable ignored) {
                        return -1;
                    }
                }
            }
            return -1;
        }, CutawayRegistries.PROXY_BLOCK.get());
    }

    private static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !Screen.hasAltDown()) {
            return;
        }
        ItemStack held = mc.player.getMainHandItem();
        if (!held.is(CutawayRegistries.DRAFTING_MULTITOOL.get())) {
            return;
        }
        double delta = event.getScrollDeltaY();
        if (delta == 0) return;

        MultitoolMode[] all = MultitoolMode.values();
        int cur = DraftingMultitoolItem.getMode(held).ordinal();
        int step = delta > 0 ? -1 : 1;
        MultitoolMode next = all[Math.floorMod(cur + step, all.length)];
        PacketDistributor.sendToServer(new SetMultitoolModePayload(next));
        event.setCanceled(true);
    }

    private static void onRenderBlockScreenEffect(RenderBlockScreenEffectEvent event) {
        if (event.getBlockState().is(CutawayRegistries.PROXY_BLOCK.get())) {
            event.setCanceled(true);
        }
    }

    private static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientOverlayState.clearAll();
    }

    private static void onClientLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            ClientOverlayState.clearAll();
        }
    }
}
