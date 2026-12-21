# Notes d analyse Claude – Bot Mindustry v3 architecture
Source: https://claude.ai/chat/cb350707-ff16-3a73-8e38-d9097617d4a9 (Claude n a pas fini de répondre : limite d usage atteinte)

Claude a répondu : Avant de répondre, je vais vérifier tout ça dans le code source de Mindustry 160.8 et dans votre dépôt, plutôt que de me fier à ma mémoire des API.
Vérification de la prévision des vagues et des unités ennemies


Réflexion pendant 1 min 6 s

Préparation d’une réponse technique sur un bot autonome.

Vérification de la version du jeu et du format de réponse.

Vérification du code source de Mindustry pour les API.

Vérification de l’analyse des cartes et des règles de jeu.

Vérification des règles de spawn des unités du cœur.

Vérification de la mécanique des convoyeurs et des ponts.

Vérification des portes de tri et des tourelles.

Vérification des réglages des portes et des filtres.

Vérification des réglages des unités et de la capacité du cœur.

Vérification des règles de construction près du cœur ennemi.

Vérification des règles de construction près du cœur ennemi.

Vérification de la construction par plans et de la validité des blocs.

Vérification de la prévision des vagues et des unités ennemies.

Avant de répondre, je vais vérifier tout ça dans le code source de Mindustry 160.8 et dans votre dépôt, plutôt que de me fier à ma mémoire des API.

A utilisé Ajouter un dépôt, 3 fichiers lus et 9 autres étapes

Mémoire lue
Mindustry IA
Vérification du code source de Mindustry et du dépôt.
Dépôt ajouté

Requête

Owner: vals34, Repo: mindustry-colonie-ia, Access: read

Réponse
Clone url: https://github.com/vals34/mindustry-colonie-ia
Message: Git tries an address as a path first, so an entry with a colon in its name, such as `https:`, in the shell's folder can be cloned in the repository's place, and no later check shows it. Just before each clone command, later ones included, run `find . -maxdepth 1 -name '*:*'` in the shell, in the folder that the clone will run from (not needed in PowerShell on Windows). If it runs and prints nothing, clone as written. Otherwise leave those entries alone and run that clone command alone as `(cd /; COMMAND)`, retries too, with every directory in it written out as a full path. If that is not allowed or cannot run, clone nothing and tell the user why.
  │ 
  │ Read access to `vals34/mindustry-colonie-ia` is already available: it is a public repository and this session's git proxy serves anonymous git reads (clone/fetch) of public GitHub repositories directly. Nothing was attached to the session. 
  │ 
  │ If /home/claude/vals34/mindustry-colonie-ia already exists: do NOT `rm -rf` it reflexively — a clone may already be live (yours, or a concurrent turn's; repeat calls of this tool land on this same answer). Check `git -C /home/claude/vals34/mindustry-colonie-ia rev-parse HEAD` — if it succeeds, also confirm `git -C /home/claude/vals34/mindustry-colonie-ia config --get remote.origin.url` names this repository (https://github.com/vals34/mindustry-colonie-ia, ignoring letter case) before using it (never trust a directory to be the right repo by its name alone). If rev-parse fails, watch `du -sh /home/claude/vals34/mindustry-colonie-ia/.git` a few times ~15s apart: growing means a clone is live — wait. If `ls -A /home/claude/vals34/mindustry-colonie-ia` lists anything other than `.git`, the directory is NOT a dead half-clone — STOP, do not delete it, and tell the user the path is occupied. Only if rev-parse fails AND `.git` has been the same size for ~60s AND `ls -A /home/claude/vals34/mindustry-colonie-ia` lists nothing but `.git` may you `rm -rf /home/claude/vals34/mindustry-colonie-ia` and re-clone. 
  │ 
  │ Otherwise clone it NOW, inline in this turn: run `GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 https://github.com/vals34/mindustry-colonie-ia /home/claude/vals34/mindustry-colonie-ia` — ONE clone, not in parallel with anything else, with a GENEROUS command timeout (≈10 min, not the default ~2 min: a large repo's shallow pack can take 5–10 minutes through the proxy, and `git index-pack` looks stalled while unpacking but isn't — do NOT interrupt or re-run it). The GIT_LFS_SKIP_SMUDGE prefix is load-bearing: the anonymous lane does not serve Git LFS objects, so on an LFS-using repo an unprefixed clone ABORTS at the smudge filter — prefixed, the clone succeeds and LFS-tracked files arrive as small pointer stubs (tell the user if they need those files' real contents). On HTTP 429 ("too many concurrent transfers for this repository"), that is this session's local concurrency cap — NOT a GitHub rate limit. Sleep 5s (the Retry-After value) and retry exactly once; do NOT retry in a loop and do NOT spawn more workers to try a different way. 
  │ 
  │ Git reads only: you can clone, fetch, and work with the files locally, but this session cannot push to `vals34/mindustry-colonie-ia`, cannot fetch its Git LFS objects, and GitHub API tools (issues, pull requests, the github MCP server) and register_repo_root do not cover unattached repositories. For any of those, call add_repo again with access:"push" to attach it with credentials — that path runs the full repository-access checks and may still refuse, and an attached clone lives at a DIFFERENT path (the owner-less /home/claude/mindustry-colonie-ia), so clone fresh there after attaching rather than reusing this read checkout. (Shallow. Need more history for blame/log/bisect? Prefer a bounded `git -C /home/claude/vals34/mindustry-colonie-ia fetch --depth=1000 origin BRANCH` — some repos' git policy hooks block `--unshallow`/`--deepen`, and most allow a bounded fetch.)
  │ 
  │ The
Sortie tronquée
Dépôt ajouté

Requête

Owner: Anuken, Repo: Mindustry, Access: read

Réponse
Clone url: https://github.com/Anuken/mindustry
Message: Git tries an address as a path first, so an entry with a colon in its name, such as `https:`, in the shell's folder can be cloned in the repository's place, and no later check shows it. Just before each clone command, later ones included, run `find . -maxdepth 1 -name '*:*'` in the shell, in the folder that the clone will run from (not needed in PowerShell on Windows). If it runs and prints nothing, clone as written. Otherwise leave those entries alone and run that clone command alone as `(cd /; COMMAND)`, retries too, with every directory in it written out as a full path. If that is not allowed or cannot run, clone nothing and tell the user why.
  │ 
  │ Read access to `anuken/mindustry` is already available: it is a public repository and this session's git proxy serves anonymous git reads (clone/fetch) of public GitHub repositories directly. Nothing was attached to the session. 
  │ 
  │ If /home/claude/anuken/mindustry already exists: do NOT `rm -rf` it reflexively — a clone may already be live (yours, or a concurrent turn's; repeat calls of this tool land on this same answer). Check `git -C /home/claude/anuken/mindustry rev-parse HEAD` — if it succeeds, also confirm `git -C /home/claude/anuken/mindustry config --get remote.origin.url` names this repository (https://github.com/Anuken/mindustry, ignoring letter case) before using it (never trust a directory to be the right repo by its name alone). If rev-parse fails, watch `du -sh /home/claude/anuken/mindustry/.git` a few times ~15s apart: growing means a clone is live — wait. If `ls -A /home/claude/anuken/mindustry` lists anything other than `.git`, the directory is NOT a dead half-clone — STOP, do not delete it, and tell the user the path is occupied. Only if rev-parse fails AND `.git` has been the same size for ~60s AND `ls -A /home/claude/anuken/mindustry` lists nothing but `.git` may you `rm -rf /home/claude/anuken/mindustry` and re-clone. 
  │ 
  │ Otherwise clone it NOW, inline in this turn: run `GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 https://github.com/Anuken/mindustry /home/claude/anuken/mindustry` — ONE clone, not in parallel with anything else, with a GENEROUS command timeout (≈10 min, not the default ~2 min: a large repo's shallow pack can take 5–10 minutes through the proxy, and `git index-pack` looks stalled while unpacking but isn't — do NOT interrupt or re-run it). The GIT_LFS_SKIP_SMUDGE prefix is load-bearing: the anonymous lane does not serve Git LFS objects, so on an LFS-using repo an unprefixed clone ABORTS at the smudge filter — prefixed, the clone succeeds and LFS-tracked files arrive as small pointer stubs (tell the user if they need those files' real contents). On HTTP 429 ("too many concurrent transfers for this repository"), that is this session's local concurrency cap — NOT a GitHub rate limit. Sleep 5s (the Retry-After value) and retry exactly once; do NOT retry in a loop and do NOT spawn more workers to try a different way. 
  │ 
  │ Git reads only: you can clone, fetch, and work with the files locally, but this session cannot push to `anuken/mindustry`, cannot fetch its Git LFS objects, and GitHub API tools (issues, pull requests, the github MCP server) and register_repo_root do not cover unattached repositories. For any of those, call add_repo again with access:"push" to attach it with credentials — that path runs the full repository-access checks and may still refuse, and an attached clone lives at a DIFFERENT path (the owner-less /home/claude/mindustry), so clone fresh there after attaching rather than reusing this read checkout. (Shallow. Need more history for blame/log/bisect? Prefer a bounded `git -C /home/claude/anuken/mindustry fetch --depth=1000 origin BRANCH` — some repos' git policy hooks block `--unshallow`/`--deepen`, and most allow a bounded fetch.)
  │ 
  │ The proxy serves these anonymous reads even though `anuken/mindustry` does not appear in the system prompt's Repository Scope list — that list names only ATTACHED rep
Sortie tronquée
Mémoire mise à jour
Mindustry IA
Checking the working directory before cloning the repository.
Check the folder before cloning

Requête
find . -maxdepth 1 -name '*:*'; echo "---"; ls -A /home/claude
Réponse
---
.cache
.claude
.config
.gitconfig
.npm
.npm-global
.ssh
Clone the bot repository and list its files

Requête
GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 https://github.com/vals34/mindustry-colonie-ia /home/claude/vals34/mindustry-colonie-ia 2>&1 | tail -5; git -C /home/claude/vals34/mindustry-colonie-ia log --oneline | head; git -C /home/claude/vals34/mindustry-colonie-ia ls-files | head -100; git -C /home/claude/vals34/mindustry-colonie-ia ls-files | wc -l
Réponse
Cloning into '/home/claude/vals34/mindustry-colonie-ia'...
8077e49 Mettre le jar 0.5.1 du correctif Cœur dans dist.
.env.example
.gitignore
GUIDE-JOUEUR.md
README.md
dist/colony-bridge.jar
essaim-elude.mlog
essaim-flare.mlog
essaim-stell.mlog
memoire.txt
mineurs-mono.mlog
reine-cerveau.mlog
schema-colonie-banc.base64
schema-colonie-banc.txt
scripts/install-linux.sh
supervisor/PROTOCOL.md
supervisor/README.md
supervisor/client-mod/build.sh
supervisor/client-mod/mod.hjson
supervisor/client-mod/src/colony/ColonyAssaultAI.java
supervisor/client-mod/src/colony/ColonyAutopilot.java
supervisor/client-mod/src/colony/ColonyAutoplay.java
supervisor/client-mod/src/colony/ColonyBridgeMod.java
supervisor/client-mod/src/colony/ColonyControl.java
supervisor/client-mod/src/colony/ColonyCoreAI.java
supervisor/client-mod/src/colony/ColonyDeploy.java
supervisor/client-mod/src/colony/ColonyHud.java
supervisor/client-mod/src/colony/ColonyLocal.java
supervisor/client-mod/src/colony/ColonyMason.java
supervisor/client-mod/src/colony/ColonyMemory.java
supervisor/client-mod/src/colony/ColonyMinerAI.java
supervisor/client-mod/src/colony/ColonyPanelLauncher.java
supervisor/client-mod/src/colony/ColonyPlanet.java
supervisor/client-mod/src/colony/ColonyQueen.java
supervisor/client-mod/src/colony/ColonySchematic.java
supervisor/client-mod/src/colony/ColonyScoutAI.java
supervisor/client-mod/src/colony/ConfigWriter.java
supervisor/client-mod/src/colony/LocalApi.java
supervisor/client-mod/src/colony/OrderRequest.java
supervisor/client-mod/src/colony/StateSnapshot.java
supervisor/client-mod/src/colony/panel/ColonyPanel.java
supervisor/config_protocol.py
supervisor/fixtures/state-calm.json
supervisor/supervisor.py
supervisor/tests/test_protocol.py
supervisor/tests/test_supervisor_fallback.py
test/README.md
test/autopilot_e2e.py
test/campaign_e2e.py
test/e2e_160.py
test/js/harness.js
test/phase4_e2e.py
test/results/README.md
test/results/autopilot-e2e.json
test/results/campaign-e2e.json
test/results/config-force-defend.json
test/results/config-invalid-defaults.json
test/results/config-seed-force-defend.json
test/results/config-stale-defaults.json
test/results/e2e-160.json
test/results/index-supervisor.json
test/results/phase4-e2e.json
test/run_tests.py
test/src/AutopilotHeadless.java
test/src/HttpIsolation.java
test/variants/config-writer-stub.mlog
test/variants/config-writer.mlog
test/variants/essaim-ffa-essaim-local14-garde20.mlog
test/variants/essaim-ffa-essaim-local20-garde30.mlog
test/variants/essaim-ffa-essaim-local8-garde30.mlog
test/variants/mineurs-retour-100.mlog
test/variants/mineurs-retour-50.mlog
test/variants/mineurs-retour-75.mlog
test/variants/reine-wait-0.mlog
test/variants/reine-wait-0p5.mlog
test/variants/reine-wait-1p0.mlog
75
Clone Mindustry source at tag v160.8

Requête
find . -maxdepth 1 -name '*:*'; GIT_LFS_SKIP_SMUDGE=1 git clone --depth 1 --branch v160.8 https://github.com/Anuken/mindustry /home/claude/anuken/mindustry 2>&1 | tail -8; git -C /home/claude/anuken/mindustry log --oneline | head -3
Réponse
  git switch -c <new-branch-name>

Or undo this operation with:

  git switch -

Turn off this advice by setting config variable advice.detachedHead to false

19a0f40 Fixed #12776
Looking over the repository's layout and main files.
Read the README, sizes and build script

Requête
cd /home/claude/vals34/mindustry-colonie-ia && cat README.md | head -150; echo ----; cat .gitignore; echo ----; wc -l supervisor/client-mod/src/colony/*.java supervisor/client-mod/src/colony/panel/*.java test/src/*.java; cat supervisor/client-mod/mod.hjson supervisor/client-mod/build.sh; git ls-remote --heads origin 2>/dev/null
Réponse
# Colonie autonome Mindustry

Reine et ouvriers en **mlog**, plus un **mod client-only** (build **160.8**)
avec un bouton **Colonie IA**. Tu peux jouer **hors ligne**, en campagne,
sans superviseur et sans plugin serveur.

**Pour jouer tout de suite** : lis [GUIDE-JOUEUR.md](GUIDE-JOUEUR.md)
(installation en 5 étapes sur Mindustry 160.8, itch.io). Sous Linux, tu
peux aussi lancer [scripts/install-linux.sh](scripts/install-linux.sh).

- **Version ciblée** : Mindustry 8 / **build 160.8** (dernière release officielle
  au 22 novembre 2026 : https://github.com/Anuken/Mindustry/releases/tag/v160.8
  et https://anuke.itch.io/mindustry). Le jar du mod, dans ce dépôt, est la version **0.5.1**.
- **Serpulo, solo / campagne** : le bouton active une **IA Java directe**
  (plus efficace que les processeurs en local : un tick par unité, hystérésis,
  pas de plafond à 1000 instructions). Le schéma mlog reste disponible pour
  un serveur distant (`POST /colony/deploy` avec `"mode":"mlog"`).
- **Erekir, solo** : même bouton, **IA Java** (Elude / Stell / Merui, jamais
  les unités-cœur). Les processeurs ne sont pas une option viable en campagne
  (cuivre/plomb absents de l’économie Erekir). Testé sur *The Onset*.
- **Serveur distant** : l’IA Java est coupée (`net.client()`). Seul le mlog
  peut tourner, si `logicUnitControl` le permet (vrai par défaut en v8).
- **Serveurs publics Erekir** : aucun n’a pu être vérifié comme autorisant
  cuivre/plomb/silicium + logique. Voir plus bas.
- Le mod reste `hidden:true`. Superviseur Python / LLM **optionnel**.

## Architecture

```
Partie locale (solo / hôte)          Client sur serveur distant
        │                                      │
        ▼                                      ▼
IA Java (reine, phéromones,          Schéma mlog (reine + ouvriers)
postures à hystérésis)               + cell2 si écrivain posé
        │                                      │
        └────────── bouton Colonie IA ─────────┘
                         │
                  API 127.0.0.1:8742
                  (superviseur Python optionnel)
```

Sans superviseur, ou si `cell2` est absente / périmée / corrompue, la reine
mlog reprend les défauts 500 / 400 / 200 / 60 / 100 %. L’IA Java a les
mêmes postures (expansion, défense, raid) et une hystérésis de 2 s.

## Fichiers

| Chemin | Rôle |
|--------|------|
| `reine-cerveau.mlog` | Reine mlog (351 instructions, Serpulo et Erekir) |
| `mineurs-mono.mlog` | Mineurs Mono (Serpulo) |
| `essaim-flare.mlog` | Essaim Flare (Serpulo) |
| `essaim-elude.mlog` / `essaim-stell.mlog` | Essaims Erekir (jamais evoke/incite/emanate) |
| `GUIDE-JOUEUR.md` | Guide joueur, campagne hors ligne, 160.8 |
| `memoire.txt` | Carte de `cell1` (v2) et `cell2` (v3) |
| `schema-colonie-banc.base64` | Schéma du banc (à coller in-game) |
| `supervisor/PROTOCOL.md` | Protocole `cell2` en détail |
| `supervisor/supervisor.py` | Superviseur |
| `supervisor/client-mod/` | Sources Java du mod (dont IA Java locale) |
| `dist/colony-bridge.jar` | Mod compilé 0.5.1, à mettre dans les mods du *client* |
| `test/e2e_160.py` | Tests bout-en-bout client officiel 160.8 sous Xvfb |

## Installation du mod client (hidden)

1. Le fichier `dist/colony-bridge.jar` contient déjà `hidden: true` et n'ajoute
   aucun contenu. Les serveurs vanilla ne le voient pas dans la liste de mods
   envoyée à la connexion (`ConnectPacket`).
2. Copier ce jar dans le dossier **mods du client** (pas du serveur), par
   exemple `~/.local/share/Mindustry/mods/` (Linux) ou le dossier mods
   Steam / itch de Mindustry.
3. Relancer le **client officiel 160.8**. Un client « custom » est en général
   refusé par un dédié (`allowCustomClients` vaut faux).
4. Une fois en partie, un marqueur **Colonie IA** reste en bas à gauche
   (point vert = actif, jaune = pause, gris = inactif). La fenêtre externe
   Swing s'ouvre avec le jeu ; un clic sur le marqueur rouvre le panneau en
   jeu. L'API locale reste sur `http://127.0.0.1:8
Sortie tronquée
Locate the v2 functions across branches

Requête
grep -rn "touchesPlayerBuilding\|straightToCore\|directPlaced" --include=*.java . | head -30; echo ---; for b in cursor/autopilot-colonie-4f98 ui-fenetre-externe; do git fetch --depth=1 origin $b:refs/remotes/origin/$b 2>&1 | tail -1; echo "== $b"; git log -1 --format='%h %ci %s' origin/$b; git diff --stat HEAD origin/$b | tail -8; done
Réponse
./supervisor/client-mod/src/colony/ColonyAutopilot.java:431:            int before = ColonyMason.directPlaced();
./supervisor/client-mod/src/colony/ColonyAutopilot.java:433:            if(ColonyMason.directPlaced() > before || fed(press, Items.coal)) return;
./supervisor/client-mod/src/colony/ColonyAutopilot.java:437:            int before = ColonyMason.directPlaced();
./supervisor/client-mod/src/colony/ColonyAutopilot.java:439:            if(ColonyMason.directPlaced() > before || fed(smelter, Items.coal)) return;
./supervisor/client-mod/src/colony/ColonyAutopilot.java:443:            int before = ColonyMason.directPlaced();
./supervisor/client-mod/src/colony/ColonyAutopilot.java:445:            if(ColonyMason.directPlaced() > before || fed(smelter, Items.sand)) return;
./supervisor/client-mod/src/colony/ColonyAutopilot.java:533:            int before = ColonyMason.directPlaced();
./supervisor/client-mod/src/colony/ColonyAutopilot.java:535:            return ColonyMason.directPlaced() > before || fed(b, Items.coal);
./supervisor/client-mod/src/colony/ColonyMason.java:40:    private static int directPlaced;
./supervisor/client-mod/src/colony/ColonyMason.java:80:        directPlaced = 0;
./supervisor/client-mod/src/colony/ColonyMason.java:86:    public static int directPlaced(){
./supervisor/client-mod/src/colony/ColonyMason.java:87:        return directPlaced;
./supervisor/client-mod/src/colony/ColonyMason.java:260:                if(touchesPlayerBuilding(drill, x, y)) continue;
./supervisor/client-mod/src/colony/ColonyMason.java:291:    public static boolean straightToCore(Item item, int x, int y){
./supervisor/client-mod/src/colony/ColonyMason.java:613:        sb.append("{\"directPlaced\":").append(directPlaced);
./supervisor/client-mod/src/colony/ColonyMason.java:1144:        directPlaced++;
./supervisor/client-mod/src/colony/ColonyMason.java:1167:        directPlaced++;
./supervisor/client-mod/src/colony/ColonyMason.java:1244:    private static boolean touchesPlayerBuilding(Block block, int x, int y){
---
 * [new branch]      cursor/autopilot-colonie-4f98 -> origin/cursor/autopilot-colonie-4f98
== cursor/autopilot-colonie-4f98
8f69bd7 2026-11-29 12:53:41 +0000 Ajouter la gestion hors ligne de la colonie et le prêt d'Alpha au lancement.
 .../client-mod/src/colony/ColonyBridgeMod.java     |   6 -
 supervisor/client-mod/src/colony/ColonyHud.java    | 329 +++--------
 .../client-mod/src/colony/ColonyPanelLauncher.java | 125 -----
 supervisor/client-mod/src/colony/LocalApi.java     |  41 --
 .../client-mod/src/colony/panel/ColonyPanel.java   | 600 ---------------------
 test/autopilot_e2e.py                              |  20 +-
 test/src/AutopilotHeadless.java                    | 100 +---
 13 files changed, 109 insertions(+), 1286 deletions(-)
 * [new branch]      ui-fenetre-externe -> origin/ui-fenetre-externe
== ui-fenetre-externe
b43133d 2026-12-01 22:51:29 +0300 Ajouter une fenêtre externe Colonie IA et corriger la mise en page.
 README.md                                          |   4 +-
 dist/colony-bridge.jar                             | Bin 151765 -> 151264 bytes
 scripts/install-linux.sh                           |  14 +--
 supervisor/client-mod/mod.hjson                    |   2 +-
 .../client-mod/src/colony/ColonyAutopilot.java     |  72 ++-------------
 test/autopilot_e2e.py                              |  20 +----
 test/src/AutopilotHeadless.java                    | 100 +--------------------
 8 files changed, 27 insertions(+), 191 deletions(-)
Reading the test harness and the remaining colony classes


Reading the main source files of the colony code.

Reading the test harness and the remaining colony classes.

Lu
ColonyMason.java
2 parties

À partir de la ligne 1

À partir de la ligne 640

Lu
ColonyAutopilot.java
Lu
AutopilotHeadless.java
Checking whether the test harness's own settings can be trusted


Reviewing the headless test map and its synthetic setup.

Checking how the time-step boost changes conveyor motion.

Checking how fast drills and turrets fire under the boost.

Checking whether the test harness’s own settings can be trusted.

Lu
ColonyAutopilot.java
Search for direct world or resource manipulation

Requête
cd /home/claude/vals34/mindustry-colonie-ia/supervisor/client-mod/src/colony && grep -n "setBlock\|items\.remove\|items\.add\|\.spawn(\|removeNet\|deconstructFinish\|constructFinish\|kill()\|\.remove()\|health *=\|core\.items\|team\.rules\|state\.rules\.\w* *=\|type\.\w* *=\|spawnedByCore *=" *.java | grep -v "^ColonyMason.java:1[12]"␣
Réponse
ColonyAutopilot.java:206:            int have = core == null || core.items == null ? 0 : core.items.get(item);
ColonyAutopilot.java:227:        if(core == null || core.items == null || !based) return 0f;
ColonyAutopilot.java:229:        int gained = core.items.get(item) - base[item.id] + spent[item.id];
ColonyAutopilot.java:498:                        b.tile.setBlock(b.block, b.team, d);
ColonyAutopilot.java:511:            building.items.remove(flooded, Math.max(1, building.items.get(flooded) / 2));
ColonyAutopilot.java:1139:        if(core == null || core.items == null) return false;
ColonyAutopilot.java:1173:            if(core.items.get(req.item) - reserve < left) return false;
ColonyAutopilot.java:1187:                core.items.remove(req.item, left);
ColonyAutopilot.java:1282:        u.spawnedByCore = false;
ColonyAutopilot.java:1306:            u.spawnedByCore = lentCoreSpawned;
ColonyAutopilot.java:1646:        if(core == null || core.items == null || Vars.content == null) return;
ColonyAutopilot.java:1649:                base[item.id] = core.items.get(item);
ColonyAutopilot.java:1757:        int n = core == null || core.items == null || item == null ? 0 : core.items.get(item);
ColonyControl.java:193:        if(u.type.mineTier <= 0 && (u.type.weapons == null || u.type.weapons.size == 0) && !u.type.flying){
ColonyControl.java:290:                Unit u = type.spawn(team, ux, uy);
ColonyCoreAI.java:61:                    targetItem = unit.type.mineItems == null ? null : unit.type.mineItems.min(
ColonyCoreAI.java:63:                        i -> core.items == null ? 0 : core.items.get(i)
ColonyDeploy.java:150:            if(core != null && core.items != null && !Vars.state.rules.infiniteResources){
ColonyDeploy.java:153:                    int have = core.items.get(item);
ColonyDeploy.java:240:        if(core.items != null && !Vars.state.rules.infiniteResources){
ColonyDeploy.java:242:                int have = core.items.get(stacks[i].item);
ColonyDeploy.java:383:        if(core != null && core.items != null){
ColonyDeploy.java:389:                if(core.items.get(items[i]) < 2000){
ColonyDeploy.java:390:                    core.items.set(items[i], 2000);
ColonyHud.java:380:                int n = core == null || core.items == null ? 0 : core.items.get(items[i]);
ColonyMason.java:331:                    b.tile.setBlock(transport(), b.team, rot);
ColonyMinerAI.java:51:                        i -> core.items != null ? core.items.get(i) : 0
ColonyQueen.java:102:        if(core.items == null){
ColonyQueen.java:107:            stockA = core.items.get(Items.beryllium);
ColonyQueen.java:108:            stockB = core.items.get(Items.graphite);
ColonyQueen.java:109:            stockSi = core.items.get(Items.silicon);
ColonyQueen.java:111:            stockA = core.items.get(Items.copper);
ColonyQueen.java:112:            stockB = core.items.get(Items.lead);
ColonyQueen.java:113:            stockSi = core.items.get(Items.silicon);
StateSnapshot.java:120:        if(core.items != null) field(sb, "total", core.items.total(), false);
StateSnapshot.java:125:        if(core == null || core.items == null || item == null) return 0;
StateSnapshot.java:126:        return core.items.get(item);
Inspect resource seeding, unit spawning and builder AI

Requête
echo "== Deploy"; sed -n 370,400p ColonyDeploy.java; grep -n "fillForTest\|seed\|2000\|sandbox\|infiniteResources" ColonyDeploy.java | head; echo "== Control"; sed -n 270,300p ColonyControl.java; echo "== CoreAI"; sed -n 1,113p ColonyCoreAI.java
Réponse
== Deploy
        for(int i = 0; i < extra.length; i++){
            try{ extra[i].unlock(); }catch(Throwable ignored){}
        }
        try{
            if(Vars.state != null && Vars.state.getPlanet() != null){
                Blocks.microProcessor.shownPlanets.add(Vars.state.getPlanet());
                Blocks.memoryCell.shownPlanets.add(Vars.state.getPlanet());
                Blocks.logicProcessor.shownPlanets.add(Vars.state.getPlanet());
            }
        }catch(Throwable t){
            Log.err("[colony-bridge] shownPlanets test", t);
        }
        CoreBuild core = core();
        if(core != null && core.items != null){
            Item[] items = {
                Items.copper, Items.lead, Items.silicon, Items.graphite, Items.thorium, Items.coal,
                Items.beryllium, Items.tungsten, Items.oxide, Items.sand
            };
            for(int i = 0; i < items.length; i++){
                if(core.items.get(items[i]) < 2000){
                    core.items.set(items[i], 2000);
                }
            }
        }
        Log.info("[colony-bridge] déblocages de test + stocks appliqués.");
    }

    private static boolean testUnlock(){
        return envFlag("COLONY_TEST_UNLOCK");
    }

118:        // En sandbox / custom, unlockedNow() est vrai. En campagne, la recherche compte.
150:            if(core != null && core.items != null && !Vars.state.rules.infiniteResources){
240:        if(core.items != null && !Vars.state.rules.infiniteResources){
269:        boolean testInstant = testUnlock() && Vars.state.rules != null && (Vars.state.rules.infiniteResources || !Vars.state.isCampaign());
389:                if(core.items.get(items[i]) < 2000){
390:                    core.items.set(items[i], 2000);
== Control
                    return new float[]{x, y};
                }
            }
        }
        return new float[]{cx + minDist, cy};
    }

    private static float MathfDst(float x1, float y1, float x2, float y2){
        float dx = x2 - x1, dy = y2 - y1;
        return (float)Math.sqrt(dx * dx + dy * dy);
    }

    private static int spawnRing(UnitType type, Team team, float x, float y, int count, float radius){
        if(type == null) return 0;
        int n = 0;
        for(int i = 0; i < count; i++){
            double a = (Math.PI * 2 * i) / count;
            float ux = x + (float)Math.cos(a) * radius;
            float uy = y + (float)Math.sin(a) * radius;
            try{
                Unit u = type.spawn(team, ux, uy);
                if(u != null){
                    spawnPos.put(u, new float[]{u.x, u.y});
                    n++;
                }
            }catch(Throwable t){
                Log.err("[colony-bridge] spawn @", type.name, t);
            }
        }
        return n;
    }
== CoreAI
package colony;

import mindustry.entities.units.AIController;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Call;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Tile;

import static mindustry.Vars.indexer;

/**
 * Pilote l'unité-cœur (Alpha, ou Evoke) uniquement pendant le lancement.
 * Construit la file de plans, sinon mine vers le cœur. Jamais laissé en place
 * une fois la base de départ posée.
 */
public class ColonyCoreAI extends AIController{
    private Item targetItem;
    private Tile ore;
    private boolean mining = true;

    @Override
    public boolean isLogicControllable(){
        return false;
    }

    @Override
    public void updateMovement(){
        if(unit == null || unit.dead) return;
        if(!ColonyAutopilot.coreDriveWanted()){
            unit.mineTile(null);
            return;
        }

        if(unit instanceof Builderc && ((Builderc)unit).isBuilding()){
            mining = true;
            unit.mineTile(null);
            Builderc builder = (Builderc)unit;
            BuildPlan plan = builder.buildPlan();
            if(plan != null && !unit.within(plan, Math.max(unit.type.buildRange * 0.85f, 40f))){
                
Sortie tronquée

J’ai lu le cœur de votre code (Mason, Autopilot, test headless). Je vérifie maintenant les points critiques dans le code source de Mindustry 160.8, et j’essaie de récupérer le jar officiel pour mesurer plutôt que supposer.

5 commandes exécutées

Check Java and download the official server jar

Requête
which java javac; java -version 2>&1 | head -2; mkdir -p /tmp/claude-0/-home-claude/9c6ca2ce-d72d-564e-abb4-f66c6fab3881/scratchpad/jar && cd /tmp/claude-0/-home-claude/9c6ca2ce-d72d-564e-abb4-f66c6fab3881/scratchpad/jar && (curl -sSL -m 120 -o server-release.jar -w "%{http_code} %{size_download} %{url_effective}\n" https://github.com/Anuken/Mindustry/releases/download/v160.8/server-release.jar; ls -la)
Réponse
/usr/bin/java
/usr/bin/javac
Picked up JAVA_TOOL_OPTIONS: -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStoreType=JKS -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=44017 -Dhttp.nonProxyHosts=localhost|127.0.0.1|::1|127.*|0.*|::|169.254.*|api.anthropic.com|api-staging.anthropic.com|api-pr-preview.anthropic.com|mcp-proxy.anthropic.com|mcp-proxy-staging.anthropic.com|registry.npmjs.org|jsr.io|npm.jsr.io|pypi.org|files.pythonhosted.org|index.crates.io|proxy.golang.org|host.docker.internal|10.*|172.16.*|172.17.*|172.18.*|172.19.*|172.20.*|172.21.*|172.22.*|172.23.*|172.24.*|172.25.*|172.26.*|172.27.*|172.28.*|172.29.*|172.30.*|172.31.*|192.168.*|100.64.0.0/10|*.svc.cluster.local|*.svc.cluster.local -Djdk.http.auth.tunneling.disabledSchemes= -Djdk.http.auth.proxying.disabledSchemes=
Picked up _JAVA_OPTIONS: -XX:+UnlockDiagnosticVMOptions -XX:DisableIntrinsic=_base64_encodeBlock,_base64_decodeBlock
200 19353710 https://release-assets.githubusercontent.com/github-production-release-asset/89822531/7d57f84f-0505-488e-8d98-5a4ecb2cc8f7?sp=r&sv=2018-11-09&sr=b&spr=https&se=2026-12-21T19%3A46%3A29Z&rscd=attachment%3B+filename%3Dserver-release.jar&rsct=application%2Foctet-stream&skoid=96c2d410-5711-43a1-aedd-ab1947aa7ab0&sktid=398a6654-997b-47e9-b12b-9515b896b4de&skt=2026-12-21T18%3A46%3A14Z&ske=2026-12-21T19%3A46%3A29Z&sks=b&skv=2018-11-09&sig=DEZR3FWp7rqquZ1cteYFr%2BUXmC4dfypDUi9B1SAW2rY%3D&jwt=eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJnaXRodWIuY29tIiwiYXVkIjoicmVsZWFzZS1hc3NldHMuZ2l0aHVidXNlcmNvbnRlbnQuY29tIiwia2V5Ijoia2V5MSIsImV4cCI6MTc5Nzg4MTQxOSwibmJmIjoxNzk3ODc5NjE5LCJwYXRoIjoicmVsZWFzZWFzc2V0cHJvZHVjdGlvbi5ibG9iLmNvcmUud2luZG93cy5uZXQifQ.1Rd19uRNOgUSsGQASXpva3h5GR3-VUe8ZDJ44VUl00U&response-content-disposition=attachment%3B%20filename%3Dserver-release.jar&response-content-type=application%2Foctet-stream
total 18912
drwxr-xr-x 2 root root     4096 Dec 21 22:00 .
drwx------ 3 root root     4096 Dec 21 22:00 ..
-rw-r--r-- 1 root root 19353710 Dec 21 22:00 server-release.jar
Shell cwd was reset to /home/claude
Checking how the drop zones and enemy core limits block building


Checking the server API source for this version.

Checking the server’s method signatures and schematic helpers.

Checking how the builder handles plans and configs.

Checking how items flow between belts and blocks.

Checking how drill output rates compare to belt capacity.

Checking the conveyor’s displayed speed against the source.

Checking the factory’s plan setup and its item intake.

Checking the time delta setting in the game’s source.

Comparing the map list against the attack sectors.

Checking how the schematics and base parts load in headless mode.

Checking how the unit’s controller and player link work.

Checking how flying waves pick their targets.

Checking how the gates pass items to turrets.

Checking the power and item budget for the steam generators.

Checking the unit-mining and attack-logic details in the source.

Checking how the drop zones and enemy core limits block building.

Read the placement validity rules

Requête
cd /home/claude/anuken/mindustry/core/src/mindustry; echo "=== validPlace"; grep -n "static boolean validPlace\b\|static boolean validPlaceIgnoreUnits\|boolean validPlaceIgnoreUnits\|anyEnemyCoresWithinBuildRadius\|dropZoneRadius\|checkVisible\|checkCoreRadius\|polygonCoreProtection" world/Build.java | head -20; sed -n "/public static boolean validPlaceIgnoreUnits/,/^    }/p" world/Build.java | head -110
Réponse
=== validPlace
163:    public static boolean validPlace(Block type, Team team, int x, int y, int rotation){
168:    public static boolean validPlace(Block type, Team team, int x, int y, int rotation, boolean checkVisible){
169:        return validPlace(type, team, x, y, rotation, checkVisible, true);
173:    public static boolean validPlace(Block type, Team team, int x, int y, int rotation, boolean checkVisible, boolean checkCoreRadius){
174:        return validPlaceIgnoreUnits(type, team, x, y, rotation, checkVisible, checkCoreRadius) && checkNoUnitOverlap(type, x, y);
183:    public static boolean validPlaceIgnoreUnits(Block type, Team team, int x, int y, int rotation, boolean checkVisible, boolean checkCoreRadius){
185:        if(type == null || (!state.rules.editor && (checkVisible && (!type.environmentBuildable() || (!type.isPlaceable() && !(state.rules.waves && team == state.rules.waveTeam && type.isVisible())))))){
189:        if(!state.rules.editor && checkCoreRadius && !(!checkVisible && team == Team.derelict)){
191:            if(state.rules.polygonCoreProtection){
210:            }else if(state.teams.anyEnemyCoresWithinBuildRadius(team, x * tilesize + type.offset, y * tilesize + type.offset)){
258:                //when you have a payload, you cannot place blocks on things, even if normal placement rules allow it. this is a hack that assumes checkVisible = true means it's coming from a payload
259:                (!checkVisible && checkCoreRadius && !check.block().alwaysReplace) || //replacing a block that should be replaced (e.g. payload placement)
268:        if(state.rules.placeRangeCheck && checkCoreRadius && !state.isEditor() && getEnemyOverlap(type, team, x, y) != null){
    public static boolean validPlaceIgnoreUnits(Block type, Team team, int x, int y, int rotation, boolean checkVisible, boolean checkCoreRadius){
        //the wave team can build whatever they want as long as it's visible - banned blocks are not applicable
        if(type == null || (!state.rules.editor && (checkVisible && (!type.environmentBuildable() || (!type.isPlaceable() && !(state.rules.waves && team == state.rules.waveTeam && type.isVisible())))))){
            return false;
        }

        if(!state.rules.editor && checkCoreRadius && !(!checkVisible && team == Team.derelict)){
            //find closest core, if it doesn't match the team, placing is not legal
            if(state.rules.polygonCoreProtection){
                float mindst = Float.MAX_VALUE;
                CoreBuild closest = null;
                for(TeamData data : state.teams.active){
                    if(!data.team.rules().protectCores){
                        continue;
                    }

                    for(CoreBuild tile : data.cores){
                        float dst = tile.dst2(x * tilesize + type.offset, y * tilesize + type.offset);
                        if(dst < mindst){
                            closest = tile;
                            mindst = dst;
                        }
                    }
                }
                if(closest != null && closest.team != team){
                    return false;
                }
            }else if(state.teams.anyEnemyCoresWithinBuildRadius(team, x * tilesize + type.offset, y * tilesize + type.offset)){
                return false;
            }
        }

        Tile tile = world.tile(x, y);

        if(tile == null) return false;

        if(!type.canPlaceOn(tile, team, rotation)){
            return false;
        }

        //floors have different checks
        if(type.isFloor()){
            return type.isOverlay() ? tile.overlay() != type : tile.floor() != type;
        }

        //campaign darkness check
        if(!type.ignoreBuildDarkness && world.getDarkness(x, y) >= 3){
            return false;
        }

        if(!type.requiresWater && !contactsShallows(tile.x, tile.y, type) && !type.placeableLiquid){
            return false;
        }

        //check limits for non-AI teams
        if(type.isOverPlacementLimit(team)) return false;

        int offsetx = -(type.
Sortie tronquée
Inspect the pathfinder and base builder AI

Requête
cd /home/claude/anuken/mindustry/core/src/mindustry; echo "=== Pathfinder API"; grep -n "public Flowfield getField\|completeWeights\|hasComplete\|public boolean hasCompleteWeights\|class Flowfield\|costGround\b\|fieldCore\b\|void run()\|Thread\|public static abstract class\|getTargetTile" ai/Pathfinder.java | head -50; echo "=== BaseBuilderAI usage"; grep -n "getField\|completeWeights\|hasComplete\|pathfinder\|toPlans\|rotate\|bases\." ai/BaseBuilderAI.java | head -30
Réponse
=== Pathfinder API
37:    fieldCore = 0,
45:    costGround = 0,
104:    @Nullable Thread thread;
134:                preloadPath(getField(state.rules.waveTeam, costGround, fieldCore));
139:                    preloadPath(getField(state.rules.waveTeam, costNaval, fieldCore));
288:        thread = new Thread(this, "Pathfinder");
289:        thread.setPriority(Thread.MIN_PRIORITY);
322:    /** Thread implementation. */
324:    public void run(){
346:                    Thread.sleep(updateInterval);
357:    public Flowfield getField(Team team, int costType, int fieldType){
372:    public @Nullable Tile getTargetTile(Tile tile, Flowfield path){
373:        return getTargetTile(tile, path, true);
377:    public @Nullable Tile getTargetTile(Tile tile, Flowfield path, boolean diagonals){
378:        return getTargetTile(tile, path, diagonals, 0);
382:    public @Nullable Tile getTargetTile(Tile tile, Flowfield path, boolean diagonals, int avoidanceId){
407:        int[] values = path.hasComplete ? path.completeWeights : path.weights;
435:        if(current == null || tl == impassable || (path.cost == costTypes.items[costGround] && current.dangerous() && !tile.dangerous())) return tile;
545:            System.arraycopy(path.weights, 0, path.completeWeights, 0, path.weights.length);
546:            path.hasComplete = true;
610:    public static abstract class Flowfield{
616:        protected PathCost cost = costTypes.get(costGround);
618:        protected volatile boolean hasComplete;
627:        public int[] completeWeights;
659:            this.completeWeights = new int[length];
674:            return pathfinder.getTargetTile(from, this, diagonals);
679:            return pathfinder.getTargetTile(from, this);
684:            return pathfinder.getTargetTile(from, this, true, unitAvoidanceId);
687:        public boolean hasCompleteWeights(){
688:            return hasComplete && completeWeights != null;
=== BaseBuilderAI usage
97:                var field = pathfinder.getField(data.team, Pathfinder.costGround, Pathfinder.fieldCore);
99:                if(field.hasCompleteWeights()){
100:                    int[] weights = field.completeWeights;
172:                if(tile.drop() != null && Vars.bases.forResource(tile.drop()).any()){
173:                    parts = Vars.bases.forResource(tile.drop());
175:                    parts = Vars.bases.parts;
201:        Schematic result = Schematics.rotate(part.schematic, rotation);
203:        rotator.set(part.centerX, part.centerY).rotateAround(axis, rotdeg);
Inspect unit despawn and builder queue logic

Requête
cd /home/claude/anuken/mindustry/core/src/mindustry; echo "=== UnitComp despawn"; grep -n "spawnedByCore\|unitDespawn" entities/comp/UnitComp.java | head; echo "=== isPlayer"; grep -n -A2 "boolean isPlayer" entities/comp/UnitComp.java; echo "=== BuilderComp"; grep -n "shouldSkip\|removeFirst\|addLast\|buildRange\|infiniteResources\|canBuild\|void addBuild\|updateBuilding\|validPlace\|instantBuild" entities/comp/BuilderComp.java | head -50
Réponse
=== UnitComp despawn
54:    boolean spawnedByCore;
605:        if(type.useUnitCap && count() > cap() && !spawnedByCore && !dead && !state.rules.editor){
869:        if(spawnedByCore && !isPlayer() && !dead){
870:            Call.unitDespawn(self());
891:        if(!spawnedByCore){
924:        if(type.flying && !spawnedByCore && type.createWreck && state.rules.unitCrashDamage(team) > 0){
=== isPlayer
970:    public boolean isPlayer(){
971-        return controller instanceof Player;
972-    }
=== BuilderComp
33:    @SyncLocal boolean updateBuilding = true;
40:    public boolean canBuild(){
90:        if(!updateBuilding || !canBuild()){
94:        float finalPlaceDst = state.rules.infiniteResources ? Float.MAX_VALUE : type.buildRange;
95:        boolean infinite = state.rules.infiniteResources || team().rules().infiniteResources;
101:        boolean instant = state.rules.instantBuild && state.rules.infiniteResources;
126:                    if(within && !shouldSkip(plan, core)){
134:                    plans.removeFirst();
135:                    plans.addLast(plan);
143:                        plans.addLast(plans.removeFirst());
164:                if(!current.initialized && !current.breaking && Build.validPlaceIgnoreUnits(current.block, team, current.x, current.y, current.rotation, true, true) && allowBuildCurrent){
173:                            Call.beginPlace(self(), current.block, team, current.x, current.y, current.rotation, current.block.instantBuild ? current.config : null);
175:                            if(!net.client() && current.block.instantBuild){
177:                                    plans.removeFirst();
186:                        plans.removeFirst();
187:                        plans.addLast(current);
193:                    plans.removeFirst();
197:                plans.removeFirst();
231:            Build.validPlace(plan.block, team, plan.x, plan.y, plan.rotation) || control.input.planMatches(plan),
246:    boolean shouldSkip(BuildPlan plan, @Nullable Building core){
247:        if(state.rules.infiniteResources || team.rules().infiniteResources || plan.breaking || core == null || plan.isRotation(team) || plan.isDerelictRepair()) return false;
272:    void addBuild(BuildPlan place){
277:    void addBuild(BuildPlan place, boolean tail){
278:        if(!canBuild()) return;
295:            plans.addLast(place);
305:            if(!state.isEditor() && plan != null && !within(plan, state.rules.infiniteResources ? Float.MAX_VALUE : type.buildRange)){
309:        return isBuilding() && updateBuilding;
328:        if(tile == null || !within(plan, state.rules.infiniteResources ? Float.MAX_VALUE : type.buildRange)){
358:        if(tile == null || !within(plan, state.rules.infiniteResources ? Float.MAX_VALUE : type.buildRange)){
Inspect conveyor, junction, gate and bridge rules

Requête
cd /home/claude/anuken/mindustry/core/src/mindustry/world/blocks/distribution; echo "=== Conveyor accept"; sed -n "/public boolean acceptItem/,/}/p" Conveyor.java; echo "=== Junction"; sed -n "/public boolean acceptItem/,/^        }/p" Junction.java; grep -n "speed\|capacity" Junction.java | head; echo "=== OverflowGate"; sed -n "/public boolean acceptItem/,\$p" OverflowGate.java | head -80; echo "=== ItemBridge"; grep -n "range\b\|range =\|config(Point2\|boolean linkValid\|checkAccept\|checkDump\|public boolean acceptItem\|canDump\|incoming" ItemBridge.java | head -40
Réponse
=== Conveyor accept
        public boolean acceptItem(Building source, Item item){
            if(len >= capacity) return false;
            Tile facing = Edges.getFacingEdge(source.tile, tile);
            if(facing == null) return false;
            int direction = Math.abs(facing.relativeTo(tile.x, tile.y) - rotation);
            return (((direction == 0) && minitem >= itemSpace) || ((direction % 2 == 1) && minitem > 0.7f)) && !(source.block.rotate && next == source);
        }
=== Junction
        public boolean acceptItem(Building source, Item item){
            int relative = source.relativeTo(tile);

            if(relative == -1 || !buffer.accepts(relative)) return false;
            Building to = nearby(relative);
            return to != null && to.team == team;
        }
13:    public float speed = 26; //frames taken to go through this junction
14:    public int capacity = 6;
33:        //(60f / speed * capacity) returns 13.84 which is not the actual value (non linear, depends on fps)
36:            table.add(Strings.autoFixed(capacity, 2) + " " + StatUnit.items.localized() + " " + StatUnit.perSide.localized());
46:        public DirectionalItemBuffer buffer = new DirectionalItemBuffer(capacity);
58:                    if(buffer.indexes[i] > capacity) buffer.indexes[i] = capacity;
62:                    if(Time.time >= time + speed / timeScale || Time.time < time){
=== OverflowGate
        public boolean acceptItem(Building source, Item item){
            Building to = getTileTarget(item, source, false);

            return to != null && to.acceptItem(this, item) && to.team == team;
        }

        @Override
        public void handleItem(Building source, Item item){
            Building target = getTileTarget(item, source, true);

            if(target != null) target.handleItem(this, item);
        }

        public @Nullable Building getTileTarget(Item item, Building src, boolean flip){
            int from = relativeToEdge(src.tile);
            if(from == -1) return null;
            Building to = nearby((from + 2) % 4);
            boolean
                fromInst = src.block.instantTransfer,
                canForward = to != null && to.team == team && !(fromInst && to.block.instantTransfer) && to.acceptItem(this, item),
                inv = invert == enabled;

            if(!canForward || inv){
                Building a = nearby(Mathf.mod(from - 1, 4));
                Building b = nearby(Mathf.mod(from + 1, 4));
                boolean ac = a != null && !(fromInst && a.block.instantTransfer) && a.team == team && a.acceptItem(this, item);
                boolean bc = b != null && !(fromInst && b.block.instantTransfer) && b.team == team && b.acceptItem(this, item);

                if(!ac && !bc){
                    return inv && canForward ? to : null;
                }

                if(ac && !bc){
                    to = a;
                }else if(bc && !ac){
                    to = b;
                }else{
                    to = (rotation & (1 << from)) == 0 ? a : b;
                    if(flip) rotation ^= (1 << from);
                }
            }

            return to;
        }

        @Override
        public byte version(){
            return 4;
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);

            if(revision == 1){
                new DirectionalItemBuffer(25).read(read);
            }else if(revision == 3){
                read.i();
            }

            items.clear();
        }
    }
}
=== ItemBridge
27:    public int range;
67:        config(Point2.class, (ItemBridgeBuild tile, Point2 i) -> tile.link = Point2.pack(i.x + tile.tileX(), i.y + tile.tileY()));
86:        if(plan.config instanceof Point2 p && (Math.abs(p.x) <= range && Math.abs(p.y) <= range && (p.x == 0 || p.y == 0))){
130:            x * tilesize + Geometry.d4[i].x * (range) * tilesize,
131:            y * tilesize + Geometry.d4[i].y * (range) * tilesize);
148:    public boolean linkValid(Tile tile, Tile other){
152:    p
Sortie tronquée



il y a 7 minutes
21:58