package io.github.exotria.cutaway.mc.room;

import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.Seam;
import io.github.exotria.cutaway.core.room.OverlayFlag;
import io.github.exotria.cutaway.core.room.ViewPreset;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * World-level SavedData persisting lightweight {@link ViewPreset}s and dirty-exit recovery IDs
 * so crashes never leave contraptions permanently frozen or leak orphaned proxy sub-levels.
 */
public final class CutawaySavedData extends SavedData {

    private static final String DATA_NAME = "cutaway_rooms";

    private final Map<UUID, ViewPreset> presets = new LinkedHashMap<>();
    private final Set<UUID> activeDirtyProxyHosts = new LinkedHashSet<>();
    private final Set<UUID> activeDirtyFrozenTargets = new LinkedHashSet<>();

    public static CutawaySavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(CutawaySavedData::new, CutawaySavedData::load),
            DATA_NAME
        );
    }

    public void markRoomOpened(UUID proxyHostId, Set<UUID> frozenTargetIds) {
        activeDirtyProxyHosts.add(proxyHostId);
        activeDirtyFrozenTargets.addAll(frozenTargetIds);
        setDirty();
    }

    public void markRoomClosed(UUID proxyHostId, Set<UUID> frozenTargetIds, ViewPreset preset) {
        activeDirtyProxyHosts.remove(proxyHostId);
        activeDirtyFrozenTargets.removeAll(frozenTargetIds);
        if (preset != null) {
            presets.put(preset.rootTargetId(), preset);
        }
        setDirty();
    }

    public Set<UUID> drainDirtyProxyHosts() {
        Set<UUID> copy = new LinkedHashSet<>(activeDirtyProxyHosts);
        if (!copy.isEmpty()) {
            activeDirtyProxyHosts.clear();
            setDirty();
        }
        return copy;
    }

    public Set<UUID> drainDirtyFrozenTargets() {
        Set<UUID> copy = new LinkedHashSet<>(activeDirtyFrozenTargets);
        if (!copy.isEmpty()) {
            activeDirtyFrozenTargets.clear();
            setDirty();
        }
        return copy;
    }

    public Optional<ViewPreset> getPreset(UUID rootTargetId) {
        return Optional.ofNullable(presets.get(rootTargetId));
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        ListTag dirtyProxies = new ListTag();
        for (UUID id : activeDirtyProxyHosts) {
            dirtyProxies.add(StringTag.valueOf(id.toString()));
        }
        tag.put("DirtyProxyHosts", dirtyProxies);

        ListTag dirtyTargets = new ListTag();
        for (UUID id : activeDirtyFrozenTargets) {
            dirtyTargets.add(StringTag.valueOf(id.toString()));
        }
        tag.put("DirtyFrozenTargets", dirtyTargets);

        ListTag presetList = new ListTag();
        for (ViewPreset preset : presets.values()) {
            presetList.add(writePreset(preset));
        }
        tag.put("Presets", presetList);
        return tag;
    }

    public static CutawaySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CutawaySavedData data = new CutawaySavedData();
        for (Tag t : tag.getList("DirtyProxyHosts", Tag.TAG_STRING)) {
            data.activeDirtyProxyHosts.add(UUID.fromString(t.getAsString()));
        }
        for (Tag t : tag.getList("DirtyFrozenTargets", Tag.TAG_STRING)) {
            data.activeDirtyFrozenTargets.add(UUID.fromString(t.getAsString()));
        }
        for (Tag t : tag.getList("Presets", Tag.TAG_COMPOUND)) {
            ViewPreset preset = readPreset((CompoundTag) t);
            data.presets.put(preset.rootTargetId(), preset);
        }
        return data;
    }

    private static CompoundTag writePreset(ViewPreset preset) {
        CompoundTag t = new CompoundTag();
        t.putUUID("RootTarget", preset.rootTargetId());
        t.putInt("StrideX", preset.baseStride().x());
        t.putInt("StrideY", preset.baseStride().y());
        t.putInt("StrideZ", preset.baseStride().z());
        t.put("XSeams", writeSeams(preset.xSeams()));
        t.put("YSeams", writeSeams(preset.ySeams()));
        t.put("ZSeams", writeSeams(preset.zSeams()));
        t.putDouble("PoseX", preset.lastProxyPose().x());
        t.putDouble("PoseY", preset.lastProxyPose().y());
        t.putDouble("PoseZ", preset.lastProxyPose().z());
        t.putFloat("PoseYaw", preset.lastProxyPose().yawDegrees());
        t.putBoolean("DirtyRestart", preset.dirtyRestart());
        ListTag ov = new ListTag();
        for (OverlayFlag f : preset.overlays()) {
            ov.add(StringTag.valueOf(f.name()));
        }
        t.put("Overlays", ov);
        return t;
    }

    private static ViewPreset readPreset(CompoundTag t) {
        UUID root = t.getUUID("RootTarget");
        IntVec3 stride = new IntVec3(
            Math.max(1, t.getInt("StrideX")),
            Math.max(1, t.getInt("StrideY")),
            Math.max(1, t.getInt("StrideZ"))
        );
        SublevelPose pose = new SublevelPose(
            t.getDouble("PoseX"), t.getDouble("PoseY"), t.getDouble("PoseZ"),
            t.getFloat("PoseYaw"), 0.0f, 0.0f
        );
        EnumSet<OverlayFlag> ov = EnumSet.noneOf(OverlayFlag.class);
        for (Tag st : t.getList("Overlays", Tag.TAG_STRING)) {
            try {
                ov.add(OverlayFlag.valueOf(st.getAsString()));
            } catch (IllegalArgumentException ignored) {}
        }
        return new ViewPreset(
            root,
            stride,
            readSeams(t.getList("XSeams", Tag.TAG_COMPOUND)),
            readSeams(t.getList("YSeams", Tag.TAG_COMPOUND)),
            readSeams(t.getList("ZSeams", Tag.TAG_COMPOUND)),
            pose,
            ov,
            t.getBoolean("DirtyRestart")
        );
    }

    private static ListTag writeSeams(List<Seam> seams) {
        ListTag list = new ListTag();
        for (Seam s : seams) {
            CompoundTag ct = new CompoundTag();
            ct.putInt("Cut", s.cutIndex());
            ct.putInt("Gap", s.gapSize());
            list.add(ct);
        }
        return list;
    }

    private static List<Seam> readSeams(ListTag list) {
        List<Seam> out = new ArrayList<>(list.size());
        for (Tag t : list) {
            CompoundTag ct = (CompoundTag) t;
            int gap = ct.getInt("Gap");
            if (gap > 0) {
                out.add(new Seam(ct.getInt("Cut"), gap));
            }
        }
        return out;
    }
}
