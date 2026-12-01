#!/usr/bin/env bash
# Installe Mindustry 160.8 (jar officiel) et le mod Colonie IA v0.5.0
# sur un PC Linux, en utilisateur, sans sudo sauf pour installer un JRE 17+
# s'il manque.
#
# Usage :
#   ./scripts/install-linux.sh [--skip-java] [--skip-mindustry]
#
# Variables optionnelles :
#   COLONY_BRIDGE_JAR   chemin vers colony-bridge.jar
#   MINDUSTRY_JAR       jar officiel déjà téléchargé (évite le téléchargement)
#   SKIP_JAVA=1         ne pas installer Java (tests / Java déjà géré ailleurs)
set -euo pipefail

MOD_VERSION="0.5.0"
MINDUSTRY_BUILD="160.8"
MINDUSTRY_URL="https://github.com/Anuken/Mindustry/releases/download/v160.8/Mindustry.jar"
MINDUSTRY_SHA256="6dd6da921d5021a84823456e05b477ee8de8511990d40de850b37dd0905152f2"
MINDUSTRY_SIZE="88583367"
COLONY_SHA256="5b6ab5aae31cbf3494b8f4dc9c29745c772dc7500d4228e9008cda52c0a97214"
COLONY_SIZE="151264"

SHARE="${XDG_DATA_HOME:-$HOME/.local/share}"
INSTALL_DIR="${MINDUSTRY_COLONIE_HOME:-$SHARE/mindustry-colonie}"
MODS_DIR="$SHARE/Mindustry/mods"
SCHEM_DIR="$SHARE/Mindustry/schematics"
BIN_DIR="${MINDUSTRY_COLONIE_BIN:-$HOME/.local/bin}"
DESKTOP_DIR="$SHARE/applications"
DOCS_DIR="$INSTALL_DIR/docs"

SKIP_JAVA="${SKIP_JAVA:-0}"
SKIP_MINDUSTRY=0

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# Le script vit dans scripts/ ; la racine du dépôt ou du paquet est le parent,
# ou le même dossier si on a déployé un paquet plat.
if [[ -d "$SCRIPT_DIR/../dist" || -f "$SCRIPT_DIR/../GUIDE-JOUEUR.md" ]]; then
  BUNDLE_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
else
  BUNDLE_DIR="$SCRIPT_DIR"
fi

usage() {
  cat <<'EOF'
Usage: install-linux.sh [--skip-java] [--skip-mindustry] [--help]

Installe Mindustry 160.8 (jar officiel Anuken) dans
  ~/.local/share/mindustry-colonie/
copie colony-bridge.jar (Colonie IA v0.5.0) dans
  ~/.local/share/Mindustry/mods/
et, s'il existe une installation Steam de Mindustry, aussi dans
  <steam>/steamapps/common/Mindustry/saves/mods/
crée les lanceurs ~/.local/bin/mindustry et ~/.local/bin/colonie-ia,
# et les entrées de menu correspondantes.

Options :
  --skip-java       ne pas installer de JRE, même s'il manque
  --skip-mindustry  ne pas télécharger Mindustry.jar (mod + docs seulement)
  --help            afficher cette aide

Le dépôt vals34/mindustry-colonie-ia est privé : colony-bridge.jar doit
être fourni à côté du script, via COLONY_BRIDGE_JAR, ou depuis dist/.
EOF
}

log() { printf '%s\n' "$*"; }
die() { printf 'Erreur : %s\n' "$*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-java) SKIP_JAVA=1; shift ;;
    --skip-mindustry) SKIP_MINDUSTRY=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "option inconnue : $1 (voir --help)" ;;
  esac
done

have_cmd() { command -v "$1" >/dev/null 2>&1; }

java_major() {
  local line major
  line="$(java -version 2>&1 | head -n 1)" || return 1
  # Formats : "17.0.15", "21.0.1", "1.8.0_402"
  major="$(printf '%s\n' "$line" | sed -n 's/.*version "\([0-9][0-9]*\)\..*/\1/p')"
  if [[ -z "$major" ]]; then
    major="$(printf '%s\n' "$line" | sed -n 's/.*version "\([0-9][0-9]*\)".*/\1/p')"
  fi
  if [[ "$major" == "1" ]]; then
    major="$(printf '%s\n' "$line" | sed -n 's/.*version "1\.\([0-9][0-9]*\).*/\1/p')"
  fi
  [[ -n "$major" ]] || return 1
  printf '%s\n' "$major"
}

have_java_17() {
  have_cmd java || return 1
  local major
  major="$(java_major)" || return 1
  [[ "$major" -ge 17 ]]
}

sudo_cmd() {
  if [[ "$(id -u)" -eq 0 ]]; then
    "$@"
  elif have_cmd sudo; then
    sudo "$@"
  else
    die "sudo est requis pour installer Java. Installe un JRE 17+ puis relance."
  fi
}

install_java() {
  if have_java_17; then
    log "Java $(java_major)+ déjà présent : $(java -version 2>&1 | head -n 1)"
    return 0
  fi
  if have_cmd java; then
    log "Java trouvé, mais version trop ancienne : $(java -version 2>&1 | head -n 1)"
  else
    log "Aucun JRE trouvé."
  fi
  if [[ "$SKIP_JAVA" == "1" ]]; then
    log "Installation de Java ignorée (--skip-java). Il faudra un JRE 17+ pour lancer le jeu."
    return 0
  fi

  if have_cmd apt-get; then
    log "Installation d'un JRE 17+ via apt (sudo)…"
    sudo_cmd apt-get update -y
    if apt-cache show openjdk-21-jre >/dev/null 2>&1; then
      sudo_cmd apt-get install -y openjdk-21-jre
    elif apt-cache show openjdk-17-jre >/dev/null 2>&1; then
      sudo_cmd apt-get install -y openjdk-17-jre
    else
      sudo_cmd apt-get install -y default-jre
    fi
  elif have_cmd dnf; then
    log "Installation d'un JRE 17+ via dnf (sudo)…"
    if sudo_cmd dnf install -y java-21-openjdk; then
      :
    else
      sudo_cmd dnf install -y java-17-openjdk
    fi
  elif have_cmd pacman; then
    log "Installation d'un JRE 17+ via pacman (sudo)…"
    sudo_cmd pacman -Sy --noconfirm jre-openjdk
  elif have_cmd zypper; then
    log "Installation d'un JRE 17+ via zypper (sudo)…"
    sudo_cmd zypper --non-interactive install java-21-openjdk || \
      sudo_cmd zypper --non-interactive install java-17-openjdk
  else
    die "aucun gestionnaire de paquets connu (apt, dnf, pacman, zypper). Installe un JRE 17+ puis relance."
  fi

  hash -r || true
  if ! have_java_17; then
    die "Java 17+ n'est toujours pas disponible après l'installation."
  fi
  log "Java installé : $(java -version 2>&1 | head -n 1)"
}

sha256_of() {
  sha256sum "$1" | awk '{print $1}'
}

file_ok() {
  local path="$1" expect_sha="$2" expect_size="${3:-}"
  [[ -f "$path" ]] || return 1
  if [[ -n "$expect_size" ]]; then
    [[ "$(wc -c < "$path" | tr -d ' ')" == "$expect_size" ]] || return 1
  fi
  [[ "$(sha256_of "$path")" == "$expect_sha" ]]
}

install_file() {
  local src="$1" dest="$2" mode="${3:-}"
  mkdir -p "$(dirname "$dest")"
  if [[ -f "$dest" ]] && cmp -s "$src" "$dest"; then
    if [[ -n "$mode" ]]; then
      chmod "$mode" "$dest"
    fi
    return 0
  fi
  cp -f "$src" "$dest.part"
  if [[ -n "$mode" ]]; then
    chmod "$mode" "$dest.part"
  fi
  mv -f "$dest.part" "$dest"
}

find_colony_jar() {
  local c
  for c in \
    "${COLONY_BRIDGE_JAR:-}" \
    "$BUNDLE_DIR/dist/colony-bridge.jar" \
    "$BUNDLE_DIR/colony-bridge.jar" \
    "$SCRIPT_DIR/colony-bridge.jar" \
    "$INSTALL_DIR/colony-bridge.jar"
  do
    [[ -n "$c" && -f "$c" ]] || continue
    if file_ok "$c" "$COLONY_SHA256" "$COLONY_SIZE"; then
      printf '%s\n' "$c"
      return 0
    fi
    log "Avertissement : $c existe mais le SHA-256 ne correspond pas à v0.5.0, ignoré."
  done
  return 1
}

find_doc() {
  local name="$1" c
  for c in "$BUNDLE_DIR/$name" "$SCRIPT_DIR/$name" "$BUNDLE_DIR/docs/$name"; do
    [[ -f "$c" ]] && { printf '%s\n' "$c"; return 0; }
  done
  return 1
}

download_mindustry() {
  local dest="$INSTALL_DIR/Mindustry.jar"
  mkdir -p "$INSTALL_DIR"
  if [[ -n "${MINDUSTRY_JAR:-}" ]]; then
    [[ -f "$MINDUSTRY_JAR" ]] || die "MINDUSTRY_JAR n'existe pas : $MINDUSTRY_JAR"
    file_ok "$MINDUSTRY_JAR" "$MINDUSTRY_SHA256" "$MINDUSTRY_SIZE" \
      || die "MINDUSTRY_JAR n'est pas le jar officiel 160.8 (SHA-256 attendu $MINDUSTRY_SHA256)."
    install_file "$MINDUSTRY_JAR" "$dest"
    log "Mindustry.jar 160.8 prêt ($dest)"
    return 0
  fi
  if file_ok "$dest" "$MINDUSTRY_SHA256" "$MINDUSTRY_SIZE"; then
    log "Mindustry.jar 160.8 déjà en place."
    return 0
  fi
  have_cmd curl || die "curl est requis pour télécharger Mindustry.jar."
  log "Téléchargement de Mindustry.jar 160.8 (officiel Anuken, ~84 Mo)…"
  curl -fL --retry 3 --retry-delay 2 -o "$dest.part" "$MINDUSTRY_URL" \
    || die "échec du téléchargement de $MINDUSTRY_URL"
  if ! file_ok "$dest.part" "$MINDUSTRY_SHA256" "$MINDUSTRY_SIZE"; then
    rm -f "$dest.part"
    die "le jar téléchargé n'a pas le SHA-256 attendu pour 160.8."
  fi
  mv -f "$dest.part" "$dest"
  log "Mindustry.jar 160.8 installé dans $dest"
}

verify_jar_zip() {
  local jar="$1"
  if have_cmd unzip; then
    unzip -tqq "$jar" >/dev/null || die "$jar n'est pas un jar/zip valide."
  else
    python3 - "$jar" <<'PY' || die "jar invalide"
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
bad = z.testzip()
if bad:
    raise SystemExit(f"zip corrompu: {bad}")
PY
  fi
}

# Chemins Steam Linux habituels, plus les bibliothèques listées dans libraryfolders.vdf.
steam_roots() {
  local c vdf path seen="|"
  for c in \
    "${STEAM_DIR:-}" \
    "$HOME/.steam/steam" \
    "$HOME/.steam/root" \
    "$HOME/.steam/debian-installation" \
    "$HOME/.local/share/Steam" \
    "$HOME/.var/app/com.valvesoftware.Steam/.local/share/Steam" \
    "$HOME/.var/app/com.valvesoftware.Steam/data/Steam"
  do
    [[ -n "$c" && -d "$c" ]] || continue
    case "$seen" in
      *"|$c|"*) continue ;;
    esac
    seen="${seen}${c}|"
    printf '%s\n' "$c"
    for vdf in "$c/steamapps/libraryfolders.vdf" "$c/config/libraryfolders.vdf"; do
      [[ -f "$vdf" ]] || continue
      # Format : "path"   "/somewhere"
      sed -n 's/.*"path"[[:space:]]*"\([^"]*\)".*/\1/p' "$vdf" | while IFS= read -r path; do
        path="${path//\\\\//}"
        [[ -d "$path" ]] || continue
        printf '%s\n' "$path"
      done
    done
  done
}

steam_mindustry_dirs() {
  local root game
  steam_roots | awk 'NF && !seen[$0]++' | while IFS= read -r root; do
    game="$root/steamapps/common/Mindustry"
    if [[ -d "$game" ]]; then
      printf '%s\n' "$game"
    fi
  done
}

install_mod_into() {
  local dest_dir="$1" src="$2"
  mkdir -p "$dest_dir"
  install_file "$src" "$dest_dir/colony-bridge.jar"
}

write_launcher() {
  mkdir -p "$BIN_DIR"
  local jar_q
  jar_q="$(printf '%q' "$INSTALL_DIR/Mindustry.jar")"
  cat > "$BIN_DIR/mindustry.part" <<EOF
#!/usr/bin/env bash
set -euo pipefail
JAR=${jar_q}
if ! command -v java >/dev/null 2>&1; then
  echo "Java 17+ est requis pour lancer Mindustry. Installe un JRE puis relance." >&2
  exit 1
fi
if [[ ! -f "\$JAR" ]]; then
  echo "Mindustry.jar introuvable : \$JAR" >&2
  exit 1
fi
exec java -jar "\$JAR" "\$@"
EOF
  chmod 0755 "$BIN_DIR/mindustry.part"
  mv -f "$BIN_DIR/mindustry.part" "$BIN_DIR/mindustry"
}

write_panel_launcher() {
  mkdir -p "$BIN_DIR"
  local jar_q
  # Le jar du mod vit dans le dossier mods de Mindustry (XDG).
  jar_q="$(printf '%q' "${XDG_DATA_HOME:-$HOME/.local/share}/Mindustry/mods/colony-bridge.jar")"
  cat > "$BIN_DIR/colonie-ia.part" <<EOF
#!/usr/bin/env bash
set -euo pipefail
JAR=${jar_q}
if ! command -v java >/dev/null 2>&1; then
  echo "Java 17+ avec Swing (module java.desktop) est requis pour la fenêtre Colonie IA." >&2
  exit 1
fi
if [[ ! -f "\$JAR" ]]; then
  echo "colony-bridge.jar introuvable : \$JAR" >&2
  echo "Installe d'abord le mod (scripts/install-linux.sh), ou définis COLONY_BRIDGE_JAR." >&2
  exit 1
fi
# --with-game : se ferme toute seule si le jeu n'est plus joignable.
exec java -Xmx64m -cp "\$JAR" colony.panel.ColonyPanel --with-game "\$@"
EOF
  chmod 0755 "$BIN_DIR/colonie-ia.part"
  mv -f "$BIN_DIR/colonie-ia.part" "$BIN_DIR/colonie-ia"
}

write_desktop() {
  mkdir -p "$DESKTOP_DIR"
  local exec_line panel_line
  exec_line="$BIN_DIR/mindustry"
  panel_line="$BIN_DIR/colonie-ia"
  cat > "$DESKTOP_DIR/mindustry-colonie.desktop.part" <<EOF
[Desktop Entry]
Type=Application
Name=Mindustry Colonie IA
Comment=Mindustry 160.8 avec le mod Colonie IA
Exec="${exec_line}"
Terminal=false
Categories=Game;
StartupNotify=true
EOF
  chmod 0644 "$DESKTOP_DIR/mindustry-colonie.desktop.part"
  mv -f "$DESKTOP_DIR/mindustry-colonie.desktop.part" "$DESKTOP_DIR/mindustry-colonie.desktop"
  cat > "$DESKTOP_DIR/colonie-ia.desktop.part" <<EOF
[Desktop Entry]
Type=Application
Name=Colonie IA
Comment=Fenêtre externe du mod Colonie IA (Mindustry)
Exec="${panel_line}"
Terminal=false
Categories=Game;
StartupNotify=false
EOF
  chmod 0644 "$DESKTOP_DIR/colonie-ia.desktop.part"
  mv -f "$DESKTOP_DIR/colonie-ia.desktop.part" "$DESKTOP_DIR/colonie-ia.desktop"
  if have_cmd update-desktop-database; then
    update-desktop-database "$DESKTOP_DIR" >/dev/null 2>&1 || true
  fi
}

install_docs_and_schematics() {
  local guide schema_b64 schema_txt dest_msch
  mkdir -p "$DOCS_DIR" "$SCHEM_DIR"
  if guide="$(find_doc GUIDE-JOUEUR.md)"; then
    install_file "$guide" "$DOCS_DIR/GUIDE-JOUEUR.md"
    install_file "$guide" "$INSTALL_DIR/GUIDE-JOUEUR.md"
  fi
  if schema_txt="$(find_doc schema-colonie-banc.txt)"; then
    install_file "$schema_txt" "$DOCS_DIR/schema-colonie-banc.txt"
  fi
  if schema_b64="$(find_doc schema-colonie-banc.base64)"; then
    install_file "$schema_b64" "$DOCS_DIR/schema-colonie-banc.base64"
    dest_msch="$SCHEM_DIR/colonie-banc.msch"
    python3 - "$schema_b64" "$dest_msch" <<'PY'
import base64, pathlib, sys
src, dest = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
data = base64.b64decode(src.read_text().strip())
if not data.startswith(b"msch"):
    raise SystemExit("schéma : en-tête msch manquant")
dest.parent.mkdir(parents=True, exist_ok=True)
tmp = dest.with_suffix(dest.suffix + ".part")
tmp.write_bytes(data)
tmp.replace(dest)
PY
  fi
}

# --- principal ---
mkdir -p "$INSTALL_DIR" "$MODS_DIR" "$DOCS_DIR"

colony_jar="$(find_colony_jar)" || die "colony-bridge.jar v0.5.0 introuvable (SHA-256 $COLONY_SHA256). Le dépôt est privé : place le jar à côté du script, dans dist/, ou définis COLONY_BRIDGE_JAR."

log "Colonie IA v${MOD_VERSION} — Mindustry ${MINDUSTRY_BUILD}"
install_java

if [[ "$SKIP_MINDUSTRY" != "1" ]]; then
  download_mindustry
  verify_jar_zip "$INSTALL_DIR/Mindustry.jar"
else
  log "Téléchargement de Mindustry.jar ignoré (--skip-mindustry)."
fi

install_mod_into "$MODS_DIR" "$colony_jar"
verify_jar_zip "$MODS_DIR/colony-bridge.jar"
log "Mod installé : $MODS_DIR/colony-bridge.jar"

steam_found=0
while IFS= read -r game; do
  [[ -n "$game" ]] || continue
  steam_found=1
  install_mod_into "$game/saves/mods" "$colony_jar"
  log "Mod aussi copié dans Steam : $game/saves/mods/colony-bridge.jar"
  if [[ -d "$game/mods" ]]; then
    install_mod_into "$game/mods" "$colony_jar"
    log "Copie supplémentaire dans $game/mods/ (dossier déjà présent)."
  fi
  log "Attention : le jeu Steam doit être en build 160.8 (Menu → About). Sinon, lance le jar officiel via la commande mindustry."
done < <(steam_mindustry_dirs)

install_docs_and_schematics

if [[ "$SKIP_MINDUSTRY" != "1" || -f "$INSTALL_DIR/Mindustry.jar" ]]; then
  write_launcher
  write_panel_launcher
  write_desktop
  log "Lanceur : $BIN_DIR/mindustry"
  log "Fenêtre : $BIN_DIR/colonie-ia"
  log "Menu    : $DESKTOP_DIR/mindustry-colonie.desktop"
  log "Menu    : $DESKTOP_DIR/colonie-ia.desktop"
fi

case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *)
    log "Note : $BIN_DIR n'est pas dans ton PATH. Ajoute par exemple :"
    log "  echo 'export PATH=\"\$HOME/.local/bin:\$PATH\"' >> ~/.bashrc && source ~/.bashrc"
    ;;
esac

log ""
log "Installation terminée."
log "Pour jouer : lance « Mindustry Colonie IA » dans le menu, ou : mindustry"
log "Fenêtre du mod : « Colonie IA » dans le menu, ou : colonie-ia"
log "Dans le jeu : Menu → About doit afficher 160.8. La fenêtre s'ouvre avec le jeu ; un marqueur reste en bas à gauche."
if [[ "$steam_found" == "0" ]]; then
  log "Aucune installation Steam de Mindustry n'a été trouvée."
fi
