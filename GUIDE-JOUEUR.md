# Jouer la colonie IA sur son PC (hors ligne)

Ce guide est pour **jouer tout seul**, en campagne ou en partie custom, sur
ton PC. Le superviseur Python / LLM n’est **pas nécessaire** : le bouton
« Colonie IA » dans le jeu pose le schéma et affiche la posture.

Compatible avec **Mindustry 7, build 146** (version Steam / itch.io « v7 »,
celle testée ici). Un client **v8 / build 160** peut charger le même jar
(mod `hidden`, sans nouveau contenu) mais n’a pas été validé de bout en bout
dans ce dépôt : en cas de souci, reste sur le build 146.

---

## En 5 étapes

1. Installe **Mindustry build 146** (Steam ou itch.io). Dans le jeu :
   `Menu → About` doit afficher le build 146 (ou 146.x).
2. Télécharge `colony-bridge.jar` depuis la
   [release GitHub](https://github.com/vals34/mindustry-colonie-ia/releases)
   (dépôt privé : il faut être connecté au compte qui y a accès).
3. Installe le mod : **Mods → Import** et choisis le `.jar`, ou copie-le dans
   le dossier mods du jeu, puis relance Mindustry.
   - Linux : `~/.local/share/Mindustry/mods/`
   - Windows : `%APPDATA%\Mindustry\mods\`
   - macOS : `~/Library/Application Support/Mindustry/mods/`
   - Steam : tu peux aussi ouvrir le dossier via les propriétés du jeu.
4. **Serpulo (recommandé pour commencer)** : avance la campagne jusqu’à
   débloquer les blocs ci-dessous, ouvre un secteur, clique le bouton
   **Colonie IA** (haut gauche) puis **Poser**.
5. Construis une **usine aérienne**, quelques **Mono** et **Flare**. La
   colonie tourne toute seule. Le panneau affiche la posture (expansion,
   défense, raid) et les besoins. **Pause / Activer** coupent ou relancent
   les scripts en un clic.

---

## Quelle planète ?

### Serpulo — oui, en campagne vanilla

C’est le mode prévu. Les Micro Processor, Memory Cell et unités Mono / Flare
existent dans l’arbre Serpulo. Ennemis = vagues (secteurs de défense) ou
bases à détruire (secteurs d’attaque). La reine passe en **défense** dès
qu’une menace est détectée près de la base, et en **raid** si une cible
faible apparaît et que les stocks suffisent.

### Erekir — pas en campagne vanilla, oui en custom / bac à sable

Vérifié dans le code officiel v146 (`Blocks$347` / `$350`, `Planets$2`) :

- Les processeurs et Memory Cells ont `envEnabled = Env.any` : l’environnement
  brûlant d’Erekir n’interdit pas le placement.
- Mais un **Micro Processor** coûte **90 cuivre, 50 plomb, 50 silicium**, et
  une **Memory Cell** **30 graphite, 30 silicium, 30 cuivre**.
- Sur Erekir, `hiddenItems = serpuloItems − erekirItems` : cuivre et plomb
  sont masqués. `environmentBuildable()` rend ces blocs injouables en
  campagne. Ils n’apparaissent **pas** dans l’arbre Erekir.
- `ucontrol` / `ubind` fonctionnent en campagne (pas d’interdiction côté
  règles). En revanche il ne faut **jamais** lier les unités-cœur
  (`evoke` / `incite` / `emanate`) : ce sont celles du joueur. Les scripts
  Erekir pilotent **Elude** et **Stell** uniquement.
- Autres différences Erekir : cœur **Bastion** (4×4, `requiresCoreZone`,
  `incinerateNonBuildable`), brouillard activé (`fog` + `staticFog`), dépôt
  uniquement au cœur (`onlyDepositCore`), minage par **l’unité-cœur** et les
  **Plasma Bore** (pas de Mono ; Elude / Stell ont une capacité d’objets nulle).
- Ressources typiques : béryllium, graphite, silicium, tungstène.

Le bouton **Colonie IA** détecte la planète et choisit le bon schéma. En
campagne Erekir, il affiche clairement que les processeurs sont injouables.
Tu peux quand même essayer le schéma Erekir en **partie custom / bac à sable**
sur une carte comme *The Onset*, si le cuivre et le plomb ne sont pas masqués
(ou après les avoir rendus visibles dans les règles).

---

## Quand débloquer quoi (Serpulo)

Dans l’arbre de recherche v146 (`SerpuloTechTree`) :

| Bloc | Où dans l’arbre | Coût de construction (v146) |
|------|-----------------|-----------------------------|
| Graphite Press | sous le Mechanical Drill | cuivre + plomb (le press produit du graphite à partir du charbon) |
| Silicon Smelter | sous le Graphite Press, **sans** secteur obligatoire | charbon + sable + un peu d’énergie → silicium |
| Micro Processor | sous le Silicon Smelter, **sans** secteur obligatoire | 90 cuivre, 50 plomb, 50 silicium |
| Switch | sous le Micro Processor | — |
| Message | sous le Switch | — |
| Memory Cell | sous le Message | 30 graphite, 30 silicium, 30 cuivre |
| Logic Processor (optionnel, plus rapide, plus tard) | sous le Switch | 320 plomb, 80 silicium, 60 graphite, 50 thorium |
| Usine aérienne, Flare, Mono | branche unités aériennes | pour que la colonie ait des ouvriers et un essaim |

Le Four (Kiln) demande le secteur **Craters** ; la colonie n’en a pas besoin.
Un bon moment pour poser la colonie : dès que le Micro Processor et la Memory
Cell sont recherchés, et que tu as une usine aérienne. Frozen Forest (charbon,
place) est un secteur confortable ; Ground Zero est en général trop tôt
(pas encore de silicium).

`ubind` / `ucontrol` sont autorisés en campagne : aucune règle vanilla ne les
désactive.

---

## Poser la colonie

1. Sois en partie (secteur de campagne ou carte custom).
2. Bouton **Colonie IA** en haut à gauche.
3. Le panneau indique la planète, le type de secteur (vagues ou attaque),
   ce qu’il reste à débloquer, et les ressources manquantes.
4. **Poser** : le schéma complet est mis en file près du cœur (reine, ouvriers
   ou essaims, deux Memory Cells, écrivain). Pas de Power Source : les
   processeurs v146/v8 ne consomment pas d’énergie.
5. Si tu n’es pas dans une unité qui construit, le jeu te demande de cliquer
   pour poser. Sur Erekir, reste dans l’unité-cœur (Evoke) pour bâtir, et
   place le schéma **dans la zone de cœur** (le Bastion l’exige).
6. **Pause** / **Activer** relâchent ou reprennent les unités contrôlées.

Le même schéma est aussi ajouté au menu **Schémas** du jeu
(`Colonie IA (Serpulo)` et `Colonie IA (Erekir)`), au cas où tu préfères le
poser à la main.

### Coût approximatif (variante Micro, Serpulo)

- 3 Micro Processors + 1 écrivain Micro + 2 Memory Cells :
  de l’ordre de **360 cuivre, 200 plomb, 260 silicium, 60 graphite**
  (4×90 Cu, 4×50 Pb, 4×50 Si pour les processeurs, plus 2×30 de chaque pour
  les cellules — l’écrivain est aussi un Micro). Les chiffres exacts
  s’affichent dans le panneau au moment de poser.

---

## Quoi surveiller

- **Posture** : expansion, défense, raid.
- **Menace** : calme / alerte / assaut / critique.
- **Besoins** : mineurs, défenseurs, attaquants, constructeurs — ce que la
  reine demande. À toi (ou à une usine) de produire les unités.
- **Stocks du cœur** : Cu / Pb / Si sur Serpulo, Be / C / Si sur Erekir.

Le superviseur LLM (script Python) reste **optionnel**. Sans lui, la reine
utilise des seuils sûrs (500 / 400 / 200 / 60). S’il tourne, il écrit dans
`cell2` ; si le battement expire, la reine revient toute seule aux défauts.

---

## Dépannage

| Problème | Que faire |
|----------|-----------|
| Pas de bouton « Colonie IA » | Vérifie que le mod est bien dans Mods, `hidden` et activé, puis relance. Build 146 conseillé. |
| « Il manque encore : … » | Ouvre l’arbre de recherche Serpulo et débloque les blocs listés. |
| « Pas de place près du cœur » | Dégage un rectangle d’environ 6×4 tuiles à côté du cœur (plus si cœur Bastion). |
| Schéma prêt mais rien ne se construit | Reviens dans une unité constructrice (ou l’Evoke sur Erekir) et clique. |
| La reine ne change pas de posture | Attends quelques secondes après la construction, vérifie que l’écrivain et les deux cellules sont bien posés, et que tu as au moins un Mono/Flare (Serpulo) ou Elude/Stell (Erekir). |
| Message « processeurs injouables » sur Erekir | Normal en campagne vanilla. Passe par Serpulo, ou une partie custom / bac à sable. |
| Serveur public qui kick le mod | Ce jar est `hidden:true` et sans contenu ; un vanilla officiel ne doit pas le voir. Un serveur avec anti-cheat agressif peut quand même refuser un client modifié. |

---

## Superviseur optionnel

```bash
# Dans le dépôt, avec le jeu déjà lancé et le mod chargé :
python3 supervisor/supervisor.py
```

Aucune clé n’est obligatoire. Si tu en mets une (`GROK_API_KEY` ou équivalent
dans l’environnement, voir `.env.example`), le superviseur peut proposer des
ajustements, toujours filtrés par des garde-fous (bornes, fréquence, mlog
≤ 1000 instructions).
