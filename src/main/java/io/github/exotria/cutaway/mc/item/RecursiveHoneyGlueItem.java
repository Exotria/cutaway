package io.github.exotria.cutaway.mc.item;

import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.room.AutoGlueService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Recursive variant of Create: Aeronautics' Honey Glue.
 * Right-clicking any block on a floating contraption verifies it is disconnected from terrain
 * and within safety caps, then recursively Honey Glues the entire structure with overlapping
 * Simulated {@code HoneyGlueEntity} volumes.
 */
public class RecursiveHoneyGlueItem extends Item {

    public RecursiveHoneyGlueItem(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull InteractionResult useOn(@NotNull UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }

        BlockPos targetPos = context.getClickedPos();
        // If clicked on a Cutaway proxy block, resolve to its mirrored real block!
        if (level.getBlockEntity(targetPos) instanceof ProxyBlockEntity proxyBe) {
            targetPos = proxyBe.getTargetLocalPos();
        }

        boolean ok = AutoGlueService.tryAutoGlue(serverLevel, serverPlayer, targetPos, context.getItemInHand());
        return ok ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    @Override
    public void appendHoverText(
        @NotNull ItemStack stack,
        @NotNull TooltipContext context,
        @NotNull List<Component> tooltipComponents,
        @NotNull TooltipFlag tooltipFlag
    ) {
        tooltipComponents.add(Component.literal("Right-Click a floating contraption to recursively Honey Glue it."));
        tooltipComponents.add(Component.literal("Aborts & highlights red if touching ground or oversized."));
    }
}
