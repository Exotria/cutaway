package io.github.exotria.cutaway.mc.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.SilentRemovalGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.Container;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Real Sable 2.0.7 implementation of {@link ISublevelAdapter}.
 *
 * <p>Coordinate contract:
 * <ul>
 *   <li>All {@link IntVec3} / {@link IntBounds} coordinates exposed through {@link ISublevelAdapter}
 *       are in <b>sublevel-local space</b> relative to {@code sub.getPlot().getCenterBlock()}
 *       (matching Sable's {@code EmbeddedPlotLevelAccessor}).</li>
 *   <li>All reads/writes against {@link ServerLevel} translate local coordinates to that
 *       sub-level's plot coordinates ({@link #toPlotPos(UUID, IntVec3)}) and allocate plot chunks
 *       on demand.</li>
 *   <li>Physics freezing locks sub-levels via Sable's native world {@link FixedConstraintConfiguration}
 *       so live rigid bodies are NEVER removed from Rapier out from under Sable.</li>
 * </ul>
 */
public final class SableSublevelAdapter implements ISublevelAdapter {

    private static final int DEFAULT_PROXY_ANCHOR_OFFSET_Y = -24;

    public static final SubLevelLoadingTicketType<Unit> CUTAWAY_ROOM_TICKET =
        SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "room_active"),
            Unit.CODEC
        );

    private final ServerLevel level;
    private final Map<UUID, FixedConstraintHandle> frozenConstraints = new ConcurrentHashMap<>();
    private final Set<UUID> proxyHostIds = ConcurrentHashMap.newKeySet();
    private final Map<UUID, BlockPos> proxyAnchorPositions = new ConcurrentHashMap<>();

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
        SubLevelAccess access = Sable.HELPER.getContaining(level, pos);
        if (access instanceof ServerSubLevel serverSub && !serverSub.isRemoved()) {
            return serverSub;
        }
        ServerSubLevelContainer c = container();
        if (c == null) return null;
        ChunkPos cp = new ChunkPos(pos);
        for (ServerSubLevel sub : c.getAllSubLevels()) {
            if (!sub.isRemoved() && sub.getPlot().contains(cp)) {
                return sub;
            }
        }
        return null;
    }

    /**
     * Returns the immutable plot-space origin block ({@code plot.getCenterBlock()}) for the given
     * sub-level, or {@link BlockPos#ZERO} if the sub-level is unavailable.
     */
    public BlockPos getSublevelOrigin(UUID sublevelId) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        return sub != null ? sub.getPlot().getCenterBlock() : BlockPos.ZERO;
    }

    /**
     * Converts a sublevel-local coordinate into its embedded Sable plot {@link BlockPos}.
     */
    public BlockPos toPlotPos(UUID sublevelId, IntVec3 localPos) {
        BlockPos origin = getSublevelOrigin(sublevelId);
        return origin.offset(localPos.x(), localPos.y(), localPos.z());
    }

    /**
     * Converts an embedded Sable plot {@link BlockPos} into a sublevel-local {@link IntVec3}.
     */
    public IntVec3 toLocalPos(UUID sublevelId, BlockPos plotPos) {
        BlockPos origin = getSublevelOrigin(sublevelId);
        return new IntVec3(
            plotPos.getX() - origin.getX(),
            plotPos.getY() - origin.getY(),
            plotPos.getZ() - origin.getZ()
        );
    }

    /**
     * Converts sublevel-local bounds into embedded Sable plot bounds.
     */
    public IntBounds toPlotBounds(UUID sublevelId, IntBounds localBounds) {
        BlockPos origin = getSublevelOrigin(sublevelId);
        return localBounds.translate(new IntVec3(origin.getX(), origin.getY(), origin.getZ()));
    }

    /**
     * Transforms a sublevel-local block center into Overworld world coordinates for client overlays
     * and collision helpers.
     */
    public Vec3 toWorldPos(UUID sublevelId, double localX, double localY, double localZ) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null) {
            return new Vec3(localX, localY, localZ);
        }
        BlockPos origin = sub.getPlot().getCenterBlock();
        Vector3d world = sub.logicalPose().transformPosition(
            new Vector3d(origin.getX() + localX, origin.getY() + localY, origin.getZ() + localZ),
            new Vector3d()
        );
        return new Vec3(world.x, world.y, world.z);
    }

    public BlockPos toWorldBlockPos(UUID sublevelId, IntVec3 localPos) {
        Vec3 world = toWorldPos(sublevelId, localPos.x() + 0.5, localPos.y() + 0.5, localPos.z() + 0.5);
        return BlockPos.containing(world.x, world.y, world.z);
    }

    public BlockPos plotPosToWorldBlockPos(UUID sublevelId, BlockPos plotPos) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null) {
            return plotPos;
        }
        Vector3d world = sub.logicalPose().transformPosition(
            new Vector3d(plotPos.getX() + 0.5, plotPos.getY() + 0.5, plotPos.getZ() + 0.5),
            new Vector3d()
        );
        return BlockPos.containing(world.x, world.y, world.z);
    }

    public IntBounds toWorldBounds(UUID sublevelId, IntBounds localBounds) {
        BlockPos minW = toWorldBlockPos(sublevelId, localBounds.min());
        BlockPos maxW = toWorldBlockPos(sublevelId, localBounds.max());
        return new IntBounds(
            new IntVec3(
                Math.min(minW.getX(), maxW.getX()),
                Math.min(minW.getY(), maxW.getY()),
                Math.min(minW.getZ(), maxW.getZ())
            ),
            new IntVec3(
                Math.max(minW.getX(), maxW.getX()),
                Math.max(minW.getY(), maxW.getY()),
                Math.max(minW.getZ(), maxW.getZ())
            )
        );
    }

    /**
     * Ensures the plot chunk containing {@code plotPos} (and immediate neighbor margin) is allocated
     * inside {@code sub}'s {@link ServerLevelPlot} before writing blocks.
     */
    public void ensurePlotChunkLoaded(ServerSubLevel sub, BlockPos plotPos) {
        ServerLevelPlot plot = sub.getPlot();
        ChunkPos globalChunk = new ChunkPos(plotPos);
        if (!plot.contains(globalChunk)) {
            return;
        }
        ChunkPos localChunk = plot.toLocal(globalChunk);
        if (plot.getChunk(localChunk) == null) {
            plot.newEmptyChunk(globalChunk);
        }
        plot.expandIfNecessary(plotPos);
    }

    public boolean isProxyAnchorPos(UUID proxyHostId, BlockPos plotPos) {
        BlockPos anchor = proxyAnchorPositions.get(proxyHostId);
        return anchor != null && anchor.equals(plotPos);
    }

    /**
     * Relocates a proxy host's permanent invisible {@code ProxyAnchorBlock} if a proxy write targets
     * its plot coordinate. Places the new anchor BEFORE removing the old one so Sable's mass tracker
     * never transiently drops to zero.
     */
    public void relocateProxyAnchorIfNeeded(UUID proxyHostId, BlockPos targetPlotPos) {
        BlockPos currentAnchor = proxyAnchorPositions.get(proxyHostId);
        if (currentAnchor == null || !currentAnchor.equals(targetPlotPos)) {
            return;
        }
        ServerSubLevel sub = getSubLevel(proxyHostId);
        if (sub == null || sub.isRemoved()) {
            return;
        }
        BlockPos nextAnchor = findFreeAnchorPos(currentAnchor);
        if (nextAnchor == null || nextAnchor.equals(currentAnchor)) {
            return;
        }

        boolean wasFrozen = frozenConstraints.containsKey(proxyHostId);
        if (wasFrozen) {
            releaseFreezeConstraint(proxyHostId);
        }

        ensurePlotChunkLoaded(sub, nextAnchor);
        SilentRemovalGuard.runInternalProxySync(() -> {
            level.setBlock(
                nextAnchor,
                CutawayRegistries.PROXY_ANCHOR.get().defaultBlockState(),
                Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS
            );
            level.setBlock(
                currentAnchor,
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS
            );
        });
        proxyAnchorPositions.put(proxyHostId, nextAnchor.immutable());
        sub.getPlot().updateBoundingBox();
        sub.updateBoundingBox();

        SubLevelPhysicsSystem physics = SubLevelPhysicsSystem.get(level);
        if (physics != null && wasFrozen) {
            PhysicsPipeline pipeline = physics.getPipeline();
            pipeline.resetVelocity(sub);
            attachFreezeConstraint(sub, pipeline);
        }
    }

    @Nullable
    private BlockPos findFreeAnchorPos(BlockPos currentAnchor) {
        int minY = level.getMinBuildHeight() + 1;
        for (int y = currentAnchor.getY() - 1; y >= minY; y--) {
            BlockPos candidate = new BlockPos(currentAnchor.getX(), y, currentAnchor.getZ());
            if (level.getBlockState(candidate).isAir()) {
                return candidate;
            }
        }
        int maxY = level.getMaxBuildHeight() - 2;
        for (int y = currentAnchor.getY() + 1; y <= maxY; y++) {
            BlockPos candidate = new BlockPos(currentAnchor.getX(), y, currentAnchor.getZ());
            if (level.getBlockState(candidate).isAir()) {
                return candidate;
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
        if (sub == null || sub.isRemoved()) return Optional.empty();
        ServerLevelPlot plot = sub.getPlot();
        BlockPos origin = plot.getCenterBlock();

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        boolean found = false;

        int minBuildY = level.getMinBuildHeight();
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) continue;
            ChunkPos cp = chunk.getPos();
            int baseX = cp.getMinBlockX();
            int baseZ = cp.getMinBlockZ();
            LevelChunkSection[] sections = chunk.getSections();
            for (int secIdx = 0; secIdx < sections.length; secIdx++) {
                LevelChunkSection section = sections[secIdx];
                if (section == null || section.hasOnlyAir()) continue;
                int baseY = minBuildY + (secIdx << 4);
                for (int ly = 0; ly < 16; ly++) {
                    int wy = baseY + ly;
                    for (int lz = 0; lz < 16; lz++) {
                        int wz = baseZ + lz;
                        for (int lx = 0; lx < 16; lx++) {
                            BlockState st = section.getBlockState(lx, ly, lz);
                            if (!st.isAir() && !st.is(CutawayRegistries.PROXY_ANCHOR.get())) {
                                int wx = baseX + lx;
                                if (wx < minX) minX = wx;
                                if (wy < minY) minY = wy;
                                if (wz < minZ) minZ = wz;
                                if (wx > maxX) maxX = wx;
                                if (wy > maxY) maxY = wy;
                                if (wz > maxZ) maxZ = wz;
                                found = true;
                            }
                        }
                    }
                }
            }
        }

        if (!found) {
            return Optional.empty();
        }
        return Optional.of(new IntBounds(
            new IntVec3(minX - origin.getX(), minY - origin.getY(), minZ - origin.getZ()),
            new IntVec3(maxX - origin.getX(), maxY - origin.getY(), maxZ - origin.getZ())
        ));
    }

    @Override
    public Map<IntVec3, BlockData> snapshotNonAirBlocks(UUID sublevelId) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return Map.of();
        ServerLevelPlot plot = sub.getPlot();
        BlockPos origin = plot.getCenterBlock();

        Map<IntVec3, BlockData> out = new LinkedHashMap<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minBuildY = level.getMinBuildHeight();

        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) continue;
            ChunkPos cp = chunk.getPos();
            int baseX = cp.getMinBlockX();
            int baseZ = cp.getMinBlockZ();
            LevelChunkSection[] sections = chunk.getSections();
            for (int secIdx = 0; secIdx < sections.length; secIdx++) {
                LevelChunkSection section = sections[secIdx];
                if (section == null || section.hasOnlyAir()) continue;
                int baseY = minBuildY + (secIdx << 4);
                for (int ly = 0; ly < 16; ly++) {
                    int wy = baseY + ly;
                    for (int lz = 0; lz < 16; lz++) {
                        int wz = baseZ + lz;
                        for (int lx = 0; lx < 16; lx++) {
                            BlockState state = section.getBlockState(lx, ly, lz);
                            if (!state.isAir() && !state.is(CutawayRegistries.PROXY_ANCHOR.get())) {
                                int wx = baseX + lx;
                                cursor.set(wx, wy, wz);
                                out.put(
                                    new IntVec3(wx - origin.getX(), wy - origin.getY(), wz - origin.getZ()),
                                    toBlockData(cursor, state)
                                );
                            }
                        }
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
        if (proxyHostIds.contains(sublevelId)) {
            BlockPos center = sub.getPlot().getCenterBlock();
            Vector3d originWorld = pose.transformPosition(
                new Vector3d(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5),
                new Vector3d()
            );
            return new SublevelPose(originWorld.x - 0.5, originWorld.y - 0.5, originWorld.z - 0.5, yaw, pitch, roll);
        }
        return new SublevelPose(pose.position().x, pose.position().y, pose.position().z, yaw, pitch, roll);
    }

    @Override
    public void setPose(UUID sublevelId, SublevelPose pose) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return;

        boolean wasFrozen = frozenConstraints.containsKey(sublevelId);
        if (wasFrozen) {
            releaseFreezeConstraint(sublevelId);
        }

        Quaterniond q = toQuaternion(pose);
        if (proxyHostIds.contains(sublevelId)) {
            BlockPos center = sub.getPlot().getCenterBlock();
            Vector3dc rot = sub.logicalPose().rotationPoint();
            Vector3d centerToRot = new Vector3d(
                rot.x() - (center.getX() + 0.5),
                rot.y() - (center.getY() + 0.5),
                rot.z() - (center.getZ() + 0.5)
            );
            Vector3d worldPosForRot = new Vector3d(pose.x() + 0.5, pose.y() + 0.5, pose.z() + 0.5)
                .add(q.transform(centerToRot, new Vector3d()));
            sub.logicalPose().position().set(worldPosForRot);
        } else {
            sub.logicalPose().position().set(pose.x(), pose.y(), pose.z());
        }
        sub.logicalPose().orientation().set(q);
        sub.updateBoundingBox();

        SubLevelPhysicsSystem physics = SubLevelPhysicsSystem.get(level);
        if (physics != null) {
            PhysicsPipeline pipeline = physics.getPipeline();
            pipeline.teleport(sub, sub.logicalPose().position(), sub.logicalPose().orientation());
            if (wasFrozen) {
                pipeline.resetVelocity(sub);
                attachFreezeConstraint(sub, pipeline);
            }
        }
    }

    @Override
    public UUID createProxyHostSublevel(SublevelPose levelPose, String debugName) {
        ServerSubLevelContainer c = container();
        if (c == null) {
            throw new IllegalStateException("Sable ServerSubLevelContainer not available in level " + level.dimension().location());
        }
        Pose3d initialPose = toSablePose(levelPose, new Vector3d());
        SubLevel created = c.allocateNewSubLevel(initialPose);
        if (!(created instanceof ServerSubLevel serverSub)) {
            throw new IllegalStateException("Allocated sub-level is not a ServerSubLevel");
        }

        UUID proxyId = serverSub.getUniqueId();
        serverSub.setName(debugName);
        proxyHostIds.add(proxyId);
        SableGuardRegistry.setSplittingSuppressed(proxyId, true);

        // Initialize the center plot chunk and place a permanent invisible ProxyAnchorBlock so Sable's
        // mass tracker stays valid (non-zero mass & finite centerOfMass) while all ProxyBlocks remain
        // zero-mass pass-through blocks.
        ServerLevelPlot plot = serverSub.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        BlockPos center = plot.getCenterBlock();
        BlockPos anchorPos = new BlockPos(
            center.getX(),
            Math.max(level.getMinBuildHeight() + 2, center.getY() + DEFAULT_PROXY_ANCHOR_OFFSET_Y),
            center.getZ()
        );
        SilentRemovalGuard.runInternalProxySync(() -> {
            level.setBlock(
                anchorPos,
                CutawayRegistries.PROXY_ANCHOR.get().defaultBlockState(),
                Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS
            );
        });
        proxyAnchorPositions.put(proxyId, anchorPos.immutable());

        plot.updateBoundingBox();
        if (serverSub.getMassTracker().isInvalid()) {
            serverSub.buildMassTracker();
            serverSub.updateMergedMassData(1.0f);
        }

        // Align rotationPoint with the anchor's centerOfMass and place local (0,0,0) center at
        // (levelPose + 0.5) so proxy block boundaries sit flush on integer world block coordinates.
        Vector3dc com = serverSub.getMassTracker().getCenterOfMass();
        double rotX = com != null ? com.x() : anchorPos.getX() + 0.5;
        double rotY = com != null ? com.y() : anchorPos.getY() + 0.5;
        double rotZ = com != null ? com.z() : anchorPos.getZ() + 0.5;

        Quaterniond orientation = toQuaternion(levelPose);
        Vector3d centerToCoM = new Vector3d(
            rotX - (center.getX() + 0.5),
            rotY - (center.getY() + 0.5),
            rotZ - (center.getZ() + 0.5)
        );
        Vector3d worldPosForCoM = new Vector3d(levelPose.x() + 0.5, levelPose.y() + 0.5, levelPose.z() + 0.5)
            .add(orientation.transform(centerToCoM, new Vector3d()));

        serverSub.logicalPose().rotationPoint().set(rotX, rotY, rotZ);
        serverSub.logicalPose().position().set(worldPosForCoM);
        serverSub.logicalPose().orientation().set(orientation);
        serverSub.updateBoundingBox();
        serverSub.updateLastPose();
        // Seed lastNetworkedPose/stopped so Sable doesn't emit a UDP movement packet before TCP StartTracking arrives
        serverSub.lastNetworkedPose().set(serverSub.logicalPose());
        serverSub.setLastNetworkedStopped(true);

        SubLevelPhysicsSystem physics = c.physicsSystem();
        if (physics != null) {
            PhysicsPipeline pipeline = physics.getPipeline();
            pipeline.teleport(serverSub, serverSub.logicalPose().position(), serverSub.logicalPose().orientation());
            pipeline.resetVelocity(serverSub);
            pipeline.onStatsChanged(serverSub);
        }

        // Freeze via native Sable world FixedConstraint (never remove the live rigid body from Rapier).
        setPhysicsFrozen(proxyId, true);
        return proxyId;
    }

    @Override
    public void removeProxyHostSublevel(UUID proxyHostId) {
        releaseFreezeConstraint(proxyHostId);
        proxyHostIds.remove(proxyHostId);
        proxyAnchorPositions.remove(proxyHostId);
        SableGuardRegistry.setSplittingSuppressed(proxyHostId, false);

        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(proxyHostId);
        if (c != null && sub != null && !sub.isRemoved()) {
            c.removeSubLevel(sub, SubLevelRemovalReason.REMOVED);
        }
    }

    @Override
    public void setPhysicsFrozen(UUID sublevelId, boolean frozen) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (c == null || sub == null || sub.isRemoved()) {
            if (!frozen) {
                releaseFreezeConstraint(sublevelId);
            }
            return;
        }
        SubLevelPhysicsSystem physics = c.physicsSystem();
        if (physics == null) return;
        PhysicsPipeline pipeline = physics.getPipeline();

        if (frozen) {
            FixedConstraintHandle existing = frozenConstraints.get(sublevelId);
            if (existing != null && existing.isValid()) {
                return;
            }
            pipeline.resetVelocity(sub);
            attachFreezeConstraint(sub, pipeline);
        } else {
            releaseFreezeConstraint(sublevelId);
            pipeline.wakeUp(sub);
        }
    }

    private void attachFreezeConstraint(ServerSubLevel sub, PhysicsPipeline pipeline) {
        Pose3d pose = sub.logicalPose();
        FixedConstraintHandle handle = pipeline.addConstraint(
            null,
            sub,
            new FixedConstraintConfiguration(
                new Vector3d(pose.position()),
                new Vector3d(pose.rotationPoint()),
                new Quaterniond(pose.orientation())
            )
        );
        if (handle != null && handle.isValid()) {
            frozenConstraints.put(sub.getUniqueId(), handle);
        }
    }

    private void releaseFreezeConstraint(UUID sublevelId) {
        FixedConstraintHandle handle = frozenConstraints.remove(sublevelId);
        if (handle != null && handle.isValid()) {
            handle.remove();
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
        if (c != null && sub != null && !sub.isRemoved()) {
            c.addForceLoadTicket(sub, CUTAWAY_ROOM_TICKET, Unit.INSTANCE);
        }
    }

    @Override
    public void releaseLoadingTickets(UUID sublevelId) {
        ServerSubLevelContainer c = container();
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (c != null && sub != null && !sub.isRemoved()) {
            c.removeForceLoadTicket(sub, CUTAWAY_ROOM_TICKET, Unit.INSTANCE);
        }
    }

    @Override
    public boolean areChunksLoaded(UUID sublevelId, IntBounds localBounds) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return false;
        return !sub.getPlot().getLoadedChunks().isEmpty();
    }

    @Override
    public BlockData getBlock(UUID sublevelId, IntVec3 localPos) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return BlockData.AIR;
        BlockPos plotPos = toPlotPos(sublevelId, localPos);
        BlockState state = level.getBlockState(plotPos);
        if (state.is(CutawayRegistries.PROXY_ANCHOR.get())) {
            return BlockData.AIR;
        }
        return toBlockData(plotPos, state);
    }

    @Override
    public void setBlockSilent(UUID sublevelId, IntVec3 localPos, BlockData data) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return;
        BlockPos plotPos = toPlotPos(sublevelId, localPos);
        ensurePlotChunkLoaded(sub, plotPos);

        boolean isProxyHost = proxyHostIds.contains(sublevelId);
        BlockState targetState = (data == null || data.air())
            ? Blocks.AIR.defaultBlockState()
            : (isProxyHost ? CutawayRegistries.PROXY_BLOCK.get().defaultBlockState() : fromBlockData(data));

        if (isProxyHost) {
            if (targetState.isAir()) {
                if (isProxyAnchorPos(sublevelId, plotPos)) {
                    return;
                }
            } else {
                relocateProxyAnchorIfNeeded(sublevelId, plotPos);
            }
        }

        SilentRemovalGuard.runSilent(() -> {
            if (targetState.isAir()) {
                level.removeBlockEntity(plotPos);
            }
            level.setBlock(plotPos, targetState, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
        });
    }

    @Override
    public void setBlockNormal(UUID sublevelId, IntVec3 localPos, BlockData data) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return;
        BlockPos plotPos = toPlotPos(sublevelId, localPos);
        ensurePlotChunkLoaded(sub, plotPos);
        level.setBlock(plotPos, fromBlockData(data), Block.UPDATE_ALL);
    }

    @Override
    public void triggerPostTransformSync(UUID sublevelId, Collection<IntVec3> touchedPositions) {
        ServerSubLevel sub = getSubLevel(sublevelId);
        if (sub == null || sub.isRemoved()) return;
        for (IntVec3 v : touchedPositions) {
            BlockPos plotPos = toPlotPos(sublevelId, v);
            BlockState st = level.getBlockState(plotPos);
            level.sendBlockUpdated(plotPos, st, st, Block.UPDATE_CLIENTS);
        }
        sub.getPlot().updateBoundingBox();
        sub.updateBoundingBox();
    }

    @Override
    public List<UUID> getAttachedChildSublevels(UUID parentSublevelId) {
        return List.of();
    }

    @Override
    public boolean isWorldBoundsObstructed(IntBounds worldBounds, UUID ignoreSublevelId) {
        // 1. Check overlap with any active Sable sub-level (except ignoreSublevelId)
        ServerSubLevelContainer c = container();
        if (c != null) {
            for (ServerSubLevel sub : c.getAllSubLevels()) {
                if (sub.isRemoved()) continue;
                if (ignoreSublevelId != null && ignoreSublevelId.equals(sub.getUniqueId())) continue;
                dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = sub.boundingBox();
                if (bb == null) continue;
                if (worldBounds.max().x() + 1 > bb.minX() && worldBounds.min().x() < bb.maxX()
                    && worldBounds.max().y() + 1 > bb.minY() && worldBounds.min().y() < bb.maxY()
                    && worldBounds.max().z() + 1 > bb.minZ() && worldBounds.min().z() < bb.maxZ()) {
                    return true;
                }
            }
        }

        // 2. Check solid world terrain blocks (skipping empty chunk sections for fast open-space sweeps)
        int minY = Math.max(level.getMinBuildHeight(), worldBounds.min().y());
        int maxY = Math.min(level.getMaxBuildHeight() - 1, worldBounds.max().y());
        if (minY > maxY) {
            return false;
        }
        int minCx = worldBounds.min().x() >> 4;
        int maxCx = worldBounds.max().x() >> 4;
        int minCz = worldBounds.min().z() >> 4;
        int maxCz = worldBounds.max().z() >> 4;
        int minBuildY = level.getMinBuildHeight();

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                int x0 = Math.max(worldBounds.min().x(), cx << 4) & 15;
                int x1 = Math.min(worldBounds.max().x(), (cx << 4) + 15) & 15;
                int z0 = Math.max(worldBounds.min().z(), cz << 4) & 15;
                int z1 = Math.min(worldBounds.max().z(), (cz << 4) + 15) & 15;

                int minSec = Math.max(0, (minY - minBuildY) >> 4);
                int maxSec = Math.min(sections.length - 1, (maxY - minBuildY) >> 4);
                for (int s = minSec; s <= maxSec; s++) {
                    LevelChunkSection section = sections[s];
                    if (section == null || section.hasOnlyAir()) continue;
                    int secBaseY = minBuildY + (s << 4);
                    int y0 = Math.max(minY, secBaseY) - secBaseY;
                    int y1 = Math.min(maxY, secBaseY + 15) - secBaseY;
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (!state.isAir() && !state.canBeReplaced()) {
                                    return true;
                                }
                            }
                        }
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

    private static Quaterniond toQuaternion(SublevelPose pose) {
        return new Quaterniond().rotationYXZ(
            Math.toRadians(pose.yawDegrees()),
            Math.toRadians(pose.pitchDegrees()),
            Math.toRadians(pose.rollDegrees())
        );
    }

    private static Pose3d toSablePose(SublevelPose pose, Vector3d rotationPoint) {
        return new Pose3d(
            new Vector3d(pose.x(), pose.y(), pose.z()),
            toQuaternion(pose),
            rotationPoint,
            new Vector3d(1.0, 1.0, 1.0)
        );
    }
}
