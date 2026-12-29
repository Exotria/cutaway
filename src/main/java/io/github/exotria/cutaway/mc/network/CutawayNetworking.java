package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.client.ClientOverlayState;
import io.github.exotria.cutaway.mc.item.DraftingMultitoolItem;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers all Cutaway C2S and S2C custom network payloads for NeoForge 1.21.1.
 */
public final class CutawayNetworking {

    private CutawayNetworking() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CutawayMod.MOD_ID).versioned("6");

        registrar.playToClient(
            SeamPulsePayload.TYPE,
            SeamPulsePayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.triggerSeamPulse(payload))
        );

        registrar.playToClient(
            RoomSnapshotPayload.TYPE,
            RoomSnapshotPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.applySnapshot(payload))
        );

        registrar.playToClient(
            ActiveRoomsBeaconPayload.TYPE,
            ActiveRoomsBeaconPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.applyRoomBeacons(payload))
        );

        registrar.playToClient(
            PingTwinPayload.TYPE,
            PingTwinPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.triggerPingTwin(payload))
        );

        registrar.playToClient(
            DiagnosticFlashPayload.TYPE,
            DiagnosticFlashPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.triggerDiagnosticFlash(payload))
        );

        registrar.playToClient(
            SchematicOverlayPayload.TYPE,
            SchematicOverlayPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.applySchematicOverlay(payload))
        );

        registrar.playToServer(
            SetMultitoolModePayload.TYPE,
            SetMultitoolModePayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer sp) {
                    ItemStack main = sp.getMainHandItem();
                    ItemStack off = sp.getOffhandItem();
                    ItemStack tool = main.is(CutawayRegistries.DRAFTING_MULTITOOL.get()) ? main
                        : off.is(CutawayRegistries.DRAFTING_MULTITOOL.get()) ? off : ItemStack.EMPTY;
                    if (!tool.isEmpty()) {
                        DraftingMultitoolItem.setMode(tool, payload.mode());
                        sp.displayClientMessage(
                            Component.literal("Cutaway Mode: ").append(payload.mode().displayName()),
                            true
                        );
                    }
                }
            })
        );

        registrar.playToServer(
            RoomActionPayload.TYPE,
            RoomActionPayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer sp) {
                    CutawayRoomManager.get(sp.serverLevel()).handleControlPanelAction(sp, payload);
                }
            })
        );
    }

    public static void sendToTracking(ServerLevel level, BlockPos pos, SeamPulsePayload payload) {
        PacketDistributor.sendToPlayersTrackingChunk(level, new ChunkPos(pos), payload);
    }

    public static void sendToPlayer(ServerPlayer player, RoomSnapshotPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    public static void sendToPlayer(ServerPlayer player, ActiveRoomsBeaconPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    public static void sendToPlayer(ServerPlayer player, PingTwinPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    public static void sendToPlayer(ServerPlayer player, DiagnosticFlashPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    public static void sendToPlayer(ServerPlayer player, SchematicOverlayPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }
}
