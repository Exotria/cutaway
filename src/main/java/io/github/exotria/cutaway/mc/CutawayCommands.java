package io.github.exotria.cutaway.mc;

import com.mojang.brigadier.CommandDispatcher;
import io.github.exotria.cutaway.core.math.ViewMode;
import io.github.exotria.cutaway.mc.room.AutoGlueService;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Recovery and utility commands: {@code /cutaway status}, {@code /cutaway collapse},
 * {@code /cutaway reset}, {@code /cutaway mode <compact|stride2|deck>}, and {@code /cutaway autoglue}.
 */
public final class CutawayCommands {

    private CutawayCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("cutaway")
            .then(Commands.literal("status").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                CutawayRoomManager.get(player.serverLevel()).sendStatusSummary(player);
                return 1;
            }))
            .then(Commands.literal("collapse").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                int count = CutawayRoomManager.get(player.serverLevel()).collapseNearestOrAll(player, true);
                ctx.getSource().sendSuccess(() -> Component.literal("Collapsed " + count + " Cutaway room(s)."), true);
                return count;
            }))
            .then(Commands.literal("reset").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                int count = CutawayRoomManager.get(player.serverLevel()).collapseNearestOrAll(player, true);
                ctx.getSource().sendSuccess(() -> Component.literal("Reset " + count + " Cutaway room(s)."), true);
                return count;
            }))
            .then(Commands.literal("autoglue").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                HitResult hit = player.pick(10.0, 0.0f, false);
                if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) {
                    ctx.getSource().sendFailure(Component.literal("Look at a block on your floating contraption within 10 blocks."));
                    return 0;
                }
                boolean ok = AutoGlueService.tryAutoGlue(player.serverLevel(), player, bhr.getBlockPos());
                return ok ? 1 : 0;
            }))
            .then(Commands.literal("overlay")
                .then(Commands.literal("load")
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        return CutawayRoomManager.get(player.serverLevel()).loadSchematicOverlay(player, null) ? 1 : 0;
                    })
                    .then(Commands.argument("filename", com.mojang.brigadier.arguments.StringArgumentType.word()).executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        String fn = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "filename");
                        return CutawayRoomManager.get(player.serverLevel()).loadSchematicOverlay(player, fn) ? 1 : 0;
                    }))
                )
                .then(Commands.literal("clear").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    io.github.exotria.cutaway.mc.network.CutawayNetworking.sendToPlayer(
                        player, io.github.exotria.cutaway.mc.network.SchematicOverlayPayload.cleared()
                    );
                    ctx.getSource().sendSuccess(() -> Component.literal("Cleared Schematic Ghost Overlay."), false);
                    return 1;
                }))
            )
            .then(Commands.literal("mode")
                .then(Commands.literal("compact").executes(ctx -> switchMode(ctx.getSource(), ViewMode.COMPACT_SEAMS)))
                .then(Commands.literal("stride2").executes(ctx -> switchMode(ctx.getSource(), ViewMode.GLOBAL_STRIDE_2)))
                .then(Commands.literal("deck").executes(ctx -> switchMode(ctx.getSource(), ViewMode.DECK_SLICE)))
            )
            .then(Commands.literal("move")
                .then(Commands.argument("dx", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-64, 64))
                    .then(Commands.argument("dy", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-64, 64))
                        .then(Commands.argument("dz", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-64, 64))
                            .executes(ctx -> {
                                ServerPlayer player = ctx.getSource().getPlayerOrException();
                                int dx = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "dx");
                                int dy = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "dy");
                                int dz = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "dz");
                                return CutawayRoomManager.get(player.serverLevel()).shiftProxyRoom(player, dx, dy, dz) ? 1 : 0;
                            })))))
            .then(Commands.literal("relocate").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                return CutawayRoomManager.get(player.serverLevel()).autoRelocateProxyRoom(player) ? 1 : 0;
            }))
        );
    }

    private static int switchMode(CommandSourceStack source, ViewMode mode) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            int updated = CutawayRoomManager.get(player.serverLevel()).switchViewMode(player, mode);
            source.sendSuccess(() -> Component.literal("Updated " + updated + " room(s) to " + mode), false);
            return updated;
        } catch (Exception ex) {
            source.sendFailure(Component.literal(ex.getMessage()));
            return 0;
        }
    }
}
