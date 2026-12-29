package io.github.exotria.cutaway.mc.room;

import io.github.exotria.cutaway.core.diagnostics.AutoGluePlanner;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.compat.create.CreateCompat;
import io.github.exotria.cutaway.mc.compat.simulated.SimulatedCompat;
import io.github.exotria.cutaway.mc.network.CutawayNetworking;
import io.github.exotria.cutaway.mc.network.DiagnosticFlashPayload;
import io.github.exotria.cutaway.mc.sable.SableSublevelAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime service backing the dedicated {@code cutaway:recursive_honey_glue} tool (and
 * {@code /cutaway autoglue} / Control Panel button).
 * Verifies the contraption is truly floating and disconnected from terrain/ground/unmovable blocks
 * and within safety caps, then spawns authentic Create: Aeronautics / Simulated
 * {@code HoneyGlueEntity} volumes (falling back to Create {@code SuperGlueEntity} if Simulated is
 * absent) with overlapping bridges, consuming {@code Recursive Honey Glue} durability in Survival.
 */
public final class AutoGlueService {

    private AutoGlueService() {}

    public static boolean tryAutoGlue(ServerLevel level, ServerPlayer player, BlockPos seedPos) {
        return tryAutoGlue(level, player, seedPos, findRecursiveGlueInInventory(player));
    }

    public static boolean tryAutoGlue(
        ServerLevel level,
        ServerPlayer player,
        BlockPos seedPos,
        @Nullable ItemStack glueToolStack
    ) {
        int maxBlocks = CutawayConfig.SERVER.autoGlueMaxBlocks.get();
        int maxSpan = CutawayConfig.SERVER.autoGlueMaxSpan.get();

        AutoGluePlanner.BlockProbe probe = new AutoGluePlanner.BlockProbe() {
            @Override
            public boolean isAirOrReplaceable(IntVec3 pos) {
                BlockPos bp = SableSublevelAdapter.toBlockPos(pos);
                if (!level.isLoaded(bp)) return true;
                BlockState state = level.getBlockState(bp);
                return state.isAir() || (state.canBeReplaced() && state.getFluidState().isEmpty());
            }

            @Override
            public boolean isGroundOrBlocker(IntVec3 pos) {
                BlockPos bp = SableSublevelAdapter.toBlockPos(pos);
                if (!level.isLoaded(bp)) return false;
                BlockState state = level.getBlockState(bp);
                if (!state.getFluidState().isEmpty()) return true;
                return state.is(CutawayTags.AUTO_GLUE_GROUND_BLOCKER) || state.is(CutawayTags.UNMOVABLE);
            }
        };

        // Gather existing Aeronautics Honey Glue & Create Super Glue volumes to avoid duplicates
        IntBounds searchRegion = new IntBounds(
            SableSublevelAdapter.toIntVec3(seedPos).add(-maxSpan, -maxSpan, -maxSpan),
            SableSublevelAdapter.toIntVec3(seedPos).add(maxSpan, maxSpan, maxSpan)
        );
        List<IntBounds> existingGlue = new ArrayList<>();
        existingGlue.addAll(SimulatedCompat.collectHoneyGlueBoxes(level, searchRegion));
        existingGlue.addAll(CreateCompat.collectSuperGlueBoxes(level, searchRegion));

        AutoGluePlanner.PlanResult plan = AutoGluePlanner.plan(
            SableSublevelAdapter.toIntVec3(seedPos),
            maxBlocks,
            maxSpan,
            probe,
            existingGlue
        );

        if (!plan.success()) {
            player.displayClientMessage(Component.literal(plan.message()), true);
            if (!plan.groundContactCoords().isEmpty()) {
                List<BlockPos> mins = new ArrayList<>();
                List<BlockPos> maxs = new ArrayList<>();
                for (IntVec3 c : plan.groundContactCoords()) {
                    BlockPos bp = SableSublevelAdapter.toBlockPos(c);
                    mins.add(bp);
                    maxs.add(bp);
                }
                CutawayNetworking.sendToPlayer(player, new DiagnosticFlashPayload(0xFF2828, 3500, mins, maxs));
            }
            level.playSound(null, seedPos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.7f, 0.9f);
            return false;
        }

        if (plan.glueBoxes().isEmpty()) {
            player.displayClientMessage(Component.literal("Floating contraption is already fully Honey Glued!"), true);
            return true;
        }

        // Survival durability check on the Recursive Honey Glue tool
        if (!player.isCreative() && CutawayConfig.SERVER.autoGlueRequiresMaterials.get()) {
            int cost = plan.survivalHoneyCost();
            if (!consumeGlueToolDurability(glueToolStack, cost)) {
                player.displayClientMessage(
                    Component.literal("Needs Recursive Honey Glue with at least " + cost + " durability in Survival."),
                    true
                );
                return false;
            }
        }

        // Prefer authentic Aeronautics/Simulated HoneyGlueEntity; fall back to Create SuperGlueEntity
        int spawned;
        String suffix;
        if (SimulatedCompat.isLoaded()) {
            spawned = SimulatedCompat.spawnHoneyGlueBoxes(level, plan.glueBoxes());
            suffix = " (" + spawned + " Honey Glue volume(s) applied)";
        } else if (CreateCompat.isLoaded()) {
            spawned = CreateCompat.spawnAutoGlueBoxes(level, plan.glueBoxes());
            suffix = " (" + spawned + " Super Glue volume(s) applied; Simulated not installed)";
        } else {
            suffix = " (previewed " + plan.glueBoxes().size() + " volume(s))";
        }

        level.playSound(null, seedPos, SoundEvents.HONEY_BLOCK_PLACE, SoundSource.BLOCKS, 0.9f, 1.1f);

        List<BlockPos> mins = new ArrayList<>(plan.glueBoxes().size());
        List<BlockPos> maxs = new ArrayList<>(plan.glueBoxes().size());
        for (IntBounds b : plan.glueBoxes()) {
            mins.add(SableSublevelAdapter.toBlockPos(b.min()));
            maxs.add(SableSublevelAdapter.toBlockPos(b.max()));
        }
        CutawayNetworking.sendToPlayer(player, new DiagnosticFlashPayload(0xF5B82E, 2500, mins, maxs));
        player.displayClientMessage(Component.literal(plan.message() + suffix), true);
        return true;
    }

    @Nullable
    private static ItemStack findRecursiveGlueInInventory(ServerPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.is(CutawayRegistries.RECURSIVE_HONEY_GLUE.get())) return main;
        ItemStack off = player.getOffhandItem();
        if (off.is(CutawayRegistries.RECURSIVE_HONEY_GLUE.get())) return off;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(CutawayRegistries.RECURSIVE_HONEY_GLUE.get())) {
                return s;
            }
        }
        return null;
    }

    private static boolean consumeGlueToolDurability(@Nullable ItemStack stack, int durabilityCost) {
        if (stack == null || stack.isEmpty() || !stack.is(CutawayRegistries.RECURSIVE_HONEY_GLUE.get())) {
            return false;
        }
        if (!stack.isDamageableItem()) {
            return true;
        }
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        if (remaining < durabilityCost) {
            return false;
        }
        int nextDamage = stack.getDamageValue() + durabilityCost;
        if (nextDamage >= stack.getMaxDamage()) {
            stack.shrink(1);
        } else {
            stack.setDamageValue(nextDamage);
        }
        return true;
    }
}
