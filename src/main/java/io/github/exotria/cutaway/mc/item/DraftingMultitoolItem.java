package io.github.exotria.cutaway.mc.item;

import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.client.CutawayClient;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Single zero-durability Create-wrench-style Drafting Multitool supporting Open Console,
 * Project/Open, Seam Separator, Select, and Transform modes via radial wheel or Alt+Scroll.
 */
public class DraftingMultitoolItem extends Item {

    public DraftingMultitoolItem(Properties properties) {
        super(properties);
    }

    public static MultitoolMode getMode(ItemStack stack) {
        return stack.getOrDefault(CutawayRegistries.MULTITOOL_MODE.get(), MultitoolMode.PROJECT);
    }

    public static void setMode(ItemStack stack, MultitoolMode mode) {
        stack.set(CutawayRegistries.MULTITOOL_MODE.get(), mode);
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(
        @NotNull Level level,
        @NotNull Player player,
        @NotNull InteractionHand usedHand
    ) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (player.isShiftKeyDown()) {
            MultitoolMode next = getMode(stack).next();
            if (!level.isClientSide) {
                setMode(stack, next);
                player.displayClientMessage(
                    Component.literal("Cutaway Mode: ").append(next.displayName()),
                    true
                );
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        // Right-click in air opens the Create-style radial mode wheel (with Open Console at top)
        if (level.isClientSide) {
            CutawayClient.openRadialWheel(getMode(stack));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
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

        ItemStack stack = context.getItemInHand();
        MultitoolMode mode = getMode(stack);
        BlockPos clickedPos = context.getClickedPos();
        CutawayRoomManager manager = CutawayRoomManager.get(serverLevel);

        return switch (mode) {
            case OPEN_CONSOLE -> {
                manager.sendSnapshotToPlayer(serverPlayer, true);
                yield InteractionResult.SUCCESS;
            }
            case PROJECT -> {
                if (player.isShiftKeyDown()) {
                    int collapsed = manager.collapseAtPos(serverPlayer, clickedPos);
                    serverPlayer.displayClientMessage(
                        collapsed > 0
                            ? Component.translatable("cutaway.message.room_collapsed")
                            : Component.translatable("cutaway.message.no_active_room"),
                        true
                    );
                    yield InteractionResult.SUCCESS;
                }
                yield manager.openOrResumeAtPos(serverPlayer, clickedPos);
            }
            case SEAM_SEPARATOR -> {
                if (level.getBlockEntity(clickedPos) instanceof ProxyBlockEntity proxyBe) {
                    yield manager.handleSeamClick(
                        serverPlayer,
                        proxyBe,
                        context.getClickedFace(),
                        player.isShiftKeyDown()
                    );
                }
                yield InteractionResult.PASS;
            }
            case SELECT -> {
                if (level.getBlockEntity(clickedPos) instanceof ProxyBlockEntity proxyBe) {
                    yield manager.handleSelectClick(serverPlayer, proxyBe, player.isShiftKeyDown());
                }
                yield InteractionResult.PASS;
            }
            case TRANSFORM -> {
                if (level.getBlockEntity(clickedPos) instanceof ProxyBlockEntity proxyBe) {
                    yield manager.handleTransformClick(
                        serverPlayer,
                        proxyBe,
                        context.getClickedFace(),
                        player.isShiftKeyDown()
                    );
                }
                yield InteractionResult.PASS;
            }
        };
    }

    @Override
    public void appendHoverText(
        @NotNull ItemStack stack,
        @NotNull TooltipContext context,
        @NotNull List<Component> tooltipComponents,
        @NotNull TooltipFlag tooltipFlag
    ) {
        tooltipComponents.add(Component.literal("Mode: ").append(getMode(stack).displayName()));
        tooltipComponents.add(Component.literal("Right-Click air: Radial Wheel | Alt+Scroll: Cycle"));
    }
}
