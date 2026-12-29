package io.github.exotria.cutaway.core.room;

import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.transform.SelectionSet;

import java.util.UUID;

/**
 * Per-player state inside an ownerless {@link CutawayRoom} (Design Doc Section 2A & Section 6).
 * Moving your Drafting Floor, Y-Ceiling Clip, Dim Unselected, or Pivot mode never affects teammates.
 */
public final class PlayerRoomState {

    public record SymmetryPlane(Axis3D axis, int coord) {}

    private final UUID playerUuid;
    private final String playerName;
    private final int selectionColor;
    private SelectionSet activeSelection;
    private IntVec3 boxCornerA;
    private Integer draftingFloorY;
    private Integer ceilingClipOffset;
    private ViewFilter viewFilter = ViewFilter.ALL;
    private SymmetryPlane symmetryPlane;
    private boolean dimUnselected = false;
    private boolean useHingePivot = false;

    public PlayerRoomState(UUID playerUuid, String playerName, int selectionColor, UUID defaultSublevelId) {
        this.playerUuid = playerUuid;
        this.playerName = playerName;
        this.selectionColor = selectionColor;
        this.activeSelection = new SelectionSet(defaultSublevelId);
    }

    public UUID playerUuid() { return playerUuid; }
    public String playerName() { return playerName; }
    public int selectionColor() { return selectionColor; }
    public SelectionSet activeSelection() { return activeSelection; }
    public IntVec3 boxCornerA() { return boxCornerA; }
    public Integer draftingFloorY() { return draftingFloorY; }
    public Integer ceilingClipOffset() { return ceilingClipOffset; }
    public ViewFilter viewFilter() { return viewFilter; }
    public SymmetryPlane symmetryPlane() { return symmetryPlane; }
    public boolean dimUnselected() { return dimUnselected; }
    public boolean useHingePivot() { return useHingePivot; }

    public void setActiveSelection(SelectionSet selection) {
        this.activeSelection = selection;
    }

    public void setBoxCornerA(IntVec3 corner) {
        this.boxCornerA = corner;
    }

    public void setDraftingFloorY(Integer y) {
        this.draftingFloorY = y;
    }

    public void stepDraftingFloor(int deltaY, int defaultY) {
        if (this.draftingFloorY == null) {
            this.draftingFloorY = defaultY;
        } else {
            this.draftingFloorY += deltaY;
        }
    }

    public void setCeilingClipOffset(Integer offset) {
        this.ceilingClipOffset = offset;
    }

    public void stepCeilingClip(int delta, int defaultOffset) {
        if (this.ceilingClipOffset == null) {
            this.ceilingClipOffset = Math.max(1, defaultOffset);
        } else {
            this.ceilingClipOffset = Math.max(1, this.ceilingClipOffset + delta);
        }
    }

    public void setViewFilter(ViewFilter filter) {
        this.viewFilter = filter == null ? ViewFilter.ALL : filter;
    }

    public ViewFilter cycleViewFilter() {
        ViewFilter[] all = ViewFilter.values();
        this.viewFilter = all[(this.viewFilter.ordinal() + 1) % all.length];
        return this.viewFilter;
    }

    public void setSymmetryPlane(SymmetryPlane symmetryPlane) {
        this.symmetryPlane = symmetryPlane;
    }

    public void setDimUnselected(boolean dimUnselected) {
        this.dimUnselected = dimUnselected;
    }

    public void setUseHingePivot(boolean useHingePivot) {
        this.useHingePivot = useHingePivot;
    }
}
