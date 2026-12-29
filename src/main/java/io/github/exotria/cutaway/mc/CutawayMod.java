package io.github.exotria.cutaway.mc;

import io.github.exotria.cutaway.mc.client.CutawayClient;
import io.github.exotria.cutaway.mc.network.CutawayNetworking;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import io.github.exotria.cutaway.mc.sable.SableGuardRegistry;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main NeoForge 1.21.1 entrypoint for Cutaway.
 */
@Mod(CutawayMod.MOD_ID)
public final class CutawayMod {

    public static final String MOD_ID = "cutaway";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public CutawayMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, CutawayConfig.SERVER_SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, CutawayConfig.CLIENT_SPEC);

        CutawayRegistries.register(modEventBus);
        modEventBus.addListener(CutawayNetworking::register);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            CutawayClient.init(modEventBus);
        }

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(this::onLevelTick);
        gameBus.addListener(this::onLevelUnload);
        gameBus.addListener(this::onServerStopped);
        gameBus.addListener(this::onRegisterCommands);
        gameBus.addListener(this::onContainerClose);
    }

    private void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            CutawayRoomManager.get(serverLevel).tick();
        }
    }

    private void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            CutawayRoomManager.onLevelUnload(serverLevel);
        }
    }

    private void onServerStopped(ServerStoppedEvent event) {
        SableGuardRegistry.clearAll();
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        CutawayCommands.register(event.getDispatcher());
    }

    private void onContainerClose(PlayerContainerEvent.Close event) {
        if (event.getEntity().level() instanceof ServerLevel serverLevel) {
            CutawayRoomManager.get(serverLevel).clearForwardedTarget(event.getEntity().getUUID());
        }
    }
}
