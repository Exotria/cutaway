package io.github.exotria.cutaway.mc.compat.ponder;

import net.createmod.ponder.foundation.PonderIndex;
import net.neoforged.fml.ModList;

/**
 * Soft-loaded Ponder 1.0.x registration entrypoint so Cutaway stays crash-safe if Ponder is absent.
 */
public final class PonderCompat {

    private PonderCompat() {}

    public static void register() {
        if (ModList.get().isLoaded("ponder")) {
            Impl.register();
        }
    }

    private static final class Impl {
        static void register() {
            PonderIndex.addPlugin(new CutawayPonderPlugin());
        }
    }
}
