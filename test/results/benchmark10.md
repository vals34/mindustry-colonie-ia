# Mindustry Autonomous Bot — 11-Challenge Benchmark Scorecard

- **Score**: **4/11 passed** (strict `directPlaced == 0`: 11/11)
- **Wall time**: 25s (parallel headless, uncapped ticks)
- **Avg Drill Efficiency**: 3.85 / 4.00 | **Avg Drills Connected**: 69% | **Total Conveyor Dead-Ends**: 21 | **Avg Turrets Fed**: 100%

| # | Challenge | Pass | DP | DrillEff | DrillsConn | DeadEnds | TurretFed | Cu/Pb/Si (/m) | Units | Outcome / Weaknesses |
|---|---|---:|---:|---:|---:|---:|---:|---|---:|---|
| 1 | `01_ground_zero` | **PASS** | 0 | 4.00 | 100% (9/9) | 0 | 100% (15/15) | 753/81/0 | 0 | Waves 4/4, HP 1100/1100 |
| 2 | `02_frozen_forest` | **FAIL** | 0 | 4.00 | 0% (0/5) | 4 | 100% (8/8) | 0/0/0 | 0 | Waves 3/5, HP 0/0 — core destroyed; enemies still alive (3) |
| 3 | `03_maze_chokepoint` | **FAIL** | 0 | 3.20 | 40% (2/5) | 2 | 100% (8/8) | 0/0/0 | 0 | Waves 0/5, HP 0/0 — core destroyed; enemies still alive (9) |
| 4 | `04_craters_air_threat` | **PASS** | 0 | 4.00 | 90% (9/10) | 3 | 100% (9/9) | 489/81/0 | 0 | Waves 5/5, HP 1100/1100 |
| 5 | `05_labyrinth_heavy_ground` | **FAIL** | 0 | 4.00 | 0% (0/6) | 3 | 100% (8/8) | 0/0/0 | 0 | Waves 2/4, HP 0/0 — core destroyed; did not reach all waves (4/5); enemies still alive (6) |
| 6 | `06_distant_ore_routing` | **PASS** | 0 | 3.89 | 67% (6/9) | 2 | 100% (9/9) | 559/316/0 | 0 | Waves 4/4, HP 779/1100 |
| 7 | `07_silicon_air_rush` | **FAIL** | 0 | 3.92 | 100% (13/13) | 0 | 100% (13/13) | 578/240/0 | 0 | Waves 3/3, HP 1100/1100 — no Air Factory; unitsCreated=0 (<2) |
| 8 | `08_attack_basic` | **FAIL** | 0 | 3.75 | 90% (18/20) | 0 | 100% (4/4) | 1112/673/24 | 3 | Crux cores left: 1 — enemy core(s) alive (1/1) |
| 9 | `09_attack_glacier` | **FAIL** | 0 | 3.81 | 90% (19/21) | 0 | 100% (4/4) | 640/226/0 | 0 | Crux cores left: 1 — enemy core(s) alive (1/1) |
| 10 | `10_attack_fungal_pass` | **FAIL** | 0 | 3.76 | 95% (20/21) | 0 | 100% (4/4) | 949/608/24 | 7 | Crux cores left: 2 — enemy core(s) alive (2/2) |
| 11 | `11_multi_spawn_triad` | **PASS** | 0 | 4.00 | 82% (9/11) | 7 | 100% (11/11) | 657/56/0 | 0 | Waves 5/5, HP 5681/6000 |
