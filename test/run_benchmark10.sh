#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TEST="$ROOT/test"
BUILD="$TEST/build"
OUTDIR="$TEST/results/bench10"
SERVER_JAR="$TEST/server-160.8.jar"
MOD_JAR="${MOD_JAR:-$ROOT/dist/colony-bridge.jar}"
MAX_JOBS="${BENCH_JOBS:-6}"

export PATH="/opt/jdk-17/bin:$PATH"

if [[ ! -f "$SERVER_JAR" ]]; then
  echo "ERROR: Missing $SERVER_JAR" >&2
  exit 1
fi
if [[ ! -f "$MOD_JAR" ]]; then
  echo "ERROR: Missing $MOD_JAR" >&2
  exit 1
fi

mkdir -p "$BUILD" "$OUTDIR"
rm -f "$OUTDIR"/*.json "$OUTDIR"/*.log

echo "[bench10] Compiling Benchmark10Test.java..."
javac -cp "$SERVER_JAR:$MOD_JAR" -d "$BUILD" "$TEST/src/Benchmark10Test.java"

CP="$BUILD:$SERVER_JAR:$MOD_JAR"
mapfile -t LINES < <(java -Xmx256m -cp "$CP" Benchmark10Test --list)
TOTAL="${#LINES[@]}"
echo "[bench10] Running $TOTAL challenges in parallel (max $MAX_JOBS JVMs, -Xmx768m each, uncapped tick speed)..."

START_TS=$(date +%s)
PIDS=()
PORT_BASE=18700
IDX=0

for line in "${LINES[@]}"; do
  CID="${line%%|*}"
  IDX=$((IDX + 1))
  PORT=$((PORT_BASE + IDX))
  rm -rf "/tmp/colony-bench10-$CID"

  while (( $(jobs -rp | wc -l) >= MAX_JOBS )); do
    sleep 0.2
  done

  (
    COLONY_API_PORT="$PORT" java -Xmx768m -cp "$CP" \
      Benchmark10Test "$CID" "$OUTDIR/$CID.json" \
      > "$OUTDIR/$CID.log" 2>&1 || true
    if [[ -f "$OUTDIR/$CID.json" ]]; then
      echo "[bench10] Done ($IDX/$TOTAL): $CID"
    else
      echo "[bench10] CRASHED ($IDX/$TOTAL): $CID (see $OUTDIR/$CID.log)"
    fi
  ) &
  PIDS+=("$!")
done

for pid in "${PIDS[@]}"; do
  wait "$pid" || true
done

END_TS=$(date +%s)
ELAPSED=$((END_TS - START_TS))
echo "[bench10] All $TOTAL challenges finished in ${ELAPSED}s. Generating reports..."

python3 - "$OUTDIR" "$TEST/results/benchmark10.json" "$TEST/results/benchmark10.md" "$ELAPSED" <<'PY'
import json, sys, time
from pathlib import Path

outdir = Path(sys.argv[1])
out_json = Path(sys.argv[2])
out_md = Path(sys.argv[3])
elapsed = int(sys.argv[4])

files = sorted(outdir.glob("*.json"))
results = []
for f in files:
    try:
        results.append(json.loads(f.read_text(encoding="utf-8")))
    except Exception as e:
        results.append({"id": f.stem, "title": f.stem, "pass": False, "failReasons": [f"invalid json: {e}"]})

total = len(results)
passed = sum(1 for r in results if r.get("pass"))
zero_cheat = sum(1 for r in results if r.get("directPlaced", 1) == 0)
avg_drill_eff = sum(r.get("drillEfficiency", 0.0) for r in results) / max(1, total)
avg_conn = sum(r.get("drillsConnectedRatio", 0.0) for r in results) / max(1, total)
avg_tur_fed = sum(r.get("turretsFedRatio", 0.0) for r in results) / max(1, total)
tot_dead_ends = sum(r.get("conveyorDeadEnds", 0) for r in results)

summary = {
    "timestamp": time.strftime("%Y-%m-%d %H:%M:%S %Z"),
    "elapsedSeconds": elapsed,
    "total": total,
    "passed": passed,
    "zeroCheatCount": zero_cheat,
    "avgDrillEfficiency": round(avg_drill_eff, 2),
    "avgDrillsConnectedRatio": round(avg_conn, 3),
    "avgTurretsFedRatio": round(avg_tur_fed, 3),
    "totalConveyorDeadEnds": tot_dead_ends,
    "challenges": results,
}
out_json.write_text(json.dumps(summary, indent=2), encoding="utf-8")

lines = [
    "# Mindustry Autonomous Bot — 11-Challenge Benchmark Scorecard",
    "",
    f"- **Score**: **{passed}/{total} passed** (strict `directPlaced == 0`: {zero_cheat}/{total})",
    f"- **Wall time**: {elapsed}s (parallel headless, uncapped ticks)",
    f"- **Avg Drill Efficiency**: {avg_drill_eff:.2f} / 4.00 | **Avg Drills Connected**: {avg_conn*100:.0f}% | **Total Conveyor Dead-Ends**: {tot_dead_ends} | **Avg Turrets Fed**: {avg_tur_fed*100:.0f}%",
    "",
    "| # | Challenge | Pass | DP | DrillEff | DrillsConn | DeadEnds | TurretFed | Cu/Pb/Si (/m) | Units | Outcome / Weaknesses |",
    "|---|---|---:|---:|---:|---:|---:|---:|---|---:|---|",
]

for i, r in enumerate(results, 1):
    cid = r.get("id", "?")
    p = "PASS" if r.get("pass") else "FAIL"
    dp = r.get("directPlaced", -1)
    de = f"{r.get('drillEfficiency', 0.0):.2f}"
    dc = f"{r.get('drillsConnectedRatio', 0.0)*100:.0f}% ({r.get('drillsConnectedCount',0)}/{r.get('drillCount',0)})"
    dead = r.get("conveyorDeadEnds", 0)
    tf = f"{r.get('turretsFedRatio', 0.0)*100:.0f}% ({r.get('turretsFedCount',0)}/{r.get('turretCount',0)})"
    pm = r.get("perMin", {})
    econ = f"{pm.get('copper',0):.0f}/{pm.get('lead',0):.0f}/{pm.get('silicon',0):.0f}"
    units = r.get("unitsCreated", 0)
    if r.get("attackMode"):
        if r.get("enemyCoreDestroyed"):
            outcome = f"WIN @f={r.get('victoryFrame')}"
        else:
            outcome = f"Crux cores left: {r.get('enemyCoresRemaining','?')}"
    else:
        outcome = f"Waves {r.get('wavesSurvived',0)}/{r.get('wavesSpawned',0)}, HP {r.get('coreHp',0)}/{r.get('coreMaxHp',0)}"
    fails = r.get("failReasons", [])
    if fails:
        outcome += " — " + "; ".join(fails)
    lines.append(f"| {i} | `{cid}` | **{p}** | {dp} | {de} | {dc} | {dead} | {tf} | {econ} | {units} | {outcome} |")

md = "\n".join(lines) + "\n"
out_md.write_text(md, encoding="utf-8")
print("")
print(md)
PY
