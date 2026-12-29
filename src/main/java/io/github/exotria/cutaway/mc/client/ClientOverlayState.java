package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.client.ui.CutawayControlPanelScreen;
import io.github.exotria.cutaway.mc.network.DiagnosticFlashPayload;
import io.github.exotria.cutaway.mc.network.PingTwinPayload;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import io.github.exotria.cutaway.mc.network.SeamPulsePayload;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-only transient overlay, seam-pulse, Ping Twin tracer, Diagnostic Flash (Auto-Glue / Dry-Run),
 * Timeline hover state, and latest room snapshot cache. Strictly cleared on logout/unload.
 */
public final class ClientOverlayState {

    public record ActivePulse(BlockPos originPos, int axisOrdinal, int cutIndex, boolean widened, long createdAtMs) {}
    public record ActivePing(BlockPos realPos, BlockPos proxyPos, int color, long createdAtMs) {}
    public record ActiveFlash(int colorRgb, long durationMs, List<BlockPos> mins, List<BlockPos> maxs, long createdAtMs) {}

    private static final long PULSE_DURATION_MS = 400L;
    private static final long PING_DURATION_MS = 1600L;

    private static final List<ActivePulse> ACTIVE_PULSES = new ArrayList<>();
    private static final List<ActivePing> ACTIVE_PINGS = new ArrayList<>();
    private static final List<ActiveFlash> ACTIVE_FLASHES = new ArrayList<>();
    private static volatile RoomSnapshotPayload latestSnapshot = RoomSnapshotPayload.empty(false);
    private static volatile List<io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload.RoomBeacon> roomBeacons = List.of();
    private static volatile io.github.exotria.cutaway.mc.network.SchematicOverlayPayload schematicOverlay =
        io.github.exotria.cutaway.mc.network.SchematicOverlayPayload.cleared();
    @Nullable
    private static volatile RoomSnapshotPayload.TimelineRow hoveredTimelineRow = null;

    private ClientOverlayState() {}

    public static RoomSnapshotPayload latestSnapshot() {
        return latestSnapshot;
    }

    public static List<io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload.RoomBeacon> roomBeacons() {
        return roomBeacons;
    }

    public static void applyRoomBeacons(io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload payload) {
        roomBeacons = payload == null ? List.of() : List.copyOf(payload.rooms());
    }

    public static io.github.exotria.cutaway.mc.network.SchematicOverlayPayload schematicOverlay() {
        return schematicOverlay;
    }

    public static void applySchematicOverlay(io.github.exotria.cutaway.mc.network.SchematicOverlayPayload payload) {
        schematicOverlay = payload == null
            ? io.github.exotria.cutaway.mc.network.SchematicOverlayPayload.cleared()
            : payload;
    }

    @Nullable
    public static RoomSnapshotPayload.TimelineRow hoveredTimelineRow() {
        return hoveredTimelineRow;
    }

    public static void setHoveredTimelineRow(@Nullable RoomSnapshotPayload.TimelineRow row) {
        hoveredTimelineRow = row;
    }

    @Nullable
    public static CutawayRoomManager.VirtualFloorSpec virtualFloorSpec() {
        RoomSnapshotPayload s = latestSnapshot;
        if (!s.hasRoom() || !s.hasDraftingFloor()) {
            return null;
        }
        IntBounds bounds = new IntBounds(
            new IntVec3(s.proxyBoundsMin().getX(), s.proxyBoundsMin().getY(), s.proxyBoundsMin().getZ()),
            new IntVec3(s.proxyBoundsMax().getX(), s.proxyBoundsMax().getY(), s.proxyBoundsMax().getZ())
        );
        return new CutawayRoomManager.VirtualFloorSpec(s.draftingFloorY(), bounds);
    }

    public static void applySnapshot(RoomSnapshotPayload snapshot) {
        latestSnapshot = snapshot == null ? RoomSnapshotPayload.empty(false) : snapshot;
        Minecraft mc = Minecraft.getInstance();
        if (latestSnapshot.openScreen() && !(mc.screen instanceof CutawayControlPanelScreen)) {
            mc.setScreen(new CutawayControlPanelScreen());
        } else if (mc.screen instanceof CutawayControlPanelScreen panel) {
            panel.onSnapshotUpdated();
        }
    }

    public static synchronized void triggerSeamPulse(SeamPulsePayload payload) {
        ACTIVE_PULSES.add(new ActivePulse(
            payload.originPos(),
            payload.axisOrdinal(),
            payload.cutIndex(),
            payload.widened(),
            System.currentTimeMillis()
        ));
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            mc.level.playLocalSound(
                payload.originPos(),
                payload.widened() ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT,
                SoundSource.BLOCKS,
                0.45f,
                payload.widened() ? 1.35f : 0.95f,
                false
            );
        }
    }

    public static synchronized void triggerPingTwin(PingTwinPayload payload) {
        ACTIVE_PINGS.add(new ActivePing(payload.realPos(), payload.proxyPos(), payload.color(), System.currentTimeMillis()));
    }

    public static synchronized void triggerDiagnosticFlash(DiagnosticFlashPayload payload) {
        ACTIVE_FLASHES.add(new ActiveFlash(
            payload.colorRgb(),
            Math.max(500L, payload.durationMs()),
            payload.boxMins(),
            payload.boxMaxs(),
            System.currentTimeMillis()
        ));
    }

    public static synchronized List<ActivePulse> snapshotActivePulses() {
        long now = System.currentTimeMillis();
        Iterator<ActivePulse> it = ACTIVE_PULSES.iterator();
        while (it.hasNext()) {
            if (now - it.next().createdAtMs() > PULSE_DURATION_MS) {
                it.remove();
            }
        }
        return List.copyOf(ACTIVE_PULSES);
    }

    public static synchronized List<ActivePing> snapshotActivePings() {
        long now = System.currentTimeMillis();
        Iterator<ActivePing> it = ACTIVE_PINGS.iterator();
        while (it.hasNext()) {
            if (now - it.next().createdAtMs() > PING_DURATION_MS) {
                it.remove();
            }
        }
        return List.copyOf(ACTIVE_PINGS);
    }

    public static synchronized List<ActiveFlash> snapshotActiveFlashes() {
        long now = System.currentTimeMillis();
        Iterator<ActiveFlash> it = ACTIVE_FLASHES.iterator();
        while (it.hasNext()) {
            ActiveFlash f = it.next();
            if (now - f.createdAtMs() > f.durationMs()) {
                it.remove();
            }
        }
        return List.copyOf(ACTIVE_FLASHES);
    }

    public static synchronized void clearAll() {
        ACTIVE_PULSES.clear();
        ACTIVE_PINGS.clear();
        ACTIVE_FLASHES.clear();
        hoveredTimelineRow = null;
        roomBeacons = List.of();
        schematicOverlay = io.github.exotria.cutaway.mc.network.SchematicOverlayPayload.cleared();
        latestSnapshot = RoomSnapshotPayload.empty(false);
    }
}
