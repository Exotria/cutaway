package io.github.exotria.cutaway.mc.sable;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.SilentRemovalGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Real Sable 2.0.7 implementation of {@link ISublevelAdapter}.
 * Uses Sable's {@link ServerSubLevelContainer}, {@link SubLevelPhysicsSystem}, and native
 * {@link SubLevelLoadingTicketType} loading tickets.
 */
public final class SableSublevelAdapter implements ISublevelAdapter {

    public static final SubLevelLoadingTicketType<Unit> CUTAWAY_ROOM_TICKET =
        SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "room_active"),
            Unit.CODEC
        );

    private final ServerLevel level;

    public SableSublevelAdapter(ServerLevel level) {
        this.level = level;
    }

    @Nullable
    public ServerSubLevelContainer container() {
        return SubLevelContainer.getContainer(level);
    }

    @Nullable
    public ServerSubLevel getSubLevel(UUID id) {
        ServerSubLevelContainer c = container();
        if (c == null) return null;
        SubLevel sub = c.getSubLevel(id);
        return sub instanceof ServerSubLevel serverSub ? serverSub : null;
    }

    @Nullable
    public ServerSubLevel findSubLevelContaining(BlockPos pos) {
        ServerSubLevelContainer c = container();
        if (c == null) return null;
        for (ServerSubLevel sub : c.getAllSubLevels()) {
            BoundingBox3ic box = sub.getPlot().getBoundingBox();
            if (pos.getX() >= box.minX() && pos.getX() <= box.maxX()
                && pos.getY() >= box.minY() && pos.getY() <= box.maxY()
                && pos.getZ() >= box.minZ() && pos.getZ() <= box.maxZ()) {
                return sub;
            }
        }
        return null;
    }

    @Override
    public boolean exists(UUID sublevelId) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        return sub != null && !sub.isRemoved();
    }

    @Override
    public Optional<IntBounds> getLocalBounds(UUID sublevelId) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null) return Optional.empty();
        BoundingBox3ic box = sub.getPlot().getBoundingBox();
        if (box.minX() > box.maxX() || box.minY() > box.maxY() || box.minZ() > box.maxZ()) {
            return Optional.empty();
        }
        return Optional.of(new IntBounds(
            new IntVec3(box.minX(), box.minY(), box.minZ()),
            new IntVec3(box.maxX(), box.maxY(), box.maxZ())
        ));
    }

    @Override
    public Map<IntVec3, BlockData> snapshotNonAirBlocks(UUID sublevelId) {
        Optional<IntBounds> boundsOpt = getLocalBounds(sublevelId);
        if (boundsOpt.isEmpty()) return Map.of();
        IntBounds b = boundsOpt.get();
        Map<IntVec3, BlockData> out = new LinkedHashMap<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = b.min().x(); x <= b.max().x(); x++) {
            for (int y = b.min().y(); y <= b.max().y(); y++) {
                for (int z = b.min().z(); z <= b.max().z(); z++) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (!state.isAir()) {
                        out.put(new IntVec3(x, y, z), toBlockData(cursor, state));
                    }
                }
            }
        }
        return out;
    }

    @Override
    public SublevelPose getPose(UUID sublevelId) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null) {
            return new SublevelPose(0, 64, 0, 0, 0, 0);
        }
        Pose3d pose = sub.logicalPose();
        Vector3d euler = pose.orientation().getEulerAnglesYXZ(new Vector3d());
        float yaw = (float) Math.toDegrees(euler.y);
        float pitch = (float) Math.toDegrees(euler.x);
        float roll = (float) Math.toDegrees(euler.z);
        return new SublevelPose(pose.position().x, pose.position().y, pose.position().z, yaw, pitch, roll);
    }

    @Override
    public void setPose(UUID sublevelId, SublevelPose pose) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null) return;
        Pose3d target = toSablePose(pose);
        sub.logicalPose().set(target);
        sub.updateBoundingBox();
        SubLevelPhysicsSystem physics = SubLevelPhysicsSystem.get(level);
        if (physics != null) {
            physics.getPipeline().teleport(sub, target.position(), target.orientation());
        }
    }

    @Override
    public UUID createProxyHostSublevel(SublevelPose levelPose, String debugName) {
        ServerSubLevelContainer c = container();
        if (c == null) {
            throw new IllegalStateException("Sable ServerSubLevelContainer not available in level " + level.dimension().location());
        }
        Pose3d pose = toSablePose(levelPose);
        SubLevel created = c.allocateNewSubLevel(pose);
        if (!(created instanceof ServerSubLevel serverSub)) {
            throw new IllegalStateException("Allocated sub-level is not a ServerSubLevel");
        }
        serverSub.setName(debugName);
        SableGuardRegistry.setSplittingSuppressed(serverSub.getUniqueId(), true);
        // Remove proxy host from Rapier physics pipeline so it stays completely static and non-colliding
        c.physicsSystem().getPipeline().remove(serverSub);
        return serverSub.getUniqueId();
    }

    @Override
    public void removeProxyHostSublevel(UUID proxyHostId) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(proxyHostId);
        SableGuardRegistry.setSplittingSuppressed(proxyHostId, false);
        if (c != null && sub != null && !sub.isRemoved()) {
            c.removeSubLevel(sub, SubLevelRemovalReason.REMOVED);
        }
    }

    @Override
    public void setPhysicsFrozen(UUID sublevelId, boolean frozen) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (c == null || sub == null) return;
        SubLevelPhysicsSystem physics = c.physicsSystem();
        if (frozen) {
            physics.getPipeline().resetVelocity(sub);
            physics.getPipeline().remove(sub);
        } else {
            physics.getPipeline().add(sub, sub.logicalPose());
        }
    }

    @Override
    public void setSplittingSuppressed(UUID sublevelId, boolean suppressed) {
        SableGuardRegistry.setSplittingSuppressed(sublevelId, suppressed);
    }

    @Override
    public void acquireLoadingTickets(UUID sublevelId, IntBounds localBounds) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (c != null && sub != null) {
            c.addForceLoadTicket(sub, CUTAWAY_ROOM_TICKET, Unit.INSTANCE);
        }
    }

    @Override
    public void releaseLoadingTickets(UUID sublevelId) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (c != null && sub != null) {
            c.removeForceLoadTicket(sub, CUTAWAY_ROOM_TICKET, Unit.INSTANCE);
        }
    }

    @Override
    public boolean areChunksLoaded(UUID sublevelId, IntBounds localBounds) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return false;
        int minCx = localBounds.min().x() >> 4;
        int maxCx = localBounds.max().x() >> 4;
        int minCz = localBounds.min().z() >> 4;
        int maxCz = localBounds.max().z() >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public BlockData getBlock(UUID sublevelId, IntVec3 localPos) {
        BlockPos pos = toBlockPos(localPos);
        BlockState state = level.getBlockState(pos);
        return toBlockData(pos, state);
    }

    @Override
    public void setBlockSilent(UUID sublevelId, IntVec3 localPos, BlockData data) {
        BlockPos pos = toBlockPos(localPos);
        BlockState targetState = fromBlockData(data);
        SilentRemovalGuard.runSilent(() -> {
            if (targetState.isAir()) {
                level.removeBlockEntity(pos);
            }
            level.setBlock(pos, targetState, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
        });
    }

    @Override
    public void setBlockNormal(UUID sublevelId, IntVec3 localPos, BlockData data) {
        BlockPos pos = toBlockPos(localPos);
        level.setBlock(pos, fromBlockData(data), Block.UPDATE_ALL);
    }

    @Override
    public void triggerPostTransformSync(UUID sublevelId, Collection<IntVec3> touchedPositions) {
        for (IntVec3 v : touchedPositions) {
            BlockPos pos = toBlockPos(v);
            BlockState st = level.getBlockState(pos);
            level.sendBlockUpdated(pos, st, st, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public List<UUID> getAttachedChildSublevels(UUID parentSublevelId) {
        // Phase A Milestone 1: single-sublevel root; nested constraint-graph enumeration expands in M4.
        return List.of();
    }

    @Override
    public boolean isWorldBoundsObstructed(IntBounds worldBounds, UUID ignoreSublevelId) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = worldBounds.min().x(); x <= worldBounds.max().x(); x++) {
            for (int y = worldBounds.min().y(); y <= worldBounds.max().y(); y++) {
                for (int z = worldBounds.min().z(); z <= worldBounds.max().z(); z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (!state.isAir() && !state.canBeReplaced()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public BlockData toBlockData(BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return BlockData.AIR;
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        Map<String, String> props = new LinkedHashMap<>();
        for (Property<?> prop : state.getProperties()) {
            props.put(prop.getName(), getPropertyValueName(state, prop));
        }
        String nbtPayload = "";
        boolean isContainer = false;
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            isContainer = be instanceof Container;
            CompoundTag tag = be.saveWithoutMetadata(level.registryAccess());
            nbtPayload = tag.toString();
        }
        boolean unmovable = state.is(CutawayTags.UNMOVABLE);
        boolean canSurvive = true;
        try {
            canSurvive = state.canSurvive(level, pos);
        } catch (Throwable ignored) {
            // Leave true if modded block throws in isolated check
        }
        return new BlockData(key.toString(), props, nbtPayload, false, unmovable, isContainer, !isContainer, canSurvive);
    }

    public BlockState fromBlockData(BlockData data) {
        if (data == null || data.air()) {
            return Blocks.AIR.defaultBlockState();
        }
        ResourceLocation id = ResourceLocation.tryParse(data.blockId());
        if (id == null) {
            return Blocks.AIR.defaultBlockState();
        }
        Block block = BuiltInRegistries.BLOCK.get(id);
        BlockState state = block.defaultBlockState();
        for (Map.Entry<String, String> e : data.properties().entrySet()) {
            Property<?> prop = state.getBlock().getStateDefinition().getProperty(e.getKey());
            if (prop != null) {
                state = applyProperty(state, prop, e.getValue());
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> String getPropertyValueName(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    private static <T extends Comparable<T>> BlockState applyProperty(BlockState state, Property<T> prop, String raw) {
        return prop.getValue(raw).map(v -> state.setValue(prop, v)).orElse(state);
    }

    public static BlockPos toBlockPos(IntVec3 v) {
        return new BlockPos(v.x(), v.y(), v.z());
    }

    public static IntVec3 toIntVec3(BlockPos pos) {
        return new IntVec3(pos.getX(), pos.getY(), pos.getZ());
    }

    private static Pose3d toSablePose(SublevelPose pose) {
        Quaterniond q = new Quaterniond().rotationYXZ(
            Math.toRadians(pose.yawDegrees()),
            Math.toRadians(pose.pitchDegrees()),
            Math.toRadians(pose.rollDegrees())
        );
        return new Pose3d(
            new Vector3d(pose.x(), pose.y(), pose.z()),
            q,
            new Vector3d(),
            new Vector3d(1.0, 1.0, 1.0)
        );
    }
}
