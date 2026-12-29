package io.github.exotria.cutaway.mc;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Separated Server and Client configurations matching Design Doc Section 9.
 */
public final class CutawayConfig {

    public static final ModConfigSpec SERVER_SPEC;
    public static final Server SERVER;

    public static final ModConfigSpec CLIENT_SPEC;
    public static final Client CLIENT;

    static {
        ModConfigSpec.Builder sb = new ModConfigSpec.Builder();
        SERVER = new Server(sb);
        SERVER_SPEC = sb.build();

        ModConfigSpec.Builder cb = new ModConfigSpec.Builder();
        CLIENT = new Client(cb);
        CLIENT_SPEC = cb.build();
    }

    private CutawayConfig() {}

    public static final class Server {
        public final ModConfigSpec.IntValue maxVolumeBlocks;
        public final ModConfigSpec.IntValue dryRunVolumeCap;
        public final ModConfigSpec.IntValue maxTimelineEntries;
        public final ModConfigSpec.BooleanValue allowTeammateRevert;
        public final ModConfigSpec.IntValue idleAutoCollapseTicks;
        public final ModConfigSpec.DoubleValue proxyReachMultiplier;
        public final ModConfigSpec.IntValue blocksPerTickBudget;
        public final ModConfigSpec.IntValue maxAutoNudgeDistance;
        public final ModConfigSpec.IntValue autoGlueMaxBlocks;
        public final ModConfigSpec.IntValue autoGlueMaxSpan;
        public final ModConfigSpec.BooleanValue autoGlueRequiresMaterials;

        Server(ModConfigSpec.Builder b) {
            b.push("room");
            maxVolumeBlocks = b
                .comment("Maximum non-air blocks allowed in a single CutawayRoom target.")
                .defineInRange("maxVolumeBlocks", 32768, 64, 262144);
            dryRunVolumeCap = b
                .comment("Separate, smaller volume cap for Tier 2 allowlisted 1-tick Dry-Run simulations.")
                .defineInRange("dryRunVolumeCap", 4096, 64, 32768);
            maxTimelineEntries = b
                .comment("Maximum in-memory entries retained in a room's EditTimeline ring buffer.")
                .defineInRange("maxTimelineEntries", 50, 5, 500);
            allowTeammateRevert = b
                .comment("Whether teammates may trigger targeted Revert/Redo on another player's transforms.")
                .define("allowTeammateRevert", true);
            idleAutoCollapseTicks = b
                .comment("Ticks of inactivity (default 15 minutes = 18000 ticks) before clean rooms auto-collapse.")
                .defineInRange("idleAutoCollapseTicks", 18000, 1200, 72000);
            proxyReachMultiplier = b
                .comment("Scoped survival reach multiplier applied strictly when interacting with cutaway:proxy_block.")
                .defineInRange("proxyReachMultiplier", 1.85, 1.0, 3.0);
            blocksPerTickBudget = b
                .comment("Maximum proxy block updates processed per tick during OPENING/CLOSING transitions.")
                .defineInRange("blocksPerTickBudget", 512, 16, 8192);
            maxAutoNudgeDistance = b
                .comment("Maximum distance (blocks) to auto-nudge a ProxyView away from obstructing terrain on seam/stride expansion.")
                .defineInRange("maxAutoNudgeDistance", 12, 1, 64);
            b.pop();

            b.push("auto_glue");
            autoGlueMaxBlocks = b
                .comment("Maximum connected floating blocks allowed for Recursive Honey/Super Auto-Glue.")
                .defineInRange("autoGlueMaxBlocks", 2048, 8, 16384);
            autoGlueMaxSpan = b
                .comment("Maximum bounding-box side length (blocks) allowed for Recursive Floating Auto-Glue.")
                .defineInRange("autoGlueMaxSpan", 48, 4, 128);
            autoGlueRequiresMaterials = b
                .comment("When true, Survival Auto-Glue consumes Honey Bottles (1 per 64 blocks) or Super Glue durability.")
                .define("autoGlueRequiresMaterials", true);
            b.pop();
        }
    }

    public static final class Client {
        public final ModConfigSpec.DoubleValue overlayOpacity;
        public final ModConfigSpec.DoubleValue seamPulseIntensity;
        public final ModConfigSpec.BooleanValue fullbrightProxyQuads;

        Client(ModConfigSpec.Builder b) {
            b.push("visuals");
            overlayOpacity = b
                .comment("Opacity for dual-model selection and diagnostic overlays.")
                .defineInRange("overlayOpacity", 0.45, 0.05, 1.0);
            seamPulseIntensity = b
                .comment("Brightness/intensity of the sliding wireframe seam pulse.")
                .defineInRange("seamPulseIntensity", 0.85, 0.0, 1.0);
            fullbrightProxyQuads = b
                .comment("Render proxy block quads with max emissivity so enclosed interiors stay readable.")
                .define("fullbrightProxyQuads", true);
            b.pop();
        }
    }
}
