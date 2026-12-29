package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.mc.client.ui.CutawayControlPanelScreen;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import io.github.exotria.cutaway.mc.network.SeamPulsePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-only transient overlay, seam-pulse, and latest room snapshot cache.
 * Strictly cleared on logout/unload (Design Doc Section 9).
 */
public final class ClientOverlayState {

    public record ActivePulse(BlockPos originPos, int axisOrdinal, int cutIndex, boolean widened, long createdAtMs) {}

    private static final long PULSE_DURATION_MS = 400L;
    private static final List<ActivePulse> ACTIVE_PULSES = new ArrayList<>();
    private static volatile RoomSnapshotPayload latestSnapshot = RoomSnapshotPayload.empty(false);

    private ClientOverlayState() {}

    public static RoomSnapshotPayload latestSnapshot() {
        return latestSnapshot;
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

    public static synchronized void clearAll() {
        ACTIVE_PULSES.clear();
        latestSnapshot = RoomSnapshotPayload.empty(false);
    }
}
