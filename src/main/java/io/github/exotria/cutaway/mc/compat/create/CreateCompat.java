package io.github.exotria.cutaway.mc.compat.create;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.contraptions.glue.SuperGlueItem;
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockItem;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.ModList;

import java.util.List;

/**
 * Soft-loaded Create 6.0.10 compatibility bridge:
 * <ul>
 *   <li>{@link IWrenchable} rotation / sneak-wrench delegation</li>
 *   <li>Create Clipboard forwarding</li>
 *   <li>Two-click pairing remapping (Super Glue, Mechanical Belts, Display Links)</li>
 *   <li>{@link IHaveGoggleInformation} tooltip delegation for Engineer's Goggles</li>
 * </ul>
 */
public final class CreateCompat {

    private static final boolean LOADED = ModList.get().isLoaded("create");

    private CreateCompat() {}

    public static boolean isLoaded() {
        return LOADED;
    }

    /**
     * Attempts to handle Create tool interactions (Wrench, Clipboard, Two-Click Pairing) on a
     * proxy block by remapping the {@link UseOnContext} directly to the mirrored real coordinate.
     *
     * @return non-PASS result if Create handled the interaction, or {@link InteractionResult#PASS}
     */
    public static InteractionResult tryHandleProxyToolUse(
        ServerLevel level,
        ServerPlayer player,
        InteractionHand hand,
        ItemStack stack,
        BlockPos realPos,
        BlockHitResult remappedHit
    ) {
        if (!LOADED || stack.isEmpty()) {
            return InteractionResult.PASS;
        }
        return Impl.handleToolUse(level, player, hand, stack, realPos, remappedHit);
    }

    public static boolean delegateGoggleTooltip(
        Level level,
        BlockPos realPos,
        List<Component> tooltip,
        boolean isPlayerSneaking
    ) {
        if (!LOADED || level == null || realPos == null) {
            return false;
        }
        return Impl.delegateGoggleTooltip(level, realPos, tooltip, isPlayerSneaking);
    }

    private static final class Impl {

        static InteractionResult handleToolUse(
            ServerLevel level,
            ServerPlayer player,
            InteractionHand hand,
            ItemStack stack,
            BlockPos realPos,
            BlockHitResult remappedHit
        ) {
            Item item = stack.getItem();
            BlockState realState = level.getBlockState(realPos);
            UseOnContext remappedCtx = new UseOnContext(level, player, hand, stack, remappedHit);

            // 1. Create Wrench -> IWrenchable delegation
            if (item instanceof WrenchItem && realState.getBlock() instanceof IWrenchable wrenchable) {
                InteractionResult res = player.isShiftKeyDown()
                    ? wrenchable.onSneakWrenched(realState, remappedCtx)
                    : wrenchable.onWrenched(realState, remappedCtx);
                if (res.consumesAction()) {
                    return res;
                }
            }

            // 2. Create Clipboard & Two-Click Pairing Tools (Super Glue, Belts, Display Links)
            if (item instanceof ClipboardBlockItem
                || item instanceof SuperGlueItem
                || item instanceof BeltConnectorItem
                || item instanceof DisplayLinkBlockItem) {
                InteractionResult res = stack.useOn(remappedCtx);
                if (res.consumesAction()) {
                    return res;
                }
            }

            return InteractionResult.PASS;
        }

        static boolean delegateGoggleTooltip(
            Level level,
            BlockPos realPos,
            List<Component> tooltip,
            boolean isPlayerSneaking
        ) {
            if (!level.isLoaded(realPos)) {
                return false;
            }
            BlockEntity realBe = level.getBlockEntity(realPos);
            if (realBe instanceof IHaveGoggleInformation goggleInfo) {
                try {
                    return goggleInfo.addToGoggleTooltip(tooltip, isPlayerSneaking);
                } catch (Throwable ignored) {
                    return false;
                }
            }
            return false;
        }
    }
}
