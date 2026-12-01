# Colonie autonome Mindustry

Reine et ouvriers en **mlog**, plus un **mod client-only** (build **160.8**)
avec un bouton **Colonie IA**. Tu peux jouer **hors ligne**, en campagne,
sans superviseur et sans plugin serveur.

**Pour jouer tout de suite** : lis [GUIDE-JOUEUR.md](GUIDE-JOUEUR.md)
(installation en 5 étapes sur Mindustry 160.8, itch.io). Sous Linux, tu
peux aussi lancer [scripts/install-linux.sh](scripts/install-linux.sh).

- **Version ciblée** : Mindustry 8 / **build 160.8** (dernière release officielle
  au 22 novembre 2026 : https://github.com/Anuken/Mindustry/releases/tag/v160.8
  et https://anuke.itch.io/mindustry). Le jar du mod, dans ce dépôt, est la version **0.5.0**.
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
| `dist/colony-bridge.jar` | Mod compilé 0.5.0, à mettre dans les mods du *client* |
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
   jeu. L'API locale reste sur `http://127.0.0.1:8742` (`GET /health`,
   `GET /state`, `GET /colony`, `GET /panel/state`, `POST /panel/action`,
   `POST /colony/deploy`, `POST /orders`). Port surchargeable avec
   `COLONY_API_PORT`. `COLONY_PANEL=0` empêche l'ouverture automatique de
   la fenêtre.

Ne pas publier ce jar comme un mod de contenu, et ne pas retirer `hidden: true`.

Pour recompiler contre le jar officiel 160.8 :

```bash
# gh release download v160.8 --repo Anuken/Mindustry --pattern server-release.jar --dir /tmp/mindustry-160.8
export MINDUSTRY_JAR=/tmp/mindustry-160.8/server-release.jar
bash supervisor/client-mod/build.sh
```

### IA Java vs processeurs (solo)

En solo / hôte, l'IA Java est **plus efficace** : chaque unité est pilotée
chaque tick, en parallèle, avec hystérésis (entrée en défense si menace ≥ 2,
sortie après 2 s de calme) et évaporation des phéromones en 10 s. Un Micro
Processor n'offre que 2 à 8 instructions par tick et un `ubind` sérialisé
(~1 s de latence dès qu'il y a plusieurs unités), avec un plafond de 1000
instructions. Sur un serveur distant, seul le mlog reste possible.

### Serveurs publics Erekir (cuivre / logique)

Consulté le 22 novembre 2026 (heure d'Antananarivo, UTC+3) :

- Liste officielle v8 : https://github.com/Anuken/MindustryServerList/blob/master/servers_v8.json
  (noms et adresses uniquement, pas les règles `logicUnitControl` ni les
  items visibles).
- Des réseaux communautaires font du PvP Erekir / Hex (par ex. XCore HexedCore,
  https://x-core.org/en, présent dans cette liste). Le gameplay documenté
  utilise le tech Erekir (béryllium, Stell…), pas les processeurs cuivre/plomb.
- Aucun serveur n'a été rejoint pour lire les règles live. **Aucun serveur
  public Erekir n'est donc certifié compatible** avec une colonie à
  processeurs. L'IA Java ne tourne pas en client distant.

## Placement in-game

- `cell1` (état) et `cell2` (consignes), Memory Cell, 64 cases.
- Processeur **reine** (Logic) : lié à `cell1`, `cell2`, le cœur, et plusieurs
  tourelles autour de la base.
- Processeurs **mineurs** et **essaim** : liés à `cell1` puis `cell2`.
- Un **Micro Processor écrivain**, dont le code commence par
  `# colony-config-writer`, lié lui aussi à `cell1` puis `cell2` (il n'écrit
  que `cell2`). C'est lui que le superviseur reconfigure, jamais la reine.

Le schéma `schema-colonie-banc.base64` est une ébauche du banc (Power Source
sandbox à retirer hors bac à sable). Il faudra y ajouter `cell2` et l'écrivain
si vous partez de cette base.

## Lancer le superviseur

```bash
# Sans partie : démo sur un fichier d'état (aucun appel réseau LLM)
python3 supervisor/supervisor.py --state-file supervisor/fixtures/state-calm.json

# Client en jeu, API locale déjà lancée par le mod :
python3 supervisor/supervisor.py --api http://127.0.0.1:8742
# Dry-run par défaut (affiche le mlog écrivain). Pour l'envoyer :
# python3 supervisor/supervisor.py --api http://127.0.0.1:8742 --apply
```

Clé éventuelle : `COLONY_LLM_API_KEY` (ou `OPENAI_API_KEY`). Même présente, ce
prototype n'appelle pas un fournisseur : l'interface est un point d'extension.
Garde-fous : bornes du protocole, pas de raid si le cœur est en danger, au plus
une écriture toutes les 5 s (anti-spam vanilla : 25 interactions / 6 s),
patches mlog refusés au-delà de 1000 instructions.

## Tests

```bash
# Protocole et politique déterministe
python3 -m unittest discover -s supervisor/tests -v

# Reine + cell2 sur le serveur officiel headless (placer server-release.jar dans test/)
python3 test/run_tests.py --supervisor
```

## Règles serveurs à connaître

- v8+ : si `logicUnitControl` est coupé, plus aucun script ne pilote d'unité.
- `logicUnitBuild` est souvent faux sur un dédié ; ces scripts n'utilisent pas
  `ucontrol build`.
- Ne pas spammer les configures : les plugins d'administration (ex. Fish)
  journalisent souvent `tileConfig` même si le mod hidden est invisible à la
  connexion.

## Licence des jars officiels

`Mindustry.jar` et `server-release.jar` appartiennent au projet
[Anuken/Mindustry](https://github.com/Anuken/Mindustry) et ne sont pas inclus
ici. Pour le port actuel, téléchargez le tag `v160.8` ; le banc headless historique utilise encore `v146`.


## Essai client (phase 4)

Mesuré le 22 novembre 2026 à 14:11, heure d'Antananarivo (UTC+3), avec le
client officiel `Mindustry.jar` v146 et le serveur officiel `server-release.jar`
v146, plus le mod hidden. Le joueur `Colony` a rejoint l'équipe sharded.

| Étape | Résultat |
|-------|----------|
| `GET /state` `inGame` | vrai en 4,47 s, stocks réels 1000 / 1000 / 400, `cell1` protocole 2 |
| `POST /orders` | succès, 31 instructions, 195 octets compressés |
| Consigne → `cell2` (serveur) | 414 ms |
| Consigne → posture reine (défense, besoin mineurs 1) | 916 ms |
| Trois écritures à 5,05 s d'intervalle | toutes acceptées, sous la limite 25 / 6 s |

Commande : `python3 test/phase4_e2e.py` (placer `Mindustry.jar` v146, variable
`MINDUSTRY_CLIENT_JAR` ou `/tmp/mindustry-official/Mindustry.jar`).

## Essai client officiel 160.8 (v0.3.0)

Mesuré le 22 novembre 2026 à 16:03, heure d'Antananarivo (UTC+3), client
officiel `Mindustry.jar` 160.8 sous Xvfb `:3`, mod `colony-bridge` 0.3.0.
Commande : `python3 test/e2e_160.py --client-jar /tmp/mindustry-160.8/Mindustry.jar`.
Détail : `test/results/e2e-160.json`.

| Cas | Résultat |
|-----|----------|
| Serpulo, carte Maze, solo | `inGame` en 6,219 s, `processorsBuildable` / `logicUnitControl` / `logicUnitBuild` vrais. IA Java : 16 unités, 12 déplacées, 30 items déposés, 376 ticks, posture expansion. Schéma mlog : 6 plans, Memory Cells vivantes en 0,476 s. `POST /orders` ok en 0,039 s (cell2 `version` 3, `enabled` 1 ; les seuils d'adresse n'avaient pas encore tous basculé dans l'instantané). |
| Erekir, The Onset, solo | `inGame` en 6,534 s, planète `erekir`, `processorsBuildable` faux. IA Java : 13 unités (Elude en `ColonyScoutAI`), 10 déplacées à 467 ticks, vitesses observées jusqu'à 1,55. 0 item miné (pas de mineur Erekir dans ce spawn de test). |

En solo l'IA Java est préférée aux processeurs (contrôle parallèle chaque tick,
hystérésis 2 s, évaporation 10 s, pas de plafond à 1000 instructions). Sur un
client distant elle est coupée.
