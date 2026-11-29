# Banc de test headless — colonie Mindustry

Serveur officiel **Mindustry 7 / build 146** (`server-release.jar` d'Anuken),
Java 21, sans interface graphique. Carte procédurale Serpulo 128×128, cœur
Shard en (40,40), Memory Cell, trois Logic Processor (reine, mineurs, essaim),
quatre Duo, filons de cuivre et de plomb. Les processeurs font 2×2 : ne pas
les chevaucher.

## Lancer

```bash
# Sous-ensemble rapide (débogage)
python3 test/run_tests.py --quick

# Suite complète (économie 90 s, combat 60 s, variantes)
python3 test/run_tests.py

# Reine + cellule de config (superviseur), tests courts
python3 test/run_tests.py --supervisor
```

Le harnais JS est `test/js/harness.js`. Chaque test écrit
`test/results/<nom>.json` et un index dans `test/results/index.json`.

Dépendances : `java` (JRE 17+ ; testé avec OpenJDK 21), le JAR
`test/server-release.jar` (v146), Python 3. Les scripts mlog lus sont ceux
de `*.mlog` à la racine du dépôt.

## Ce que le banc mesure

- Compilation mlog (nombre d'instructions, erreur)
- Stocks du cœur (cuivre, plomb, silicium) et débits par minute
- PV du cœur, unités perdues / ennemis perdus
- Cellule mémoire (posture, menace, contacts, besoins)
- Temps de réaction : première sample où menace ≥ 1, posture défense, premier
  ennemi perdu, premiers dégâts au cœur

Pas de GIF ni de vidéo : le serveur headless n'a pas de rendu.

## Schéma exporté

`schema-colonie-banc.base64` (et `.txt` commenté).
Exporté via `Schematics.create` + `writeBase64` pendant un test réussi.
En v146 le Logic Processor ne consomme pas d'énergie ; le schéma du banc
contient toutefois une Power Source sandbox, qui peut ne pas se placer hors
bac à sable.

## Résultats du lot « review-critique »

Voir `test/results/index.json` et la Page de conception. Points saillants,
mesurés le 22 novembre 2026 (heure d'Antananarivo, UTC+3), fenêtre de 30 s
sauf mention :

- 8 Mono, retour à inventaire plein, 4 Flare : 112 cuivre/min et 170 plomb/min déposés
- Variante retour à 75 % de la capacité : 238 cuivre/min, 104 plomb/min (meilleur total sur cette fenêtre)
- Attaque de 5 Dagger près des Duo : menace et posture défense à 1,178 s, premier kill à 1,428 s, 5 ennemis morts à 5,261 s
- 3 Flare adverses affaiblies à ~26 tuiles d'un Duo : aucun contact en 30 s (hors portée radar tourelle, éclaireurs non dirigés vers elles)

## Cellule de config (v3)

Le layout pose aussi `cell2` en (45,40) et un Micro Processor écrivain en
(43,33). Les tests `--supervisor` pré-remplissent ou font écrire `cell2` et
vérifient que la reine applique (ou ignore) les consignes. Ils ne mesurent
pas le pont HTTP client : celui-ci exige un joueur et `Call.tileConfig`.

## Phase 4 (client officiel)

```bash
# Télécharger le client officiel v146, puis :
python3 test/phase4_e2e.py --client-jar /chemin/vers/Mindustry.jar
```

Le script démarre le serveur headless (monde colonie, port 6567), lance le
client graphique avec le mod hidden, attend `GET /state` (`inGame` vrai),
envoie `POST /orders` et vérifie `cell2` + la posture de la reine. Résumé
dans `test/results/phase4-e2e.json`.

## Campagne / solo (les deux planètes)

```bash
DISPLAY=:3 python3 test/campaign_e2e.py --client-jar /chemin/vers/Mindustry.jar
```

Lance le client officiel sous Xvfb, `COLONY_AUTOPLAY=custom` (Serpulo, Maze)
puis `erekir` (carte interne Onset). Mesure : `/state` inGame, détection de
planète, `POST /colony/deploy`, apparition des Memory Cells. Compte-rendu dans
`test/results/campaign-e2e.json`.


## Pilotage hors ligne (v0.4.0)

```bash
export MINDUSTRY_SERVER_JAR=/tmp/mindustry-160.8/server-release.jar
python3 test/autopilot_e2e.py
```

Carte headless type Ground Zero, sans unité au départ, sur le serveur officiel 160.8. Le compte-rendu `test/results/autopilot-e2e.json` donne les débits au cœur, les flux, l'usine qui sort un Flare, le rendu d'Alpha, et le chargement sans `jdk.httpserver`.

## Client officiel 160.8 (v0.3.0)

```bash
# Jars officiels : gh release download v160.8 --repo Anuken/Mindustry
export DISPLAY=:3
python3 test/e2e_160.py --client-jar /tmp/mindustry-160.8/Mindustry.jar
# Cas isolé :
python3 test/e2e_160.py --client-jar /tmp/mindustry-160.8/Mindustry.jar --only erekir
```

Résumé dans `test/results/e2e-160.json`. Le harnais JS lit la mémoire v160.8
(`numberMemory` privé, par réflexion).
