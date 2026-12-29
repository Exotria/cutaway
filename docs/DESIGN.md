# Design Doc: Cutaway (v8 — NeoForge 1.21.1)

**Target Platform:** Minecraft 1.21.1 | NeoForge | Create: Aeronautics / Sable Sublevels (with Static Overworld Builds deferred to Phase B R&D)

**Core Concept:** A multiplayer-first, side-by-side **"CAD Exploded View"** workspace for building and editing compact contraptions in both Creative and Survival. Rather than disassembling real blocks into a separate dimension where modded logic breaks, **Cutaway** opens an ownerless **`CutawayRoom`** around a frozen target and projects a single shared, level, non-colliding **`ProxyView`** mirror alongside it. Anyone within reach can collaborate using a single zero-durability **Create-style Multitool** to split seams (with wireframe pulse feedback and terrain-clearance checks), select, push/pull, mirror, or rotate blocks (and attached entities), step redstone/Create ticks while physics stay locked, and inspect a unified **Edit Timeline** (with symmetric Undo/Redo and Blueprint export/import) and live break/change predictions via a Create-styled 2D Control Panel screen opened from a **Drafting Console** block or the Multitool's radial wheel.

## 1. Architecture Overview

```mermaid
flowchart LR
    P1["Player A (Survival / Creative)"] -->|"Multitool, Create Tools & Block Clicks"| View["Single Shared ProxyView (Level, Stride + Seams)"]
    P2["Player B (Same Room)"] -->|"Shared Seam View + Personal Floor/Selection"| View
    P1 & P2 -->|"Drafting Console / Multitool Wheel"| Panel["Create-Styled 2D Control Panel"]
    Panel -->|"View, Tick, Transform, Timeline & Export"| Room["Ownerless CutawayRoom (Locks + Async Queue)"]
    View -->|"Forward Place/Break/GUI/Glue/Belt/Transform"| Adapter["ISublevelAdapter (Sable / Headless Test Stub)"]
    Adapter <-->|"Sync, Tickets & versionId Hooks"| Real["Frozen Real Target (Sable Sublevel)"]
    Real -->|"Thread-Safe ModelData, Goggles & Shapes"| View
    Real -->|"Live Validation & Allowlisted Dry-Run Diff"| Overlay["Dual-Model Overlays (Real + Proxy)"]
```

| Component | Design Choice | Rationale |
| :--- | :--- | :--- |
| **Multiplayer Room Model** | Ownerless **`CutawayRoom`** + **1 shared `ProxyView`** + per-player Floor/Selection | Eliminates multi-view memory/sync multiplication while letting teams point at the exact same seam together. |
| **Targets Supported** | **Sable Sublevel Hierarchies** (MVP) & **Static Overworld Builds** (Phase B R&D) | Keeps MVP laser-focused on isolated Sable contraptions without Overworld border/claim complexity. |
| **Sublevel Isolation** | Thin **`ISublevelAdapter`** abstraction over Sable / Aeronautics | Decouples core logic from Sable runtime APIs so seam math, `versionId` Undo/Redo, X/Z rotation, collision checks, and container guards can run under fast headless JUnit tests. |
| **Workspace Host** | Repositionable, non-colliding, **level (`0°` pitch/roll)** Sable sublevel | Prevents terrain griefing, keeps `Drafting Floor` / `Y-Ceiling Clip` usable even on tilted mid-flight ships, allows Physics Staff arrangement, and uses the real build as a free live preview. |
| **Tooling** | Single **no-durability Multitool** (with radial wheel) + **Drafting Console / Anchor** block | Replaces 3–4 separate hotbar items with one Create-wrench-style **Drafting Multitool** and opens the Control Panel from the wheel without `Shift+Right-Click` misfires. |
| **Create & Vanilla Parity** | Delegated **Pick Block**, **Goggles/Jade**, **Clipboard**, and **Two-Click Pairing** (Glue/Belts/Links) | Ensures everyday Minecraft and Create habits work seamlessly on proxy blocks from day one. |
| **Async Loading & Seams** | Large configurable volume cap + tick-budgeted async queue + **wireframe pulse feedback** | Prevents server hitches during open/close/seam shifts, checks terrain clearance before expanding, and keeps chunk meshing fast and Sodium-friendly. |
| **Block Representation** | Custom non-ticking `cutaway:proxy_block` + `ProxyBlockEntity` | Sidesteps `BlockEntity#tick()`, multiblock instability, and kinetic crashes. Overrides `isSuffocating` / `isViewBlocking` to `false`. |
| **Control Interface** | Create-styled **2D Tabbed Screen** (opened via **Drafting Console** or Multitool radial wheel) | Pixel-perfect clicking, zero terrain clipping, zero extra keybinds, and decoupled rendering for reuse in Ponder. |
| **Versioned Edit Timeline** | Single in-memory `roomTimeline` ring buffer + symmetric Undo/Redo + Blueprint Export/Import | Powers `Personal Undo/Redo`, targeted non-conflicting teammate reverts/redos with hover arrows, and 1-click Create `.nbt` schematic snapshots. |
| **Tick & Prediction Engine** | Decoupled locked-physics ticking (`Pause / +1t / +10t / Live`) + **Allowlisted** Dry-Run | Steps redstone/kinetics (`neighborChanged` on) while keeping `canSurvive` suppressed; restricts `Dry-Run 1t` to safe allowlisted blocks so third-party modded BEs never crash or corrupt server networks. |
| **Crash & Idle Recovery** | Dirty-exit `SavedData` + auto-collapse for clean idle rooms + manual **"Resume Exploded View"** | Keeps servers tidy without losing seams, safely restores normal blocks after a crash, and guarantees rooms never stay stuck. |

## 2. Multiplayer Rooms, Concurrency & Unified Edit Timeline

### A. Ownerless Room Lifecycle (Single Shared View)
* **No Session Owner:** Any player within reach can open, join, edit, or close an **`CutawayRoom`**.
* **Single Shared `ProxyView`:** Every room maintains **one** shared `ProxyView` host sublevel so teammates always share the same stride and open seams without multiplying `ProxyBlockEntity` counts or network fan-out.
* **Level Spawn Alignment:** Even if the frozen real Aeronautics contraption is pitched, rolled, or rotated mid-flight, the `ProxyView` host sublevel always spawns **level (`0°` pitch, `0°` roll, snapped to the nearest `90°` yaw)** while preserving 1-to-1 local block coordinate mapping back to the tilted real contraption. This keeps `Drafting Floor`, `Y-Ceiling Clip`, and vertical seam gaps clean and navigable.
* **Per-Player State (`PlayerRoomState`):**
  * Each player keeps their own **virtual `Drafting Floor` Y-level** and **Y-Ceiling Clip** offset (moving yours never drops or blinds teammates), **SelectionSet** highlight color, and open forwarded GUI targets.
* **Idle Room Cleanup (Clean Auto-Collapse):**
  * When all players leave reach or log out for a configurable idle timeout (e.g., `10–15` minutes):
    * If the room is **clean** (zero invalid/`canSurvive`-failing blocks), automatically collapse it into a lightweight **"Resume Exploded View"** preset so abandoned ghost airships don't linger on multiplayer servers.
    * If fragile WIP blocks would pop off, **stay parked** safely until someone returns to close it or runs `/cutaway collapse`.

### B. Conflict Locking & Unified Edit Timeline (Symmetric Undo / Redo)
* **Server-Side Conflict Locking:** When two players attempt to push, pull, rotate, mirror, or step ticks on overlapping blocks/clusters in the same tick, the **first valid action wins** and the second receives a clean actionbar alert (*"Action blocked: block locked by teammate."*).
* **Single Unified `roomTimeline` Ring Buffer:**
  * Each `CutawayRoom` maintains **one** in-memory, bounded ring buffer (default `50` entries, server-configurable; cleared on room collapse so `BlockEntity` NBT snapshots never bloat RAM or world `SavedData`).
  * **Symmetric `versionId` Tracking (`APPLIED` ↔ `REVERTED`):** The room keeps a monotonically incrementing `nextVersionId` counter (never reused) and tags every touched coordinate with its current ID. Each spatial transform records `preVersion` and `postVersion` for **every coordinate in its combined source and destination footprints** (including destination air blocks) plus container NBT snapshots, and toggles between `APPLIED` and `REVERTED` in place:
    * **Undo (`APPLIED` → `REVERTED`):** Verifies every coordinate in the footprint still matches `postVersion` *and* any moved `BlockEntity`'s current NBT still matches its post-transform snapshot. Swaps blocks back and restores `preVersion`—cleanly unlocking earlier dependent transforms in reverse order.
    * **Redo (`REVERTED` → `APPLIED`):** Verifies every coordinate in the footprint still matches `preVersion` *and* container NBT still matches. Re-applies the transform and restores `postVersion`—automatically rejecting Redo if anything was placed into the old destination, looted, or ticked in the meantime.
  * **Direct Real-Contraption Edits:** Because builders may occasionally walk over to the frozen real hull (e.g., to tweak Create `ValueBox` dials or open a chest), the real target's `LevelChunk#setBlockState` and `BlockEntity#setChanged` hooks **always stamp a fresh `versionId`** and append a non-revertible manual entry to `roomTimeline`. Direct edits on the real ship can never bypass Survival Undo/Redo dupe protection.
  * **Survival Break / Place & Tick Barriers:**
    * In **Survival**, only 1-to-1 conserving spatial transforms (`Push/Pull`, `Rotate`, `Mirror`) are revertible/redoable. Manual **Break**, **Place**, **Clone**, and **Palette Swap** actions are still logged in the timeline (with player name/color and hover highlight) and stamp a new `versionId` (locking older snapshots touching those blocks), but are marked **Non-Revertible (Manual Edit)** so mined items can never be duped. *(Creative mode may optionally allow reverting manual edits.)*
    * Stepping `+1t`, `+10t`, or `Live Tick` inserts a visible **Tick Barrier** divider into the timeline (*"— Tick Step (+1t): earlier Survival snapshots locked —"*).
  * **Quick `Personal Undo / Redo` vs. Targeted Shared Revert / Redo:**
    * The footer **`Personal Undo`** and **`Personal Redo`** buttons scan `roomTimeline` for *your* most recent eligible `APPLIED` or `REVERTED` entry.
    * To revert or redo a teammate's transform, players open the **`Timeline` Tab**, hover the entry to inspect its highlight and **transform arrows** (directional push/pull arrows or curved X/Y/Z rotation arc), and click **`Revert`** or **`Redo`** on that row (gated by server config `allowTeammateRevert = true`). Reverted rows stay visible, dimmed with a **`Reverted`** badge and attribution (*"Reverted by Alex"*), and actions on a teammate's edit broadcast a brief notice to the room.
* **Blueprint Export & Schematic Overlay (`.nbt`):**
  * **`Export Blueprint (.nbt)`:** Snapshots the **real contraption's current block state** (without exploded proxy air gaps) and saves it as a standard Create schematic `.nbt` file (`schematics/cutaway_<name>_<timestamp>.nbt`), ready for Create's Schematicannon or Schematic Table. Completely Survival-safe. For nested Sable sublevels, exports the focused/root sublevel and notes if attached child sublevels are present.
  * **`Load Schematic Overlay`:** Loads an existing Create `.nbt` schematic as a translucent ghost template aligned to the exploded `ProxyView` so builders can hand-build or compare against an earlier revision.

### C. Async Opening / Closing, Chunk-Ticket Guards & Recovery Safeguards
* **Tick-Budgeted Progress Bar:** Opening, collapsing, or re-projecting a room batches proxy updates over multiple ticks at a configurable blocks-per-tick budget, sending compact custom batch packets instead of per-block vanilla updates.
* **Locked Transition States:** During `OPENING` or `CLOSING`, edits and tick steps are locked and a **Cancel** button is available so nobody interacts with a half-spawned proxy.
* **Chunk-Unload Split Protection:** Because a large airship at `stride = 2` doubles in size on every axis, the real contraption and its `ProxyView` can straddle simulation distance. Maintain temporary **chunk tickets** covering both the real target and `ProxyView` footprints while players are actively editing—and if either end's chunks ever unload unexpectedly, automatically safe-pause sync and `ModelData` snapshots instead of hitting unloaded-chunk NPEs or desyncs.
* **Recovery Safeguards:** Players can always collapse a room via `/cutaway collapse` (or `/cutaway reset`), or by **Shift + Right-Clicking** the frozen real contraption or a nearby **Drafting Console** block with the Multitool.
* **Crash-Safe Persistence & Manual Resume:**
  * Persist lightweight **view presets** (last stride, seams, view offset, overlay flags) and a dirty-exit flag in world `SavedData`—never carry a live frozen physics lock blindly across a crash.
  * On server restart after a crash or unclean shutdown, safely restore normal blocks on the real target and flag the saved preset as *"Safe Restart — previous session paused"*, offering a manual **"Resume Exploded View"** button on the contraption/console.

## 3. Unified Tooling, Seam Feedback & Terrain Safety

### A. Single No-Durability Multitool & Drafting Console
* **No Durability Loss:** Behaves like Create's Wrench in Survival (infinite durability), crafted from Create-tier materials (brass casing, precision mechanism, amethyst); free in Creative.
* **Zero-Keybind, Misfire-Free Control Panel Access:**
  * **Multitool Radial Wheel (`Open Console` slice):** Placed in the center/top slice of the Multitool's radial wheel so players can open the 2D Control Panel from anywhere inside the build with one quick flick—without overloading `Shift + Right-Click` and accidentally slamming open a menu when your crosshair slips off a thin shaft or wire.
  * **Right-Clicking a placed Drafting Console block** also opens the Control Panel (and doubles as the Survival drop-routing anchor chest/station).
* **Radial Mode Wheel:** Hold the Create-style tool wheel trigger (or scroll while holding `Alt`) to switch between:
  1. **Open Console:** Opens the 2D Control Panel for your active room.
  2. **Project / Open / Resume:** Opens an `CutawayRoom` on a Sable sublevel.
  3. **Seam Separator:** Right-click a block face to widen a seam (`+1`/`+2`); Shift + Right-click to reduce it (plays a clunk + *"No open seam to reduce."* if none exists).
  4. **Select:** Single/Multi-click, Box Drag, Slice/Plane, Connected Component (Flood-Fill), and Glue Group selection.
  5. **Transform (Push/Pull & Rotate):** Single-block or whole-selection nudge and edge-click X/Y/Z rotation.

### B. Unified Coordinate Formula & View Modes
The shared `ProxyView` stores a per-axis `baseStride` (`(sx, sy, sz)`) and three sorted lists of axis seams (`xSeams`, `ySeams`, `zSeams`), where each seam is `(cutIndex, gapSize)`:

$$\text{proxyX} = \text{originX} + x \cdot s_x + \sum_{\text{cutIndex} \le x} \text{gapSize}$$

1. **Compact + Seams (`1 × 1 × 1` + Seams):** Keeps the build solid and readable until you crack open specific seams.
2. **Global Stride (`2 × 2 × 2`):** Full CAD exploded view with a 1-block air gap between every single block on all axes.
3. **Deck Slice (`1 × 2 × 1`):** Separates horizontal decks vertically like an architectural cutaway while keeping walls intact.
4. **Reset All Seams:** Clears `xSeams`, `ySeams`, and `zSeams` nondestructively without touching the real target.

### C. Instant Batched Seam Shifts, Tactile Feedback & Terrain Safety
* **Fast Chunk-Friendly Seam Feedback (No Mesh Tweening):** Keep the actual block coordinate shift instant (via batched chunk-section updates so baked `IDynamicBakedModel` meshes stay Sodium/Embeddium-friendly with zero VBO swap flicker). Provide tactile "juice" cheaply with a **brief sliding wireframe pulse** along the seam plane, a **Create brass ratchet/piston sound**, and subtle **drafting particles**.
* **Terrain & Real-Target Collision Safety:**
  * Before widening a seam or switching to `Global Stride 2` / `Deck Slice`, calculate the new expanded `ProxyView` AABB in world space and check for intersections against **solid world terrain** and the **frozen real contraption**.
  * **Auto-Nudge First:** If the expansion would clip into a nearby wall, floor, or the real ship, automatically nudge/elevate the `ProxyView` sublevel away from the obstacle by the minimal clearance offset (playing a subtle shift cue).
  * **Blocked Fallback:** If the workspace is completely boxed in (e.g., inside a tight cave or hangar) with no valid clearance, **abort the expansion**, flash the obstructing boundary in **amber/red**, and alert the player (*"Cannot widen seam: blocked by terrain. Use Arrange Mode to reposition."*).

### D. Safe View-Only Seam Placement
* If the real position across an open seam is **empty air**, placement succeeds normally and visually lands on the **other side of the open seam**.
* If the real position across the seam is **occupied**, placement is **always blocked** with a red *"Occupied Across Seam"* wireframe outline so routine clicks never accidentally shear belts, pipes, or Super Glue. To deliberately stretch a hull, builders use **`Slice Select` + `Push`** (which provides a live ghost preview and multiblock warnings before moving anything).

## 4. Create-Themed Tabbed 2D Control Panel

A crisp, non-pausing **2D Create-styled screen** (matching Create's Clipboard / Schematicannon aesthetic)—featuring a **riveted brass frame**, warm **blueprint-blue / parchment faceplate**, **riveted brass folder tabs**, spinning **decorative cogwheel accents**, **Nixie-tube status readouts**, and tactile **mechanical toggle switches**.

* **Access:** Opened by **right-clicking a Drafting Console block** or selecting **`Open Console`** from the **Drafting Multitool's radial wheel**—zero extra keybinds and zero accidental `Shift+Right-Click` popups.
* **Decoupled Renderer Architecture:** Visual rendering is cleanly separated from screen input handling so **Ponder** scenes can embed a non-interactive mockup of the exact same panel without duplicating textures.

### Tabbed Control Panel Layout

**Persistent Header & Footer (Always Visible):**
* **Header:** `Nixie Status Readout` (Room ID, View Mode, Tick State) | `Close Screen (X)`
* **Footer:** `Personal Undo` | `Personal Redo` | `Close & Unfreeze Room`

| Tab | Control / Button | Function |
| :--- | :--- | :--- |
| **Tab 1: `View`** | `Compact + Seams` / `Global Stride 2` / `Deck Slice` | Switches the shared `ProxyView`'s `baseStride` mode (with terrain clearance check). |
| | `Reset All Seams` | Clears all X/Y/Z seams nondestructively with wireframe pulse feedback. |
| | `Drafting Floor` + `▲/▼` | Toggles your **personal** virtual slice floor and steps its Y-level. |
| | `Ceiling Clip` + `▲/▼` | Hides/ghosts proxy blocks above `draftingFloorY + N` for unobstructed cutaway editing. |
| | `Mechanics Only` / `Highlight Matching` | Ghosts decorative hull blocks (leaving kinetics/pipes/redstone solid) or highlights all blocks matching your held/hovered block. |
| **Tab 2: `Tick & Diag`** | `⏸ Pause` / `⏭ +1t` / `⏩ +10t` / `▶ Live Tick` | Controls decoupled locked-physics ticking for redstone, block ticks, and Create kinetics. |
| | `🔍 Dry-Run 1t` | Isolated 1-tick simulation on a cloned `FakeLevel` for **allowlisted** blocks only (capped separately with warning). |
| | `Break / Change` / `Super Glue` / `Connectors` / `CoM` | Toggles always-on pop-off/mutation highlights, glue + orphan outlines, belt/chain beams, and Center of Mass crosshairs. |
| | `Mass / Lift & Selection Tally` | Live Aeronautics readout of total mass vs. buoyancy/lift plus a Bill of Materials count for your active `SelectionSet`. |
| **Tab 3: `Transform`** | `Push/Pull` ↔ `Rotate Mode` | Switches the Transform mode between face nudging and face-normal rotation. |
| | `Center Pivot` ↔ `Hinge Pivot` | Spins in place around snapped integer pivot or swings around clicked edge. |
| | `Mirror (X / Z)` & `Symmetry Plane` | Mirrors the active selection across X or Z, or toggles a live port-to-starboard symmetry plane for building. |
| | `Clone` / `Mirror-Clone` / `Palette Swap` | Duplicates/mirrors a sub-assembly (Survival-safe via inventory/toolbox payment) or performs a 1-to-1 block type swap in selection. |
| | `Dim Unselected` / `Arrange Mode` | Dims blocks outside your `SelectionSet`, or moves/rotates/sinks the `ProxyView` vertically. |
| **Tab 4: `Timeline`** | `Scrollable Edit Feed` | Shows timestamp, player color/name, action summary, status badge (`Applied` / `Reverted` / `Locked` / `Manual`), and **Tick Barrier** dividers. |
| | `Hover-to-Highlight + Arrows` | Hovering any row outlines its affected blocks in the `ProxyView` and renders **directional push/pull arrows** or a **curved X/Y/Z rotation arc**. |
| | `Targeted Revert / Redo` | Flips that specific non-conflicting transform between `APPLIED` and `REVERTED` (teammate actions gated by `allowTeammateRevert` and broadcast to the room). |
| | `Export Blueprint (.nbt)` / `Load Overlay` | Saves the real contraption's current state as a Create schematic `.nbt`, or loads an existing `.nbt` as a ghost template. |

## 5. Static Overworld Builds (Deferred Phase B R&D)

Static Overworld builds are explicitly deferred past the Sable-native MVP so the core mod stays clean and rock-solid. Two candidate architectures will be evaluated in Phase B:
* **Option A — In-Place Bounded Box:** Capture a region via corner-to-corner drag or flood-fill, use an O(1) `Long2ObjectMap` chunk-keyed spatial index for Overworld hooks, enforce a hard bounding-box wall, respect `cutaway:unmovable`, and validate every transform destination against claim mods (FTB Chunks / OPAC).
* **Option B — Temporary Sable Sublevel Lift:** Convert the selected Overworld region into a temporary frozen Sable sublevel during editing (gaining native O(1) isolation) and stamp it back on close—requires solving border hazards (preventing adjacent water/lava/sand from flooding the empty hole, handling severed external pipes/cables, and crash-safe re-insertion).

## 6. Core Data Model

* **`ISublevelAdapter` (Testing & Engine Boundary)**
  * Thin interface abstracting Sable sublevel creation, freezing/unfreezing, coordinate transforms, chunk-ticket management, and nested child enumeration—allowing pure-logic unit tests to run headlessly in JUnit without Minecraft/Sable loaded.
* **`CutawayRoom` (Shared Room State — SavedData Backed)**
  * `roomId`: `UUID`
  * `rootTargetId`: Sable Sublevel ID
  * `roomState`: Enum (`OPENING`, `ACTIVE`, `CLOSING`, `PAUSED_UNLOADED`) + async progress counter
  * `lastActivityTick`: `long` (drives clean idle auto-collapse)
  * `proxyView`: Single shared `ProxyView`
  * `tickMode`: Enum (`PAUSED`, `STEPPING`, `LIVE_LOCKED_PHYSICS`)
  * `pendingStepTicks`: `int`
  * `nextVersionId`: `long` (monotonically incrementing room-wide version counter)
  * `coordVersions`: `Map<BlockPos, Long>` (latest `versionId` per real coordinate)
  * `roomTimeline`: Bounded in-memory ring buffer (`maxTimelineEntries = 50` default) of `TimelineEntry` (`entryState`: `APPLIED`/`REVERTED`, `lastRevertedBy`, actor UUID/color, timestamp, `TransformOp` / manual edit / tick barrier, combined source+destination footprint with `preVersion`/`postVersion`, NBT snapshots, attached-entity deltas)
  * `activeLocks`: Map of block/cluster conflict locks held during same-tick edits
  * `players`: `Map<UUID, PlayerRoomState>`
* **`PlayerRoomState` (Per-Player)**
  * `selectionColor`: Unique tint for multiplayer readability
  * `activeSelection`: `SelectionSet` (shared real-coordinate highlight across both models)
  * `draftingFloorY`: Personal virtual floor elevation
  * `ceilingClipOffset`: Optional personal Y-ceiling clip height (`null` = disabled)
  * `viewFilter`: Enum (`ALL`, `MECHANICS_ONLY`, `HIGHLIGHT_MATCHING`)
  * `symmetryPlane`: Optional live symmetry axis/plane for port-to-starboard building
* **`ProxyView` (Single Shared Host Sublevel)**
  * `proxyHostSublevelId`: Static, non-colliding, level (`0°` pitch/roll) Sable sublevel hosting this mirror
  * `workspaceTransform`: World position, snapped cardinal yaw, vertical offset
  * `clusters`: `Map<SublevelId, ProxyCluster>` (`baseStride`, `x/y/zSeams`, `bounds`, `constraints`)
* **`ProxyBlockEntity` (Lightweight, Non-Ticking)**
  * `targetSublevelId`, `targetLocalPos`, `cachedState`, thread-safe `cachedShape`

## 7. Sync, Create Tool Parity, Tick Control & Transforms

### A. Two-Way Sync & Create / Vanilla Interaction Parity
* **Two-Way Sync:** Proxy clicks forward to `(targetSublevelId, targetLocalPos)`. Gated Mixins on `LevelChunk#setBlockState` and `Level#sendBlockUpdated` sync the shared `ProxyView` in real time, and direct edits on the real contraption bump `versionId` and log to `roomTimeline`.
* **Middle-Click Pick Block:** `cutaway:proxy_block` overrides `getCloneItemStack` to delegate directly to `cachedState` (and real `BlockEntity` where appropriate) so middle-clicking grabs the real block item.
* **Two-Click Create Pairing Tools:** Intercept first and second clicks on `cutaway:proxy_block` for **Super Glue**, **Mechanical Belts**, **Display Links**, and **Chain Conveyors**, remapping both endpoints onto `(targetSublevelId, targetLocalPos)` before Create validates distance and axis alignment.
* **Engineer's Goggles, Jade / WTHIT & Clipboard:**
  * Delegate `IHaveGoggleInformation` on `ProxyBlockEntity` to the real `BlockEntity` so players see live RPM, SU stress, and fluid tank levels inside the exploded view.
  * Register a lightweight Jade / WTHIT plugin displaying the mirrored real block's name, state, and BE data instead of `cutaway:proxy_block`.
  * Forward **Create Clipboard** right-clicks directly to the real `BlockEntity` to copy/paste funnel filters, Redstone Link frequencies, and threshold settings.
* **No-Collision Camera Fix:** `cutaway:proxy_block` overrides `isSuffocating()` and `isViewBlocking()` to `false`, and cancels `RenderBlockScreenEffectEvent` client-side.

### B. Decoupled Locked-Physics Tick Control & Virtual Floor
* **Decoupled Tick Stepping (`+1t`, `+10t`, `Live Tick`):**
  * During `PAUSED`, gate `BlockEntity` ticks, scheduled `LevelTicks`, `neighborChanged`, and `canSurvive`.
  * During `+1t`, `+10t`, and `Live Tick`, allow `BlockEntity` ticks, `LevelTicks`, and **`neighborChanged`** to execute normally so redstone and Create kinetics actually propagate—while keeping **`canSurvive` overridden to `true`** (and suppressing support-failure `destroyBlock` calls) so intentionally floating WIP blocks stay put with their red warning highlight. Sable physics, gravity, and thrusters remain strictly locked.
* **Per-Player Virtual `Drafting Floor` (Anti-Flight Safe):**
  * Implement each player's `Drafting Floor` as a **virtual `VoxelShape`** injected into `CollisionGetter#getBlockCollisions` (keyed to that player's `draftingFloorY` and clamped to the `ProxyView` bounds) identically on client and server.
  * Explicitly reset `aboveGroundTickCount` on `ServerGamePacketListenerImpl` while a Survival player is standing on their virtual floor so servers never rubber-band or kick them for flying.

### C. Unified Transforms, Attached Entities, Mirroring, Cloning & Palette Swap
* **Scope:** Hovering an unselected block transforms that single block; hovering a selected block transforms the entire `SelectionSet`.
* **Push/Pull & Edge-Click Rotation:** Right-click face = Push (`-face`); Shift + Right-click = Pull (`+face`). Hovering any of the 12 outer bounding-box edges auto-selects its axis (**Red = X**, **Green = Y**, **Blue = Z**) with a curved directional arrow arc and live ghost preview (`Right-Click = +90°`, `Shift+Right-Click = -90°`). Fallback **Rotate Mode** (`Transform` tab) uses clicked face normal.
* **Attached Non-Block Entities:** Atomic `Push/Pull`, `Rotate`, and `Mirror` also query and attempt to translate/rotate/mirror attached non-block entities inside the selection's bounding box—such as **Item Frames**, **Glow Item Frames**, **Paintings**, **Armor Stands**, and **Create Seats**—updating their coordinates, facing/attachment `BlockPos`, and yaw/pitch. If an entity cannot be cleanly re-attached (e.g., a Painting rotated onto a pitch/roll axis), warn the player and leave it safely positioned rather than silently popping or deleting it.
* **Mirror Transform & Live Symmetry Plane:** Supports atomic `Mirror / Flip` (X or Z) on any `SelectionSet` via `BlockState#mirror`, plus an optional **Live Symmetry Plane** toggle in the `Transform` tab that mirrors real-time block placements/breaks across the ship's centerline (honoring Survival inventory/toolbox consumption).
* **Clone / Mirror-Clone & Palette Swap:**
  * **Clone / Mirror-Clone:** Duplicates or mirrors a `SelectionSet` (e.g., engine nacelles or turrets) to a previewed offset—free in Creative; verifies and consumes exact required materials from player inventory and Create toolboxes in Survival.
  * **Palette Swap:** 1-to-1 find-and-replace of a block type inside `SelectionSet` (e.g., Oak Planks → Spruce Planks), verifying exact Survival item counts before executing atomically.
* **Strict Collision Blocking & Non-Tiltable Warn-and-Proceed:**
  * If any destination coordinate overlaps a non-selected block, **abort the transform**, render collisions in pulsing red, play a clunk/buzzer, and display an actionbar alert.
  * Uses a custom X/Z property remapper (`FACING`, `AXIS`, slabs, stairs, Create shafts/gearboxes/funnels) and integer-grid **Center Pivot** snapping. Non-tiltable blocks (torches, redstone dust, repeaters, rails, chests, beds) **warn and proceed**—staying **upright** at their new rotated coordinates with active `canSurvive` suppression and a red/amber `Break/Change` highlight.
* **Container-Safe Atomic Two-Pass Execution:**
  * **Pass 1 (Snapshot & Silent Clear):** Snapshot `BlockState`, `BlockEntity` NBT, and attached entities inside the selection, then clear old positions while **suppressing `BlockBehaviour#onRemove` item drops** so chests, barrels, and Create vaults never spill their contents mid-transform.
  * **Pass 2 (Transform, Write & Sync):** Write transformed states, remapped NBT, and repositioned attached entities to destinations, stamp a new `versionId` and append to `roomTimeline`, update Sable constraint anchors and `SelectionSet`, and run a single sync pass.

### D. Survival Economy & Drop Routing
* **Fair Mining & Placement:** Consumes real inventory / Create toolbox items; delegates mining speed, tool tier, enchantments, and durability to the real block. Scoped proxy reach bonus (`1.75x–2.0x`) applies only to `cutaway:proxy_block`.
* **Popped Item Routing on `Unfreeze Anyway`:** Routes detached invalid items into a nearby **Drafting Console / Anchor chest** first; if none exists or it's full, routes to the player who clicked Close (overflow dropping neatly at the real contraption).

## 8. Overlays, Rendering, Nested Sublevels & Ponder

* **Two-Tier Break & Change Predictor:**
  * **Tier 1 (Always-On):** Incremental `canSurvive()` + `updateShape()` check highlighting pop-offs in **pulsing red** and state mutations in **amber**.
  * **Tier 2 (`Dry-Run 1t` — Strict Allowlist):** Clones states + NBT into an isolated `FakeLevel` under a **separate, smaller configurable block/volume cap** (with an opt-in warning above the threshold). **Only executes ticks for an explicit allowlist** (vanilla redstone, scheduled block ticks, and Create kinetics/mechanical blocks) so third-party modded `BlockEntity`s (AE2, Mekanism, etc.) can never crash on `ServerLevel` casts or corrupt live server wireless/cable networks. Unknown modded `BlockEntity`s are skipped and tagged with a neutral **grey *"Skipped in Dry-Run"* outline**.
* **Hybrid Rendering Pipeline:** `IDynamicBakedModel` querying a **thread-safe snapshot** of `realLevel` `ModelData` (preserving CTM/casings safely under Sodium/Embeddium worker threads), delegated `RenderType` and `BlockColors`, `QuadTransformers.settingMaxEmissivity()`, static `PartialModel` baking for Create shafts/cogwheels (selective BER fallback), and `try/catch` placeholder cubes.
* **Nested Sublevels:** 1-to-1 hierarchy mirroring with independent child `ProxyCluster`s (no grid merging), recursive freezing, colored anchor badges, virtual tether lines, and Focus Mode.
* **Ponder Onboarding (4 Focused Chapters):** Reuses the decoupled Control Panel renderer as an animated, non-interactive mockup across four chapters (*View Modes*, *Seams & Placement*, *Push/Pull, Mirror & Rotation*, *Tick Control & Diagnostics*).

## 9. Modding Hygiene, Lag & Crash Risk Checklist

* **Headless Unit Testability (`ISublevelAdapter`):** Keep all pure-logic engines (unified seam/stride math, `versionId` symmetric Undo/Redo, X/Z rotation property remapping, collision blocking, and container-drop guards) decoupled from Sable and Minecraft runtime classes so JUnit tests catch regressions in seconds.
* **Chunk & Dimension Unload Safety:** Never hold strong references to `Level` or `BlockEntity` across unloads. Maintain temporary chunk tickets for active rooms (with safe-pause fallback if chunks unload) and clear all client-side proxy render caches, timeline hover visuals, schematic overlays, and wireframe pulse effects on `ClientPlayerNetworkEvent.LoggingOut` and `LevelEvent.Unload`.
* **Container Drop Suppression on Moves:** Always suppress `onRemove` item scattering during Pass 1 of atomic transforms (`Push/Pull`, `Rotate`, `Mirror`) so moving chests/vaults/hoppers never duplicates or spills inventories.
* **In-Memory Timeline Budget:** Keep `roomTimeline` strictly in-memory (dropped on room collapse) with a configurable entry cap (`maxTimelineEntries = 50`) so `BlockEntity` NBT snapshots never bloat RAM or world saves.
* **Thread-Safe Chunk Meshing:** Sodium/Embeddium build chunk meshes on background threads. Never query mutable `realLevel` `BlockEntity`s directly from `IDynamicBakedModel#getQuads`; snapshot `ModelData` and `VoxelShape` on the main client thread during sync updates.
* **Compact Batch Networking:** Never fire thousands of individual `ClientboundBlockUpdatePacket`s when opening a room or widening a seam. Send compact custom batch packets and trigger one chunk-section rebuild.
* **Mixin Discipline:** Prefer NeoForge events and MixinExtras (`@WrapOperation`, `@ModifyReturnValue`) over `@Overwrite` or brittle `@Redirect` to stay compatible with Create, Sable, Flywheel, and Sodium.
* **Config & Tag Separation:** Split `ServerConfig` (volume caps, `Dry-Run` cap, `maxTimelineEntries`, `allowTeammateRevert`, idle auto-collapse timeout, reach multiplier, blocks-per-tick budget) from `ClientConfig` (overlay opacity, pulse intensity) and expose `cutaway:unmovable`, `cutaway:hull_decorative`, and `cutaway:dry_run_allowlist` via standard `BlockTags`.

## 10. Development Milestones (With Explicit MVP Cutline)

### Phase A — MVP Vertical Slice (Playable, Native-Feeling Core)
1. **Milestone 1 — Core Room, `ISublevelAdapter`, Async Loading & Hybrid Rendering**
   * `ISublevelAdapter` + headless JUnit test suite for seam math, `versionId` symmetric Undo/Redo, and collision guards.
   * Ownerless `CutawayRoom` + single shared **level (`0°` pitch/roll)** `ProxyView` for **Sable sublevels**, temporary chunk-ticket loading, tick-budgeted `OPENING`/`CLOSING` progress bar with Cancel button, clean idle auto-collapse, dirty-exit `SavedData`, manual resume presets, and `/cutaway collapse`.
   * `cutaway:proxy_block` (camera suffocation fix, thread-safe cached `VoxelShape`), unified `baseStride` + `x/y/zSeams` mapper, instant batched seam shifts with wireframe pulse + brass ratchet audio + terrain-clearance check, `IDynamicBakedModel` + `PartialModel` + `try/catch` fallback, and batched two-way sync (with real-side `versionId` stamping).
2. **Milestone 2 — Multitool, 2D Control Panel, Survival Core & Create Parity**
   * Single no-durability **Drafting Multitool** (radial wheel with `Open Console`, `Project`, `Seam`, `Select`, `Transform`) + placeable **Drafting Console** block.
   * Create-styled **2D Tabbed Control Panel** (decoupled renderer, `View` + `Transform` basics, unified `roomTimeline` ring buffer with symmetric `versionId` + NBT anti-dupe checks wired to the footer `Personal Undo` and `Personal Redo` shortcuts).
   * **Muscle-Memory Parity:** Middle-click **Pick Block** (`getCloneItemStack`), **Engineer's Goggles** (`IHaveGoggleInformation`) + **Jade/WTHIT** delegation, **Create Clipboard** forwarding, and **Two-Click Create Pairing** remapping (Super Glue, Mechanical Belts, Display Links, Chain Conveyors).
   * Survival mining/placement conservation, scoped reach, `stillValid` GUI Mixin, `IWrenchable`, **Tier 1 Always-On `canSurvive` Warning Overlay**, and container-safe atomic `Push/Pull` + **Y-axis** `Rotate` (including attached hanging entities) with strict collision blocking.

### Phase B — Post-MVP Expansions (Zero-Refactor Add-ons)
3. **Milestone 3 — Edit Timeline UI, Blueprint Export, Cutaways & Full CAD Transforms**
   * Control Panel **`Timeline` Tab** with scrollable edit feed, **hover-to-highlight + directional/rotational transform arrows**, Tick Barrier dividers, config-gated targeted **Revert / Redo** for teammates' edits (with room broadcast), and **`Export Blueprint (.nbt)`** to Create schematics.
   * Server-side conflict locking, per-player `SelectionSet` colors, Ping Twin, Dim Unselected, **Y-Ceiling Clip**, and **`Mechanics Only` / `Highlight Matching`** view filters.
   * Per-player **virtual `Drafting Floor`** (`CollisionGetter` injection + `aboveGroundTickCount` reset).
   * Custom **X/Z pitch/roll property remapper**, upright non-tiltable warn-and-proceed, integer pivot snapping, `Hinge` pivot, **Mirror Transform**, **Live Symmetry Plane**, **Clone / Mirror-Clone**, **Palette Swap**, and Create NBT remapping (Belts, Tanks, Vaults, Links).
4. **Milestone 4 — Tick Control, Allowlisted Dry-Run, Nested Sublevels & Aeronautics Telemetry**
   * Decoupled locked-physics tick stepping (`Pause / +1t / +10t / Live Tick`) + separately capped, **allowlisted Tier 2 Simulated 1-Tick Dry-Run** (with grey *"Skipped in Dry-Run"* outlines for unknown modded BEs).
   * Nested sublevels (child `ProxyCluster`s, anchor badges, tether lines, Focus Mode), Console/Anchor chest-first drop routing, Super Glue + Orphan overlay, Belt/Chain connectors, **Center of Mass** crosshair, and **Mass / Lift & Selection Bill of Materials** readouts.
5. **Milestone 5 — Polish, Schematic Import, Ponder Chapters & Optional Overworld R&D**
   * **Schematic Overlay (Import `.nbt`)** ghost template loader.
   * Crafting recipes, Server/Client config tuning, Sodium/Embeddium/Flywheel hardening, optional `ValueBox` proxy bridge, and four **Ponder** chapters.
   * Evaluate Static Overworld Build support (Option A Bounded Box vs. Option B Temporary Sable Sublevel Lift).
## 11. Sable 2.0.x Runtime Integration Notes

* **Connectivity Splitter Suppression (`SubLevelHeatMapManager`):** Sable 2.0.x runs `SubLevelHeatMapManager#tick()` to flood-fill solid connectivity and split disconnected blocks into separate sub-levels. Because `ProxyView` spaces every block across air gaps (`stride = 2` or open seams) and frozen real sub-levels may have temporarily detached WIP blocks mid-edit, Cutaway suppresses `SubLevelHeatMapManager` ticking for all active `ProxyView` host sub-levels and frozen real target sub-levels.
* **Sub-Level Loading Tickets:** Uses Sable's native `SubLevelTicketLoadingSystem` / `SubLevelLoadingTicket` API to keep both the real target and `ProxyView` co-loaded across simulation-distance boundaries.
