# Cutaway

**Interactive CAD Cutaway, Seam-Drafting & Recursive Honey Glue Workspace for Minecraft 1.21.1**  
*(NeoForge 21.1 | Create 6.0 | Create: Aeronautics / Simulated 1.3 | Sable 2.0 | Ponder)*

Cutaway projects a frozen, stride-spaced, seam-splittable **proxy mirror** (`cutaway:proxy_block`) into a level (`0°` pitch/roll), non-colliding Sable sub-level alongside your real contraption. Builders collaborate inside a single ownerless **`CutawayRoom`** in Creative or Survival—splitting seams, transforming sub-assemblies without spilling container contents, stepping redstone/Create kinetics with locked physics, exporting/overlaying Create `.nbt` schematics, and one-click Honey Gluing floating contraptions—while the real contraption stays intact as a live preview.

---

## Key Features

### 1. Ownerless Multiplayer Cutaway Rooms & Seams
* **Single Shared, Level `ProxyView`:** Always spawns level (`0°` pitch/roll, snapped cardinal yaw) even for tilted mid-flight ships, with terrain-clearance auto-nudge and Sable `SubLevelHeatMapManager` connectivity-splitter suppression.
* **Unified Stride + Seams:** Instant batched switching between **Compact + Seams (`1×1×1`)**, **Global Stride 2 (`2×2×2`)**, and **Deck Slice (`1×2×1`)**, plus arbitrary X/Y/Z seam splits with sliding wireframe pulses and piston audio.
* **Crash & Idle Safety:** Dirty-exit `SavedData` recovery, tick-budgeted async opening, Sable force-load tickets, and clean auto-collapse for idle rooms with zero invalid support blocks.

### 2. Tools, Control Panel & Create Parity
* **Drafting Multitool (`cutaway:drafting_multitool`):** Zero-durability tool with a **Create-style Radial Wheel** (Right-Click air) and **`Alt + Mouse Scroll`** mode cycling (`Open Console`, `Project`, `Seam Separator`, `Select`, `Transform`).
* **Drafting Console (`cutaway:drafting_console`):** Opens the Create-styled **2D Tabbed Control Panel** (`View`, `Tick & Diag`, `Transform`, `Timeline`) and hosts a 27-slot Survival drop-routing anchor chest.
* **Recursive Honey Glue (`cutaway:recursive_honey_glue`):** Dedicated durability-based tool modeled after Create: Aeronautics' Honey Glue. Right-Click any floating contraption to verify it is disconnected from terrain/scaffolding/fluids and within safety caps—highlighting grounding contacts in **red** if grounded, or decomposing into minimal overlapping 3D boxes and spawning authentic Simulated `HoneyGlueEntity` volumes (falling back to Create `SuperGlueEntity` if Simulated is absent).
* **Create & Vanilla Parity:** Delegated Pick Block, Engineer's Goggles (`IHaveGoggleInformation`), `IWrenchable`, Create Clipboard, Two-Click Pairing (Super Glue, Mechanical Belts, Display Links), and static Flywheel `PartialModel` chunk baking for shafts and cogwheels.

### 3. Survival Ergonomics, CAD Transforms & Diagnostics
* **Per-Player Virtual `Drafting Floor` & `Y-Ceiling Clip`:** Walk across exploded air gaps at any Y-layer in Survival without dropping teammates (with server-side `aboveGroundTickCount` reset to prevent fly kicks), plus scoped `proxyReachMultiplier`.
* **Atomic CAD Transforms & Symmetric Timeline:** Container-safe two-pass `Push/Pull`, `Rotate` (`X`/`Y`/`Z` with Center or Hinge pivot + upright non-tiltable warnings), `Mirror`, `Clone`/`Mirror-Clone`, `Palette Swap`, `Live Symmetry Plane`, and `CreateNbtRemapper` backed by a monotonic `versionId` + NBT anti-dupe **Edit Timeline** with hover arrows & rotation arcs.
* **Blueprints & Overlays:** 1-click **Export Blueprint (`.nbt`)** and **Schematic Ghost Overlay** loader (cyan = missing, amber = mismatched), Tier 1 pulsing red `canSurvive` warnings, Tier 2 allowlisted `Dry-Run 1t` (grey *"Skipped in Dry-Run"* for unknown modded BEs), Honey/Super Glue + Orphan outlines, Belt connector beams, 3D Center of Mass crosshairs, and Mass/Lift + Selection BOM telemetry.
* **Ponder Onboarding:** Four built-in Ponder chapters on the Drafting Console, Multitool, and Recursive Honey Glue.

---

## Commands

| Command | Description |
| :--- | :--- |
| `/cutaway status` | Show active room state, stride, and timeline count |
| `/cutaway mode <compact\|stride2\|deck>` | Switch active room view mode |
| `/cutaway autoglue` | Run Recursive Floating Honey Glue on the block you are looking at |
| `/cutaway overlay load [filename]` | Load latest (or named) `.nbt` from `schematics/` as a ghost overlay |
| `/cutaway overlay clear` | Clear the active Schematic Ghost Overlay |
| `/cutaway collapse` / `/cutaway reset` | Emergency collapse & unfreeze active rooms |

---

## Architecture & Building

* `io.github.exotria.cutaway.core` — 100% pure-Java engine (`ISublevelAdapter`, `CoordinateMapper`, `EditTimeline`, `TransformEngine`, `CadOperations`, `AutoGluePlanner`, `OrphanAndGlueAnalyzer`, `TelemetryCalculator`, `DryRunSimulator`, `SchematicDiffEngine`, `CutawayRoom`) verified by fast headless JUnit 5 tests.
* `io.github.exotria.cutaway.mc` — NeoForge 1.21.1, Sable 2.0.7, Create 6.0.10, Simulated 1.3.2, and Ponder 1.0.82 integration.

```bash
# Run headless JUnit 5 suite (~0.3s)
./gradlew test

# Build the NeoForge 1.21.1 mod JAR
./gradlew build
```

See [docs/DESIGN.md](docs/DESIGN.md) for the full technical design document.
