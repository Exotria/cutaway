package io.github.exotria.cutaway.mc.room;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.ViewMode;
import io.github.exotria.cutaway.core.room.CutawayRoom;
import io.github.exotria.cutaway.core.room.PlayerRoomState;
import io.github.exotria.cutaway.core.room.ProxyCluster;
import io.github.exotria.cutaway.core.room.ViewPreset;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;
import io.github.exotria.cutaway.core.transform.TransformOp;
import io.github.exotria.cutaway.core.transform.TransformResult;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.SilentRemovalGuard;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.network.CutawayNetworking;
import io.github.exotria.cutaway.mc.network.SeamPulsePayload;
import io.github.exotria.cutaway.mc.sable.SableSublevelAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-{@link ServerLevel} manager coordinating active {@link CutawayRoom}s, Mixin fast-path guards,
 * forwarded GUI targets, Real -> Proxy syncing, and crash-safe recovery.
 */
public final class CutawayRoomManager {

    private static final Map<ServerLevel, CutawayRoomManager> MANAGERS = new ConcurrentHashMap<>();

    public record ForwardedTarget(BlockPos proxyPos, BlockPos realPos, long tick) {}

    private final ServerLevel level;
    private final SableSublevelAdapter adapter;
    private final Map<UUID, CutawayRoom> roomsById = new ConcurrentHashMap<>();
    private final Map<UUID, CutawayRoom> roomsByTargetSublevel = new ConcurrentHashMap<>();
    private final Map<UUID, CutawayRoom> roomsByProxyHost = new ConcurrentHashMap<>();
    private final Map<UUID, ForwardedTarget> activeForwardedTargets = new ConcurrentHashMap<>();

    private boolean dirtyRecoveryRun = false;

    private CutawayRoomManager(ServerLevel level) {
        this.level = level;
        this.adapter = new SableSublevelAdapter(level);
    }

    public static CutawayRoomManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, CutawayRoomManager::new);
    }

    public static boolean hasAnyActiveRoom(Level level) {
        if (!(level instanceof ServerLevel sl)) {
            return false;
        }
        CutawayRoomManager mgr = MANAGERS.get(sl);
        return mgr != null && !mgr.roomsById.isEmpty();
    }

    public static void onLevelUnload(ServerLevel level) {
        CutawayRoomManager mgr = MANAGERS.remove(level);
        if (mgr != null) {
            mgr.activeForwardedTargets.clear();
        }
    }

    public Collection<CutawayRoom> activeRooms() {
        return roomsById.values();
    }

    public void recordForwardedTarget(UUID playerUuid, BlockPos proxyPos, BlockPos realPos) {
        activeForwardedTargets.put(playerUuid, new ForwardedTarget(proxyPos.immutable(), realPos.immutable(), level.getGameTime()));
    }

    public void clearForwardedTarget(UUID playerUuid) {
        activeForwardedTargets.remove(playerUuid);
    }

    @Nullable
    public ForwardedTarget getForwardedTarget(UUID playerUuid) {
        return activeForwardedTargets.get(playerUuid);
    }

    /**
     * Checks whether a real block coordinate sits inside a tracked frozen sub-level (used to scope
     * {@code canSurvive} suppression strictly to active Cutaway rooms).
     */
    public boolean isPosInFrozenTarget(BlockPos pos) {
        if (roomsByTargetSublevel.isEmpty()) {
            return false;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(pos);
        return sub != null && roomsByTargetSublevel.containsKey(sub.getUniqueId());
    }

    public void tick() {
        if (!dirtyRecoveryRun) {
            dirtyRecoveryRun = true;
            recoverDirtySessions();
        }
        if (roomsById.isEmpty()) {
            return;
        }

        long now = level.getGameTime();
        long idleTimeout = CutawayConfig.SERVER.idleAutoCollapseTicks.get();
        List<CutawayRoom> snapshot = new ArrayList<>(roomsById.values());

        for (CutawayRoom room : snapshot) {
            List<CutawayRoom.ProxyWrite> batch = room.tick(now, adapter);
            if (!batch.isEmpty()) {
                applyProxyWritesToMinecraft(batch);
            }

            Optional<ViewPreset> collapsed = room.tryIdleAutoCollapse(now, idleTimeout, adapter);
            if (collapsed.isPresent()) {
                unregisterRoom(room, collapsed.get());
            }
        }
    }

    private void recoverDirtySessions() {
        CutawaySavedData saved = CutawaySavedData.get(level);
        for (UUID proxyHostId : saved.drainDirtyProxyHosts()) {
            adapter.removeProxyHostSublevel(proxyHostId);
        }
        for (UUID frozenTargetId : saved.drainDirtyFrozenTargets()) {
            adapter.setSplittingSuppressed(frozenTargetId, false);
            adapter.setPhysicsFrozen(frozenTargetId, false);
        }
    }

    public InteractionResult openOrResumeAtPos(ServerPlayer player, BlockPos clickedPos) {
        ServerSubLevel targetSub = adapter.findSubLevelContaining(clickedPos);
        if (targetSub == null) {
            player.displayClientMessage(
                Component.literal("Click a Sable contraption sub-level to open a Cutaway room."),
                true
            );
            return InteractionResult.FAIL;
        }

        UUID targetId = targetSub.getUniqueId();
        CutawayRoom existing = roomsByTargetSublevel.get(targetId);
        if (existing != null) {
            existing.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
            player.displayClientMessage(Component.literal("Joined active Cutaway room."), true);
            return InteractionResult.SUCCESS;
        }

        try {
            CutawayRoom room = CutawayRoom.open(
                targetId,
                ViewMode.GLOBAL_STRIDE_2,
                CutawayConfig.SERVER.maxVolumeBlocks.get(),
                CutawayConfig.SERVER.maxTimelineEntries.get(),
                CutawayConfig.SERVER.blocksPerTickBudget.get(),
                CutawayConfig.SERVER.maxAutoNudgeDistance.get(),
                level.getGameTime(),
                adapter
            );
            room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
            registerRoom(room);
            player.displayClientMessage(Component.literal("Opening Cutaway room..."), true);
            return InteractionResult.SUCCESS;
        } catch (RuntimeException ex) {
            player.displayClientMessage(Component.literal("Cannot open Cutaway room: " + ex.getMessage()), true);
            return InteractionResult.FAIL;
        }
    }

    public InteractionResult handleSeamClick(ServerPlayer player, ProxyBlockEntity proxyBe, Direction clickedFace, boolean reduce) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        Direction3D dir = toDirection3D(clickedFace);
        int cutIndex = CoordinateMapper.seamCutIndexForFace(SableSublevelAdapter.toIntVec3(proxyBe.getTargetLocalPos()), dir);

        CutawayRoom.SeamChangeResult res = reduce
            ? room.reduceSeam(dir.axis(), cutIndex, 1, level.getGameTime(), adapter)
            : room.widenSeam(dir.axis(), cutIndex, 1, level.getGameTime(), adapter);

        if (!res.success()) {
            player.displayClientMessage(Component.literal(res.message()), true);
            return InteractionResult.FAIL;
        }

        applyProxyWritesToMinecraft(res.clearedProxyPositions());
        applyProxyWritesToMinecraft(res.writtenProxyPositions());
        CutawayNetworking.sendToTracking(level, proxyBe.getBlockPos(), new SeamPulsePayload(
            proxyBe.getBlockPos(), dir.axis().ordinal(), cutIndex, !reduce
        ));
        player.displayClientMessage(Component.literal(res.message()), true);
        return InteractionResult.SUCCESS;
    }

    public InteractionResult handleSelectClick(ServerPlayer player, ProxyBlockEntity proxyBe, boolean append) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        IntVec3 realCoord = SableSublevelAdapter.toIntVec3(proxyBe.getTargetLocalPos());
        if (!append) {
            pState.activeSelection().clear();
        }
        if (pState.activeSelection().contains(realCoord)) {
            pState.activeSelection().remove(realCoord);
        } else {
            pState.activeSelection().add(realCoord);
        }
        player.displayClientMessage(
            Component.literal("Selected " + pState.activeSelection().size() + " block(s)."),
            true
        );
        return InteractionResult.SUCCESS;
    }

    public InteractionResult handleTransformClick(ServerPlayer player, ProxyBlockEntity proxyBe, Direction clickedFace, boolean pull) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        IntVec3 clickedReal = SableSublevelAdapter.toIntVec3(proxyBe.getTargetLocalPos());
        Set<IntVec3> scope = pState.activeSelection().contains(clickedReal)
            ? pState.activeSelection().positions()
            : Set.of(clickedReal);

        Direction3D dir = toDirection3D(clickedFace);
        TransformOp op = pull ? TransformOp.Translate.pull(dir, 1) : TransformOp.Translate.push(dir, 1);

        TransformResult res = room.executeTransform(
            targetSubId,
            scope,
            op,
            player.getUUID(),
            player.getGameProfile().getName(),
            pState.selectionColor(),
            level.getGameTime(),
            System.currentTimeMillis(),
            adapter
        );
        player.displayClientMessage(Component.literal(res.message()), true);
        if (res.success()) {
            if (pState.activeSelection().contains(clickedReal)) {
                pState.activeSelection().replaceWith(res.newSelectionCoords());
            }
            if (res.timelineEntry() != null) {
                syncRealCoordsToProxy(room, res.timelineEntry().footprint().keySet());
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.FAIL;
    }

    public int switchViewMode(ServerPlayer player, ViewMode mode) {
        int updated = 0;
        for (CutawayRoom room : roomsById.values()) {
            CutawayRoom.SeamChangeResult res = room.switchViewMode(mode, level.getGameTime(), adapter);
            if (res.success()) {
                applyProxyWritesToMinecraft(res.clearedProxyPositions());
                applyProxyWritesToMinecraft(res.writtenProxyPositions());
                updated++;
            } else {
                player.displayClientMessage(Component.literal(res.message()), true);
            }
        }
        return updated;
    }

    public int collapseAtPos(ServerPlayer player, BlockPos pos) {
        ServerSubLevel sub = adapter.findSubLevelContaining(pos);
        if (sub != null) {
            CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
            if (room == null) {
                room = roomsByProxyHost.get(sub.getUniqueId());
            }
            if (room != null) {
                ViewPreset preset = room.collapse(adapter, false);
                unregisterRoom(room, preset);
                return 1;
            }
        }
        return collapseNearestOrAll(player, false);
    }

    public int collapseNearestOrAll(ServerPlayer player, boolean all) {
        List<CutawayRoom> targets = new ArrayList<>(roomsById.values());
        int count = 0;
        for (CutawayRoom room : targets) {
            ViewPreset preset = room.collapse(adapter, false);
            unregisterRoom(room, preset);
            count++;
            if (!all) break;
        }
        return count;
    }

    public void sendStatusSummary(ServerPlayer player) {
        if (roomsById.isEmpty()) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            return;
        }
        CutawayRoom first = roomsById.values().iterator().next();
        ProxyCluster root = first.rootCluster();
        player.displayClientMessage(
            Component.literal("Cutaway Room [" + first.state() + "] Stride=" + root.mapper().baseStride()
                + " | Timeline=" + first.timeline().entriesNewestFirst().size()),
            true
        );
    }

    /**
     * Called from {@code LevelChunkSetBlockStateMixin} when a block changes inside a tracked real sub-level.
     * Stamps a manual-edit versionId (unless triggered by an internal atomic transform) and mirrors to ProxyView.
     */
    public void onRealBlockChanged(BlockPos realPos, BlockState newState) {
        if (roomsByTargetSublevel.isEmpty() || SilentRemovalGuard.isInternalProxySyncActive()) {
            return;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(realPos);
        if (sub == null) return;
        CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
        if (room == null) return;

        IntVec3 coord = SableSublevelAdapter.toIntVec3(realPos);
        if (!SilentRemovalGuard.isSilentTransformActive()) {
            room.timeline().recordManualEdit(
                new UUID(0L, 0L),
                "Direct Edit",
                0xCCCCCC,
                System.currentTimeMillis(),
                "Direct block change at " + realPos.toShortString(),
                List.of(new SublevelCoord(sub.getUniqueId(), coord))
            );
        }
        syncRealCoordsToProxy(room, List.of(new SublevelCoord(sub.getUniqueId(), coord)));
    }

    /**
     * Called from {@code LevelSendBlockUpdatedMixin} when a real BlockEntity changes visually
     * without altering its BlockState.
     */
    public void onRealBlockVisualUpdated(BlockPos realPos) {
        if (roomsByTargetSublevel.isEmpty() || SilentRemovalGuard.isInternalProxySyncActive()) {
            return;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(realPos);
        if (sub == null) return;
        CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
        if (room == null) return;

        ProxyCluster cluster = room.clusters().get(sub.getUniqueId());
        if (cluster == null) return;
        IntVec3 proxyVec = cluster.mapper().toProxy(SableSublevelAdapter.toIntVec3(realPos));
        BlockPos proxyPos = SableSublevelAdapter.toBlockPos(proxyVec);
        if (level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe) {
            proxyBe.setTarget(sub.getUniqueId(), realPos, level.getBlockState(realPos));
        }
    }

    private void syncRealCoordsToProxy(CutawayRoom room, Collection<SublevelCoord> realCoords) {
        List<CutawayRoom.ProxyWrite> writes = new ArrayList<>(realCoords.size());
        for (SublevelCoord sc : realCoords) {
            ProxyCluster cluster = room.clusters().get(sc.sublevelId());
            if (cluster == null) continue;
            IntVec3 proxyPos = cluster.mapper().toProxy(sc.pos());
            BlockPos realBlockPos = SableSublevelAdapter.toBlockPos(sc.pos());
            BlockState live = level.getBlockState(realBlockPos);
            writes.add(new CutawayRoom.ProxyWrite(
                proxyPos,
                sc.sublevelId(),
                sc.pos(),
                adapter.toBlockData(realBlockPos, live)
            ));
        }
        applyProxyWritesToMinecraft(writes);
    }

    private void applyProxyWritesToMinecraft(List<CutawayRoom.ProxyWrite> writes) {
        if (writes.isEmpty()) return;
        SilentRemovalGuard.runInternalProxySync(() -> {
            BlockState proxyBlockState = CutawayRegistries.PROXY_BLOCK.get().defaultBlockState();
            for (CutawayRoom.ProxyWrite write : writes) {
                BlockPos proxyPos = SableSublevelAdapter.toBlockPos(write.proxyPos());
                if (write.state().air()) {
                    level.setBlock(proxyPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
                } else {
                    level.setBlock(proxyPos, proxyBlockState, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
                    if (level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe) {
                        BlockPos realPos = SableSublevelAdapter.toBlockPos(write.targetLocalPos());
                        BlockState realState = level.getBlockState(realPos);
                        proxyBe.setTarget(write.targetSublevelId(), realPos, realState.isAir() ? adapter.fromBlockData(write.state()) : realState);
                    }
                }
            }
        });
    }

    private void registerRoom(CutawayRoom room) {
        roomsById.put(room.roomId(), room);
        roomsByProxyHost.put(room.proxyHostSublevelId(), room);
        for (UUID subId : room.frozenSublevels()) {
            roomsByTargetSublevel.put(subId, room);
        }
        CutawaySavedData.get(level).markRoomOpened(room.proxyHostSublevelId(), room.frozenSublevels());
    }

    private void unregisterRoom(CutawayRoom room, ViewPreset preset) {
        roomsById.remove(room.roomId());
        roomsByProxyHost.remove(room.proxyHostSublevelId());
        for (UUID subId : room.frozenSublevels()) {
            roomsByTargetSublevel.remove(subId);
        }
        CutawaySavedData.get(level).markRoomClosed(room.proxyHostSublevelId(), room.frozenSublevels(), preset);
    }

    private static Direction3D toDirection3D(Direction dir) {
        return switch (dir) {
            case NORTH -> Direction3D.NORTH;
            case SOUTH -> Direction3D.SOUTH;
            case WEST -> Direction3D.WEST;
            case EAST -> Direction3D.EAST;
            case UP -> Direction3D.UP;
            case DOWN -> Direction3D.DOWN;
        };
    }
}
