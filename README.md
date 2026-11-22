# Colonie autonome Mindustry

Reine et ouvriers en **mlog**, plus un **mod client-only** avec un bouton
**Colonie IA**. Tu peux jouer **hors ligne**, en campagne, sans superviseur
et sans plugin serveur.

**Pour jouer tout de suite** : lis [GUIDE-JOUEUR.md](GUIDE-JOUEUR.md)
(installation en 5 étapes, déblocages Serpulo, limites Erekir).

- **Serpulo, campagne vanilla** : c’est le mode prévu. Pose la colonie d’un
  clic dès que le Micro Processor et la Memory Cell sont débloqués.
- **Erekir, campagne vanilla** : les processeurs et Memory Cells coûtent du
  cuivre et du plomb, ressources masquées sur cette planète. Le bouton
  l’explique. Le schéma Erekir (essaims Elude / Stell, jamais d’unité-cœur)
  fonctionne en partie custom / bac à sable.
- **Serveurs vanilla existants** : le mod reste `hidden:true`, sans nouveau
  contenu. Superviseur Python / LLM **optionnel**.

Prototype mesuré sur le serveur et le client officiels **Mindustry 7 / build 146**.

## Architecture

```
Serveur vanilla (aucun plugin)
        │  snapshots (unités visibles, cœurs)
        ▼
Client officiel + mod hidden « colony-bridge »
        │  GET /state   POST /orders   (127.0.0.1 seulement)
        ▼
Superviseur Python (règles déterministes ; LLM optionnel, jamais appelé sans clé)
        │  reconfigure un Micro Processor écrivain (Call.tileConfig)
        ▼
cell2 (consignes v3, checksum, battement @tick)
        │  read
        ▼
Reine mlog  →  cell1 (état colonie)  →  ouvriers (mineurs, essaim)
```

Sans superviseur, ou si `cell2` est absente / périmée / corrompue, la reine
reprend toute seule les défauts 500 / 400 / 200 / 60 / 100 %.

Les noms `cell1` et `cell2` sont locaux à chaque processeur : lier **d'abord**
la cellule d'état, **puis** la cellule de config (sinon l'unique cellule liée
s'appellerait `cell1`).

## Fichiers

| Chemin | Rôle |
|--------|------|
| `reine-cerveau.mlog` | Reine (351 instructions compilées en v146, Serpulo et Erekir) |
| `mineurs-mono.mlog` | Mineurs Mono (Serpulo) |
| `essaim-flare.mlog` | Essaim Flare (Serpulo) |
| `essaim-elude.mlog` / `essaim-stell.mlog` | Essaims Erekir (jamais evok/incite/emanate) |
| `GUIDE-JOUEUR.md` | Guide joueur, campagne hors ligne |
| `memoire.txt` | Carte de `cell1` (v2) et `cell2` (v3) |
| `schema-colonie-banc.base64` | Schéma du banc (à coller in-game) |
| `supervisor/PROTOCOL.md` | Protocole `cell2` en détail |
| `supervisor/supervisor.py` | Superviseur |
| `supervisor/client-mod/` | Sources Java du mod hidden |
| `dist/colony-bridge.jar` | Mod compilé, à mettre dans les mods du *client* |
| `test/` | Banc headless (le jar officiel du serveur n'est pas dans le dépôt) |

## Installation du mod client (hidden)

1. Le fichier `dist/colony-bridge.jar` contient déjà `hidden: true` et n'ajoute
   aucun contenu. Les serveurs vanilla ne le voient pas dans la liste de mods
   envoyée à la connexion (`ConnectPacket`).
2. Copier ce jar dans le dossier **mods du client** (pas du serveur), par
   exemple `config/mods/colony-bridge.jar` à côté de votre installation, ou le
   dossier mods Steam / Itch de Mindustry.
3. Relancer le client officiel, **build 146** pour rester compatible avec un
   serveur v7. Un client « custom » est en général refusé par un dédié
   (`allowCustomClients` vaut faux).
4. Une fois en partie, le bouton **Colonie IA** apparaît en haut à gauche
   (poser le schéma, pause, état). L'API locale reste disponible sur
   `http://127.0.0.1:8742` (`GET /health`, `GET /state`, `GET /colony`,
   `POST /colony/deploy`, `POST /orders`). Port surchargeable avec
   `COLONY_API_PORT`.

Ne pas publier ce jar comme un mod de contenu, et ne pas retirer `hidden: true`.

Pour recompiler (jar officiel v146 en `MINDUSTRY_JAR` ou
`test/server-release.jar`) :

```bash
# Télécharger le jar officiel une fois :
# gh release download v146 --repo Anuken/Mindustry --pattern server-release.jar --dir test
export MINDUSTRY_JAR=test/server-release.jar
bash supervisor/client-mod/build.sh
```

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
ici. Téléchargez le tag `v146` depuis les releases officielles.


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
