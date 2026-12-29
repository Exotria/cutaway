package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Client-only initialization: registers {@link ProxyModelLoader}, delegated {@code BlockColors},
 * cancels suffocation screen overlays on {@code cutaway:proxy_block}, and clears client overlay
 * caches on disconnect / level unload.
 */
public final class CutawayClient {

    private CutawayClient() {}

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CutawayClient::onRegisterGeometryLoaders);
        modEventBus.addListener(CutawayClient::onRegisterBlockColors);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(CutawayClient::onRenderBlockScreenEffect);
        gameBus.addListener(CutawayClient::onClientLogout);
        gameBus.addListener(CutawayClient::onClientLevelUnload);
    }

    private static void onRegisterGeometryLoaders(ModelEvent.RegisterGeometryLoaders event) {
        event.register(ProxyModelLoader.ID, new ProxyModelLoader());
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
