#!/usr/bin/env bash
# Compile le mod hidden contre le JAR officiel v160.8 (server-release.jar suffit
# pour les classes utilisées). Produit colony-bridge.jar, chargeable comme mod.
# Java 17+ requis (bytecode 160.8).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
MINDUSTRY_JAR="${MINDUSTRY_JAR:-${MINDUSTRY_160:-/tmp/mindustry-160.8/server-release.jar}}"
OUT="$ROOT/build"
JAR_OUT="${1:-$ROOT/colony-bridge.jar}"

if [[ ! -f "$MINDUSTRY_JAR" ]]; then
  echo "JAR Mindustry introuvable : $MINDUSTRY_JAR" >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/tmp"
find "$ROOT/src" -name '*.java' > "$OUT/sources.txt"
javac --release 17 -encoding UTF-8 -cp "$MINDUSTRY_JAR" -d "$OUT/classes" @"$OUT/sources.txt"
cp "$ROOT/mod.hjson" "$OUT/classes/mod.hjson"
# Certains chargeurs cherchent mod.json
cp "$ROOT/mod.hjson" "$OUT/classes/mod.json"
# Scripts mlog embarqués (schéma de campagne construit à l'exécution)
PROJ="$(cd "$ROOT/../.." && pwd)"
mkdir -p "$OUT/classes/mlog"
cp -f "$PROJ/reine-cerveau.mlog" "$PROJ/mineurs-mono.mlog" "$PROJ/essaim-flare.mlog"       "$PROJ/essaim-elude.mlog" "$PROJ/essaim-stell.mlog" "$OUT/classes/mlog/"
jar cf "$JAR_OUT" -C "$OUT/classes" .
DIST="$(cd "$ROOT/../.." && pwd)/dist"
mkdir -p "$DIST"
cp -f "$JAR_OUT" "$DIST/colony-bridge.jar"
echo "mod compilé : $JAR_OUT ($(wc -c < "$JAR_OUT") octets)"
echo "copie dist : $DIST/colony-bridge.jar"
