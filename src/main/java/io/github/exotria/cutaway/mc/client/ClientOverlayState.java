package io.github.exotria.cutaway.mc.client;

import io.github.exotria.cutaway.mc.network.SeamPulsePayload;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-only transient overlay & wireframe seam-pulse state, strictly cleared on logout/unload
 * (Design Doc Section 9).
 */
public final class ClientOverlayState {

    public record ActivePulse(BlockPos originPos, int axisOrdinal, int cutIndex, boolean widened, long createdAtMs) {}

    private static final long PULSE_DURATION_MS = 350L;
    private static final List<ActivePulse> ACTIVE_PULSES = new ArrayList<>();

    private ClientOverlayState() {}

    public static synchronized void triggerSeamPulse(SeamPulsePayload payload) {
        ACTIVE_PULSES.add(new ActivePulse(
            payload.originPos(),
            payload.axisOrdinal(),
            payload.cutIndex(),
            payload.widened(),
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

    public static synchronized void clearAll() {
        ACTIVE_PULSES.clear();
    }
}
