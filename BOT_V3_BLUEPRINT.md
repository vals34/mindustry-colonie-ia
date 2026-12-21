# Mindustry Autonomous Bot v3 — Technical Blueprint (Serpulo)

> Goal: Transform `colony-bridge` from a fragile v1/v2 heuristic prototype into a genuinely intelligent, self-deploying, self-defending, self-upgrading autonomous Mindustry (Serpulo, v8 build 160.8) bot capable of beating **10+ distinct real maps/challenges** with zero human intervention after launch and zero cheats (`directPlaced == 0`).

---

## 1. Root-Cause Audit of v2 Weaknesses

Inspecting `/workspace/mindustry/supervisor/client-mod/src/colony/ColonyMason.java` and `ColonyBotBrain.java` reveals the exact structural reasons v2 looks weak and stalls on harder maps:

1. **Anti-packing drill rule (`ColonyMason.java:291`)**: `if(touchesPlayerBuilding(drill, x, y)) continue;` forbids placing two 2×2 drills adjacent to each other on the same ore patch. Instead of packing 4–8 drills onto a rich patch feeding one trunk belt, v2 wastes ore tiles and builds sprawling single-drill spaghetti belts.
2. **Naive conveyor routing (`ColonyMason.java:320–360`)**: `straightToCore` walks L-shapes without **Bridge Conveyors** (cannot jump over rivers, walls, or perpendicular factories), without **trunk-line merging** (every drill tries to claim its own path to the Core), and with direct `tile.setBlock` reorientation.
3. **Ad-hoc single-block factory placement (`ColonyBotBrain.java`)**: Placing a `SiliconSmelter`, then hunting for a `Sand` belt, then hunting for a `Coal` belt, then hunting for a `PowerNode` causes frequent belt collisions, unpowered smelters, and phase deadlocks (e.g. stuck in `épargne convoyeurs` or `épargne usine air`).
4. **Blocking linear phase machine**: `ColonyBotBrain.step()` returns early on the first unmet sub-goal. If one drill or export fails, defense, power, and unit production freeze completely.
5. **No true terrain/chokepoint analysis**: Defense is placed by crude vector direction toward spawn rather than tracing Mindustry's actual enemy ground flowfield to find natural map bottlenecks.
6. **No Mono/Poly support economy**: Alpha remains the sole builder/miner. In real Serpulo play, **Monos** (auto-miners) and **Polys** (auto-builders/rebuilders) multiply economy and resilience by 3–5×.
7. **1-by-1 unit trickle**: Combat units attack as soon as spawned instead of staging into a critical-mass squad that overwhelms enemy turrets.

---

## 2. Authoritative Sources & Native Mindustry APIs

### 2.1 Mindustry Native AI & Schematics (`Anuken/Mindustry`)
All classes below are verified present in `/workspace/mindustry/test/server-160.8.jar` and `https://github.com/Anuken/Mindustry/tree/master/core/src/mindustry/ai`:

- **`mindustry.ai.Pathfinder`** (`https://raw.githubusercontent.com/Anuken/Mindustry/master/core/src/mindustry/ai/Pathfinder.java`):
  - `Vars.pathfinder.getField(state.rules.waveTeam, Pathfinder.costGround, Pathfinder.fieldCore)` exposes `int[] completeWeights` (when `field.hasCompleteWeights()` is true).
  - Walking downhill on `completeWeights` from every tile in `Vars.spawner.getSpawns()` yields the **exact path** enemy ground units take to our Core.
- **`mindustry.ai.BaseBuilderAI`** (`https://raw.githubusercontent.com/Anuken/Mindustry/master/core/src/mindustry/ai/BaseBuilderAI.java`):
  - Demonstrates the exact downhill walk on `completeWeights` to compute `IntSet path` (buffered by `Geometry.d8`) so factories are never built on top of the enemy corridor.
  - Demonstrates `Schematics.rotate(part.schematic, rotation)`, `Build.validPlace(...)`, and drill-tile validation (`incorrect == 0 && correct > 0`).
- **`mindustry.ai.BaseRegistry`** (`https://raw.githubusercontent.com/Anuken/Mindustry/master/core/src/mindustry/ai/BaseRegistry.java`):
  - Loads **211 built-in `.msch` schematics** from `baseparts/` inside `server-160.8.jar`, indexed by `required` resource (`Vars.bases.forResource(Items.coal)`, etc.) and sorted by `tier` (build cost).
- **`mindustry.game.Schematics`** (`https://raw.githubusercontent.com/Anuken/Mindustry/master/core/src/mindustry/game/Schematics.java`):
  - `Schematics.readBase64(String)` or programmatic `new Schematic(Seq<Stile>, StringMap, width, height)`
  - `Schematics.rotate(Schematic, int steps)`
  - `Vars.schematics.toPlans(Schematic, int x, int y)` → produces `Seq<BuildPlan>` that can be queued directly onto Alpha (`player.unit().addBuild(plan)`) and automatically assisted by Polys (`BuilderAI`) with `directPlaced == 0`.
- **`mindustry.ai.RtsAI`** (`https://raw.githubusercontent.com/Anuken/Mindustry/master/core/src/mindustry/ai/RtsAI.java`):
  - Mindustry's native squad-based RTS attacker: groups idle combat units into squads, waits for critical mass, targets high-value enemy blocks (generators, factories, turrets, core), and retreats/regroups.
- **`mindustry.ai.types.MinerAI`** & **`BuilderAI`** (`Anuken/Mindustry/core/src/mindustry/ai/types/`):
  - `Mono` defaults to `UnitCommand.mineCommand` (`MinerAI`), automatically mining whichever of Copper/Lead is lowest in the Core.
  - `Poly` defaults to `UnitCommand.rebuildCommand` (`BuilderAI`), automatically rebuilding destroyed blocks in `team.data().plans` and assisting Alpha's active `BuildPlan` queue!

### 2.2 Open-Source Community Repositories & Guides
- **Foo's Client** (`https://github.com/mindustry-antigrief/mindustry-client`, branch `v8`): Reference implementation for client-side `BuildPath`, `MinePath`, `RepairPath`, and `AutoTransfer` (automatic core-to-turret/factory item transfer).
- **assistBots** (`https://github.com/Ilya246/assistBots`): Multi-role bot switching dynamically between mining, building (Poly-style), and combat defense.
- **AutoMiners** (`https://github.com/kidjinbruh-del/AutoMiners`): Deficit-driven dynamic mining assignment for Mono/Poly drones on Mindustry v8.
- **heschy/MindustrySchematics** (`https://codeberg.org/heschy/MindustrySchematics`): Curated Mindustry v8 Serpulo factory and power schematics (`.msch`).
- **Lambda14/mindustry_ai** (`https://github.com/Lambda14/mindustry_ai`) & **BEK-Group/MindustryX** (`https://github.com/BEK-Group/MindustryX`): State-observation and action-bridge architectures for Mindustry AI.
- **Serpulo v8 Strategy & Conveyor Mechanics**:
  - Manu Games v8 Serpulo Build Order (`https://blog.manugames.com/mindustry-v8-a-factory-game-fan-s-guide-to-your-first-hours-on-serpulo/`)
  - Mindustry v8 Serpulo Schematic Tutorial Part 1: Conveyors, Routers, Junctions, Bridges (`https://www.youtube.com/watch?v=77Alnpv0xRQ`)
  - Mindustry Wiki / Miraheze (`https://mindustry.miraheze.org/wiki/Conveyor`, `Bridge_Conveyor`, `Unit_and_Payload_Blocks`).

---

## 3. Exact Serpulo v8 (Build 160.8) Production & Throughput Math

All values below were extracted directly from `Anuken/Mindustry` `Blocks.java` and `UnitTypes.java`:

### 3.1 Drills
Formula per ore tile covered: `rate_per_tile = 60 / (drillTime + 50 * item.hardness)` items/s. A 2×2 drill covers up to 4 tiles.

| Drill | Size | Cost | `drillTime` | Tier | 4× Copper (h=1) | 4× Lead (h=1) | 4× Sand (h=0) | 4× Coal (h=2) | 4× Titanium (h=3) |
|---|---|---|---|---|---|---|---|---|---|
| **Mechanical Drill** | 2×2 | 12 Cu | 600 | 2 | **0.369 /s** | **0.369 /s** | **0.400 /s** | **0.343 /s** | — |
| **Pneumatic Drill** | 2×2 | 18 Cu, 10 Gr | 400 | 3 | **0.533 /s** | **0.533 /s** | **0.600 /s** | **0.480 /s** | **0.436 /s** |
| **Laser Drill** | 3×3 (9 tiles) | 35 Cu, 30 Gr, 30 Si, 20 Ti + 66 pow/s | 280 | 4 | **1.636 /s** | **1.636 /s** | **1.929 /s** | **1.421 /s** | **1.256 /s** |

### 3.2 Transport Capacity (v8 Build 160.8)
| Block | Cost | Throughput | Key Rule |
|---|---|---|---|
| **Conveyor** | 1 Cu | **5.0 items/s** (`displayedSpeed = 5f`) | Holds up to **13 Mechanical Drills** (or 9 Pneumatic) of Copper on ONE trunk belt! |
| **Titanium Conveyor** | 1 Cu, 1 Pb, 1 Ti | **10.0 items/s** (`displayedSpeed = 10f`) | Holds up to **27 Mechanical** or **18 Pneumatic** drills on ONE belt. |
| **Bridge Conveyor** | 6 Cu, 6 Pb | **11.0 items/s**, range **4 tiles** (jumps 3 tiles) | Essential for crossing obstacles, water, and perpendicular belts without deadlocks. |
| **Junction** | 3 Cu | Straight-through only | Crosses two perpendicular belts of *different* items cleanly. Never turn on a Junction. |
| **Router** | 3 Cu | Splits evenly to all 3 outputs | **NEVER chain two Routers adjacent** (causes backflow pass-back & halves throughput). Never touch a different-item belt. |
| **Overflow / Underflow Gate** | 4 Cu, 2 Pb | Instant pass-through (zero delay) | Ideal for feeding side-by-side turrets or factories along a bus without router-chain slowdown. |
| **Unloader** | 25 Ti, 30 Si | **11.0 items/s** (`60/11` ticks/item) | Pulls any configured item directly from the Core into adjacent factories/reconstructors! |

### 3.3 Crafters & Power
| Block | Size | Cost | Inputs/s | Output/s | Power | Exact Drill Ratio (Mechanical, 4-tile) |
|---|---|---|---|---|---|---|
| **Graphite Press** | 2×2 | 75 Cu, 30 Pb | 1.33 Coal/s | **0.667 Gr/s** | 0 | 4× Coal drills → 1 Press |
| **Silicon Smelter** | 2×2 | 30 Cu, 25 Pb | 1.50 Coal/s + 3.00 Sand/s | **1.50 Si/s** | -30 /s | ~4.4 Coal drills + 7.5 Sand drills → 1 Smelter |
| **Kiln (Metaglass)** | 2×2 | 60 Cu, 30 Pb, 30 Gr | 2.00 Pb/s + 2.00 Sand/s | **2.00 Mg/s** | -36 /s | 6 Pb + 5 Sand drills → 1 Kiln |
| **Combustion Gen** | 1×1 | 25 Cu, 15 Pb | ~0.50 Coal/s | — | **+60 /s** | 1.5 Coal drills → 1 Gen (powers 2 Smelters) |
| **Steam Generator** | 2×2 | 35 Cu, 40 Pb, 25 Gr, 30 Si | ~0.67 Coal/s + 6.0 Water/s | — | **+330 /s** | 1 Mechanical Pump (7 water/s) + 2 Coal drills → 1 Steam Gen |
| **Mender** | 1×1 | 25 Cu, 30 Pb | (optional Si boost) | Heals 5-tile radius | -18 /s | Always put 1–2 behind every chokepoint wall |

### 3.4 Key Serpulo Units (Support & Combat)
| Unit | Factory / Tier | HP / Armor | Speed | Role & Native AI |
|---|---|---|---|---|
| **Alpha** | Core: Shard | 150 / 0 | 3.0 | `mineSpeed 6.5`, `buildSpeed 0.5`. Primary architect & early miner. |
| **Mono** | Air Factory (T1) | 100 / 0 | 1.5 | `UnitCommand.mineCommand` (`MinerAI`, `mineSpeed 2.5`). **Build 4–6 early** to automate Copper/Lead income forever! |
| **Poly** | Additive Reconstructor (T2 from Mono) | 400 / 0 | 2.6 | `UnitCommand.rebuildCommand` (`BuilderAI`, `buildSpeed 0.4`, `RepairFieldAbility`). **Build 3–4**: auto-rebuilds destroyed walls/turrets and assists Alpha's build queue! |
| **Flare** | Air Factory (T1) | 70 / 0 | 2.7 | Fast raider; targets generators/core. Strong in swarms of 10–16 against weak AA. |
| **Horizon** | Additive Reconstructor (T2 from Flare) | 340 / 3 | 1.65 | Ground bomber; melts enemy ground defenses & cores when grouped (6–10). |
| **Dagger / Mace** | Ground Factory / T2 | 150 / 550 (arm 4) | 0.5 | Mace flamethrower (`74 dmg`) crushes enemy walls & turrets on ground-path attack maps. |
| **Nova / Pulsar** | Ground Factory / T2 | 200 / 320 (arm 4) | 0.55–0.7 | Flying-boostable support/assault; Pulsar has `ShieldRegenFieldAbility` + `buildSpeed 0.5`. |

---

## 4. Architecture of Bot v3 (4 Specialized Modules)

Replace the monolithic blocking `ColonyBotBrain` with 4 decoupled, data-driven modules running under a **non-blocking utility scheduler**:

```
ColonyTerrainAnalyzer  ──▶  MapModel (ore clusters, enemy ground/air corridors, chokepoints, water tiles)
         │
         ├──▶ ColonyDrillPacker + ColonyBeltRouter (packed drill grids + multi-source A* w/ trunk merging & bridges)
         ├──▶ ColonySchematicStamper (proven tile-perfect factory, power, unit & defense stamps via BuildPlan)
         └──▶ ColonyCommander (non-blocking economy/defense/Mono-Poly/squad-assault brain)
```

---

### Module A: Terrain, Ore-Cluster & Chokepoint Analyzer (`ColonyTerrainAnalyzer.java`)

Run once at map load (and incrementally refreshed every 30s or when a core/wall changes):

1. **Exact Enemy Ground Corridors (using Mindustry's native `Pathfinder`)**:
   - Query `Flowfield field = Vars.pathfinder.getField(Vars.state.rules.waveTeam, Pathfinder.costGround, Pathfinder.fieldCore);`.
   - Wait until `field.hasCompleteWeights()`.
   - For each ground spawn `Tile spawn` in `Vars.spawner.getSpawns()`:
     - Perform steepest-descent walk on `field.completeWeights` (4-connected `Geometry.d4`, breaking ties by Euclidean distance to Core) until reaching a `CoreBuild` of our team.
     - Record ordered path `Seq<Tile> corridor`.
     - Add every tile in `corridor` plus its 2-tile radius to `IntSet enemyGroundPath` (never place factories/drills inside this set!).
2. **Exact Natural Chokepoint Detection**:
   - For each tile `p[i]` along `corridor` (filtering out the first 15 tiles near enemy spawn and the last 8 tiles touching our Core):
     - Compute local path tangent `(tx, ty) = normalize(p[i+3] - p[i-3])` and perpendicular `(nx, ny) = (-ty, tx)`.
     - Cast two rays from `p[i]` along `+(nx, ny)` and `-(nx, ny)` up to 18 tiles until hitting an impassable tile (`tile.solid() || tile.floor().isDeep()`).
     - `corridorWidth[i] = leftDist + rightDist + 1`.
     - Score candidate chokepoints:
       ```
       score(i) = -10.0 * corridorWidth[i]
                  - 0.4 * distToCore(p[i])
                  + 3.0 * nearbyCopperOrLeadBonus(p[i], 14)   // easy ammo feed!
                  - 50.0 * (if distToSpawn < 22)
       ```
     - The argmax `p[best]` + its perpendicular wall span `[leftEnd .. rightEnd]` is the **exact optimal defense line**!
     - If multiple spawns converge onto one shared trunk tile before the Core, **heavily bonus (+40)** shared-corridor tiles so ONE fortified killbox stops ALL spawns!
3. **Air Corridor Detection**:
   - Air enemies fly straight from each spawn to our Core (or nearest generator/factory). Mark the straight-line segment `spawn → core` at distance 10–18 tiles from Core as the **Scatter AA anchor zone**.
4. **Ore-Patch Clustering (BFS Connected Components)**:
   - For each key item (`copper, lead, coal, sand, titanium, scrap`):
     - Flood-fill connected tiles where `tile.drop() == item && !tile.solid()`.
     - Store `OrePatch { Item item; Seq<Tile> tiles; int cx, cy; int distToCore; boolean safeFromEnemyPath; }`.
     - Sort patches by `(safeFromEnemyPath ? 0 : 1000) + distToCore - 0.5 * tiles.size`.
5. **Water Edge Detection** (for Steam Generators):
   - Find walkable tiles directly adjacent to `tile.floor().liquidDrop == Liquids.water` within 60 tiles of Core and near a Coal patch.

---

### Module B: Optimal Drill Packer & Multi-Source Conveyor/Bridge Router

#### B.1 Packed Drill Grids (`ColonyDrillPacker.java`)
Fix v2's worst flaw: **allow drills of the same ore to touch each other**, leaving clean 1-tile output corridors so a single trunk belt collects all drills on a patch!

- **Algorithm on an `OrePatch`**:
  1. Compute all valid 2×2 (or 3×3 for Laser) origins `(x, y)` on the patch where:
     - `Build.validPlaceIgnoreUnits(drill, team, x, y, 0, true, true)`
     - `incorrectOreTiles == 0` (zero mixed-ore contamination!)
     - `targetOreTiles >= 2` (prefer 4, then 3, then 2)
     - Not inside `enemyGroundPath` or `coreClearance`.
  2. **2-Row Comb Packing**:
     - Test 4 grid parities `(px ∈ {0,1}, py ∈ {0,1})` and 2 orientations (horizontal rows of 2×2 drills separated by 1-tile belt lanes: `y % 3 == py`; or vertical columns `x % 3 == px`).
     - In each candidate packing, every 2×2 drill touches a 1-tile belt lane on its top or bottom (left or right) edge!
     - Pick the packing that maximizes `sum(targetOreTiles)` across the patch.
     - Connect all drills in a lane onto **one shared trunk conveyor** pointing toward the exit tile closest to the destination (Core or factory).
  3. **Throughput Cap**:
     - Track `estimatedRate` on each trunk belt. Stop merging onto a basic Conveyor when `estimatedRate >= 4.5 items/s` (12 Mechanical Drills) or Titanium Conveyor at `9.2 items/s`; start a second parallel trunk if more throughput is needed.

#### B.2 Multi-Source A* Conveyor + Junction + Bridge Router (`ColonyBeltRouter.java`)
Upgrade `ColonyMason`'s belt routing to a true **3D-state A*** `(x, y, dir)` supporting **trunk merging**, **Junctions**, and **Bridge Conveyors**:

- **Grid state**: `short[] laneItem` (item ID occupying tile, or `-1`), `byte[] laneDir` (0..3).
- **Allowed transitions from `(x, y, dir)` to neighbor `(nx, ny)` in direction `nd`**:
  1. **Empty walkable tile**: cost `1.0` (+ `0.2` turn penalty if `nd != dir` so belts stay crisp and straight!). Places `Conveyor` (or `TitaniumConveyor` once Titanium is abundant).
  2. **Merge onto existing belt of SAME item**: cost `0.15` (if destination belt's `estimatedRate + addedRate <= beltCap` and doesn't create a cycle!). **Effect**: 5 drills automatically merge cleanly into 1 trunk highway instead of 5 parallel spaghetti lines!
  3. **Cross perpendicular belt of DIFFERENT item via `Junction`**:
     - Allowed ONLY if `nd == dir` (straight through), `existingBlock == Conveyor`, `existingDir` is perpendicular to `nd`, and the tile after `(nx + dx, ny + dy)` is free or same-item belt.
     - Cost `4.0`. Replaces that single tile with `Blocks.junction` (via `BuildPlan`).
  4. **Jump 1 to 3 blocked tiles via `Bridge Conveyor`**:
     - From `(x, y)` (must be empty), scan `k = 2, 3, 4` tiles ahead in direction `nd` to `(x + k*dx, y + k*dy)`.
     - If landing tile is empty (and at least one intermediate tile is blocked by rock/wall/water/building/factory), allow a **Bridge Edge** of cost `6.0 + 1.5 * k`.
     - Emits two `BuildPlan`s:
       - Entry bridge at `(x, y)` with config `new Point2(k * dx, k * dy)` (relative offset in Mindustry's `ItemBridge`)
       - Exit bridge at `(x + k*dx, y + k*dy)` with config `null`.
     - **Effect**: Belts effortlessly jump over enemy-path walls, narrow rivers, power nodes, and other factory modules!
- **Strict Contamination & Router Rules**:
  - Never place a `Router` adjacent to another `Router` (use `OverflowGate` / `UnderflowGate` alternating with `Conveyor` or `Junction` for feeding rows of turrets/generators!).
  - Never place a `Router` adjacent to any tile with `laneItem != -1 && laneItem != item.id`.

---

### Module C: Schematic-Based Factory, Power & Unit Builder (`ColonySchematicStamper.java`)

Instead of placing isolated blocks and hoping belts connect, **stamp proven, compact, self-contained `Schematic` modules** via `Vars.schematics.toPlans(rotatedSchem, cx, cy)` → `player.unit().addBuild(plan)`!

#### C.1 Stamping API (100% Legit, Zero Cheats)
```java
// 1. Rotate schematic to align inputs with nearest ore/trunk direction
Schematic rot = Schematics.rotate(template, rotation);
// 2. Validate every Stile with Build.validPlaceIgnoreUnits(...) and !enemyGroundPath.contains(...)
// 3. Convert to real BuildPlans and push to Alpha (Polys automatically help build them!)
Seq<BuildPlan> plans = Vars.schematics.toPlans(rot, cx, cy);
for(BuildPlan p : plans){
    unit.addBuild(p, false);
}
// 4. Register schematic's known input/output port tiles with ColonyBeltRouter!
```

#### C.2 Core Curated Serpulo Schematic Library (6 Essential Stamps)

Every stamp declares explicit **Input Ports `(dx, dy, Item)`**, **Output Ports `(dx, dy, Item)`**, and **PowerNode tile** so `ColonyBeltRouter` connects directly to the port and `ColonyPowerGrid` chains PowerNodes automatically:

1. **`STAMP_GRAPHITE_2X` (4×3, 150 Cu, 60 Pb, 0 Power → 1.33 Graphite/s)**
   - Layout (bottom-to-top):
     - Row 0: `[Belt→] [Underflow] [Belt→] [Belt→]` (Coal input at left, feeds both presses without router-chaining)
     - Rows 1–2: `[GraphitePress 2×2]` + `[GraphitePress 2×2]`
     - Row 3: `[Belt→] [Belt→] [Belt→] [Out→]` (Graphite export)
2. **`STAMP_SILICON_2X` (6×4, 70 Cu, 60 Pb, -60 Power → 3.0 Silicon/s)**
   - 2× `SiliconSmelter` (2×2) side-by-side with a central `PowerNode` + dual-input bus using `BridgeConveyor` + `Junction` + `UnderflowGate` so Coal enters from one side and Sand from the other with **zero belt collision**, and both smelters output Silicon onto a shared top exit belt.
3. **`STAMP_COAL_POWER_4X` (4×3, 110 Cu, 70 Pb → +240 Power/s)**
   - 4× `CombustionGenerator` (1×1) flanking a central Coal bus (`Conveyor` + `OverflowGate` + `Conveyor`) with a `PowerNode` at the corner. Scales cleanly by stamping a second copy!
4. **`STAMP_STEAM_POWER_2X` (5×4, water-edge → +660 Power/s)**
   - 2× `MechanicalPump` on water tiles feeding directly into 2× `SteamGenerator` (2×2) + rear Coal feed + `PowerNode`. Completely solves mid-game power for Arcs, Lancers, Menders, and Unit Factories.
5. **`STAMP_AIR_POLY_FACTORY` (7×5, Mono → Poly OR Flare → Horizon)**
   - `AirFactory` (3×3, facing right) directly abutting `AdditiveReconstructor` (3×3, facing right) so T1 units walk straight into the Reconstructor with **zero payload conveyor needed**!
   - Built-in `PowerNode` + dedicated input ports for Silicon, Lead, Graphite (or `Unloader` directly touching Core when built adjacent to Core!).
   - **Dynamic recipe switching** via `factory.configure(planIndex)`:
     - First produce **4–6 Monos** (bypassing or pausing Reconstructor, or upgrading 3–4 into **Polys**!)
     - Once `monos >= 4 && polys >= 3`, switch `AirFactory` to **Flare** (and feed Reconstructor for **Horizon** on attack maps!).
6. **`STAMP_CHOKEPOINT_BUNKER` (6×4, rotated to face enemy corridor)**
   - Front row: 6× `CopperWall` (upgraded to `CopperWallLarge` / `TitaniumWallLarge` when available).
   - Middle row: `[Duo] [Arc] [Duo] [Arc] [Duo] [Hail]` (mix of ammo + pure-power turrets so even if ammo dips, Arcs still shred ground swarms!).
   - Rear row: Ammo bus (`UnderflowGate` + `Conveyor` feeding Duos/Hails) + `Mender` (1×1, heals the entire bunker!) + `PowerNode`.
   - Separate `STAMP_AA_CLUSTER` (3×3): 2× `Scatter` + `Router` + Lead feed placed on the air corridor.

#### C.3 Leveraging Mindustry's 211 Built-In `baseparts/*.msch`
For optional mid/late-game expansion (Titanium, Thorium, Metaglass, advanced turrets), `ColonySchematicStamper` can also query `Vars.bases.forResource(item)`, filter for `part.schematic.requirements()` affordable from Core stock and unlocked in `state.rules.bannedBlocks`, and stamp them with the exact `BaseBuilderAI.tryPlace` validation — reusing Mindustry's own battle-tested layouts instead of hand-coding every late-game chain!

---

### Module D: Non-Blocking Strategic Commander (`ColonyCommander.java`)

Replace v2's blocking `if (...) return;` sequence with a **priority-scored, non-blocking tick loop** (evaluated every 15 ticks / 0.25s) where economy, defense, power, and military each have independent budgets and never starve each other:

#### D.1 Adaptive Serpulo Build Order (Works on Survival & Attack Maps)
1. **Stage 0 — First 90s (Immediate Bootstrap)**:
   - Alpha mines nearest Copper/Lead while queuing **4–6 packed Mechanical Drills on nearest Copper patch** + 1 trunk belt to Core.
   - Immediately follow with **3–4 packed Lead Drills** + 1 trunk belt to Core.
2. **Stage 1 — Pre-Wave 1 Chokepoint Lock (90s–2m30s)**:
   - As soon as `copper >= 120` OR `waveTime < 45s`, stamp `STAMP_CHOKEPOINT_BUNKER` at the analyzer's #1 chokepoint and route Copper ammo to it (either from a nearby mini-patch or tapped via `UnderflowGate` off the Copper trunk!).
   - Place 1–2 `Scatter` turrets on the air corridor before Wave 4 (when Flares typically begin).
3. **Stage 2 — Power, Graphite & Silicon (2m30s–5m00s)**:
   - Pack 4–6 drills on nearest safe Coal patch + 6–8 drills on nearest Sand patch.
   - Stamp `STAMP_COAL_POWER_4X` (+240 pow/s), `STAMP_GRAPHITE_2X`, and `STAMP_SILICON_2X` (3.0 Si/s).
   - Auto-monitor `PowerGraph.getPowerBalance()`: whenever net balance `< +30/s`, automatically stamp another Power module (preferring `STAMP_STEAM_POWER_2X` if water is available and Metaglass/Graphite are online).
4. **Stage 3 — The Mono/Poly Force Multiplier (5m00s–7m00s)**:
   - Stamp `STAMP_AIR_POLY_FACTORY` (near Core if possible for short Silicon/Lead routing).
   - Produce **4 Monos** → they immediately auto-mine Copper & Lead into the Core (`+10 items/s` free income with zero conveyors!).
   - Upgrade **3 Polys** via `AdditiveReconstructor` → they immediately auto-rebuild any damaged/destroyed wall or turret AND triple Alpha's build speed!
5. **Stage 4 — Defense Scaling & Tech Upgrade (Continuous)**:
   - If Titanium ore exists and Graphite is online: place Pneumatic Drills on Titanium → unlock `TitaniumConveyor`, `TitaniumWall`, `Lancer`, `Unloader`.
   - Before every wave, check chokepoint turret count vs wave threat (`state.wave`): scale from 1 bunker → 2 bunkers + `Hail` artillery + `Arc`/`Lancer` + `Mender`s + `Scatter` AA.
6. **Stage 5 — Squad-Based Assault Commander (Attack Maps)**:
   - Detect enemy cores (`Vars.state.teams.active` where `team != playerTeam && team.hasCore()`).
   - Switch `AirFactory` to **Flare** (or **Horizon** via Reconstructor) and optionally stamp a `GroundFactory` (**Dagger** → **Mace**/**Nova**).
   - **Critical-Mass Staging (inspired by `RtsAI`)**:
     - Do NOT send units 1-by-1! Rally newly built combat units at a safe staging point 15 tiles behind our chokepoint using `CommandAI.commandPosition(rallyPos)`.
     - Once squad size reaches threshold (**8 Flares** or **5 Horizons** or **6 Maces**), launch a coordinated strike:
       - Target priority: (1) Enemy AA/turrets blocking approach (for ground) or flanking around AA straight to **Enemy Power Generators** / **Enemy Core** (for air!).
       - Issue `unit.command().commandTarget(target)` to the entire squad simultaneously.
       - If squad survives, immediately push next enemy core; if wiped, raise next wave's squad threshold by +4 units (adaptive escalation!).

---

## 5. Benchmark Suite — 12 Real Challenges Built Into `server-160.8.jar`

All 12 maps below are verified inside `/workspace/mindustry/test/server-160.8.jar` (`maps/serpulo/` and `maps/default/`) and test distinct strategic skills:

| # | Map File in `server-160.8.jar` | Type | Core Skill Tested | Pass Criterion |
|---|---|---|---|---|
| 1 | `maps/serpulo/groundZero.msav` | Survival | Early copper/lead packing, chokepoint Duos, 5+ waves | Survive wave 5+, Core 100% HP, `directPlaced == 0` |
| 2 | `maps/serpulo/frozenForest.msav` | Survival | Coal/power bootstrap, Arc/Mender defense on narrow snow paths | Survive wave 8+, positive power & Silicon |
| 3 | `maps/serpulo/biomassFacility.msav` | Attack (Small) | First enemy-core destruction, Flare/Dagger squad raid | Enemy Core destroyed, own Core alive |
| 4 | `maps/serpulo/craters` / `stainedMountains.msav` | Survival | Multi-tier defense (Hails, Scatters, Titanium), long belt routing | Survive wave 10+, Titanium mined |
| 5 | `maps/serpulo/ruinousShores.msav` | Survival (Multi-spawn) | **2 separate enemy spawns** + water/Steam power + Scatter AA | Hold both chokepoints through wave 8+ |
| 6 | `maps/serpulo/fungalPass.msav` | Attack (Medium) | Fortified enemy base with turrets; requires Horizon/Mace squad + staging | Destroy enemy Core(s) |
| 7 | `maps/serpulo/windsweptIslands.msav` | Survival (Water/Air) | Bridges over water gaps, strong Scatter AA defense | Survive wave 8+ with zero Core damage |
| 8 | `maps/serpulo/extractionOutpost.msav` | Attack (Medium) | Multi-core enemy outpost; tests squad escalation & Poly rebuild | Destroy all enemy Cores |
| 9 | `maps/serpulo/saltFlats.msav` | Attack (Open) | Wide-open terrain (tests chokepoint fallback to perimeter defense) | Destroy enemy Cores |
| 10 | `maps/default/maze.msav` | Survival (Chokepoint) | Extreme labyrinth pathfinding — proves `Pathfinder` flowfield chokepoint | Hold single bottleneck through wave 10+ |
| 11 | `maps/default/fortress.msav` | Attack/Survival | Heavy enemy layout, multi-lane logistics with Junctions & Bridges | Survive 10+ waves or capture |
| 12 | `maps/default/wasteland.msav` | Survival (Sparse Ore) | Sparse/distant ore patches — tests Mono miners & long Bridge trunks | Survive wave 8+ with positive economy |

### Verification Protocol (Headless + Graphical)
1. **Fast Headless CI**: Run all 12 maps in `AutonomousBotTest` with `server-160.8.jar`, recording JSON metrics (`ok`, `wavesSurvived`, `enemyCoreDestroyed`, `directPlaced == 0`, `copperPerMin`, `siliconPerMin`, `monos`, `polys`, `chokepointFound`, `mixedBelts == 0`).
2. **Visual Graphical Audit**: Capture real graphical client screenshots (`start`, `early`, `mid`, `late`) on at least 3 distinct maps (`groundZero`, `biomassFacility`, `ruinousShores`) to visually confirm packed drills, clean bridged trunk belts, chokepoint killboxes, and Mono/Poly swarms.

---

## 6. Recommended Implementation Order (v3 Milestones)

1. **v3.1 — Terrain & Chokepoint Analyzer + Packed Drills**: Implement `ColonyTerrainAnalyzer` (`Pathfinder.completeWeights` + ore BFS) and `ColonyDrillPacker` (remove `touchesPlayerBuilding` ban, 2-row comb packing).
2. **v3.2 — Multi-Source A* Router with Trunk Merging & Bridge Conveyors**: Upgrade `ColonyMason` → `ColonyBeltRouter` with `BridgeConveyor` jumps and `UnderflowGate` bus tapping.
3. **v3.3 — Schematic Stamper + Mono/Poly Economy**: Implement `ColonySchematicStamper` with the 6 curated stamps, Mono auto-mining, and Poly auto-rebuilding.
4. **v3.4 — Non-Blocking Commander + RtsAI-Style Squad Assault + 12-Map Benchmark**: Wire `ColonyCommander` and iterate against the 12-map suite until ≥ 10/12 pass reliably.
