# Jouer la colonie IA sur son PC (hors ligne)

Ce guide est pour **jouer tout seul**, en campagne ou en partie custom, sur
ton PC. Le superviseur Python / LLM n’est **pas nécessaire**.

Compatible avec la **dernière version officielle : Mindustry 8, build 160.8**
(itch.io : https://anuke.itch.io/mindustry — aussi sur
https://github.com/Anuken/Mindustry/releases/tag/v160.8, publiée le
18 novembre 2026). Vérifie dans le jeu : `Menu → About` doit afficher
**160.8**. Le mod `colony-bridge` 0.5.1 est compilé pour ce build (Java 17+).

En **partie locale** (solo ou hôte), le bouton **Colonie IA** active une
**IA Java directe** (reine, phéromones, postures avec hystérésis, évaporation).
C’est plus efficace que les processeurs : un tick par unité, pas de plafond
à 1000 instructions, pas de cycle `ubind`. Sur un **serveur distant**,
l’IA Java est volontairement coupée (le client n’a pas l’autorité) : on
revient au schéma mlog, jouable sur Serpulo si la logique est autorisée
(`logicUnitControl`, vrai par défaut en v8).

---

## Installation automatique sous Linux

Le script `scripts/install-linux.sh` installe le jar officiel Mindustry **160.8**
(SHA-256 vérifié), le mod `colony-bridge` 0.5.1 dans
`~/.local/share/Mindustry/mods/` (et dans le dossier Steam s’il existe),
le schéma dans `~/.local/share/Mindustry/schematics/`, les lanceurs
`~/.local/bin/mindustry` et `~/.local/bin/colonie-ia`, et les entrées de menu. Un JRE 17+ est installé
seulement s’il manque (sudo alors uniquement).

Le dépôt est privé : lance le script depuis une copie du dépôt, ou depuis
le paquet fourni (le jar du mod doit être dans `dist/` ou à côté du script).

```bash
./scripts/install-linux.sh
```

Ensuite, dans le jeu : `Menu → About` doit afficher **160.8**, puis
**Colonie IA**. **Poser** pilote les unités déjà là. **Gérer** construit la base. **Cœur** est une option à part, éteinte par défaut.

---

## En 5 étapes

1. Installe **Mindustry 160.8** depuis [itch.io](https://anuke.itch.io/mindustry)
   ou la [release GitHub v160.8](https://github.com/Anuken/Mindustry/releases/tag/v160.8).
   Dans le jeu : `Menu → About` → build 160.8.
2. Prends `colony-bridge.jar` **0.5.1** dans `dist/` de ce dépôt (ou une
   release GitHub plus récente, si elle existe). Le dépôt est privé :
   connecte-toi avec le compte qui y a accès.
3. Installe le mod : **Mods → Import** et choisis le `.jar`, ou copie-le dans
   le dossier mods du jeu, puis relance Mindustry.
   - Linux : `~/.local/share/Mindustry/mods/`
   - Windows : `%APPDATA%\Mindustry\mods\`
   - macOS : `~/Library/Application Support/Mindustry/mods/`
   - Steam : tu peux aussi ouvrir le dossier via les propriétés du jeu.
4. Ouvre une mission ou une partie custom. Un marqueur **Colonie IA** reste
   en bas à gauche. La fenêtre externe s’ouvre avec le jeu (réglage
   « Ouvrir avec le jeu »). Un clic sur le marqueur rouvre le panneau en jeu.
   Le pilotage, lui, ne démarre pas tout seul.
5. **Poser** pilote les unités déjà construites. **Gérer** lance la gestion
   hors ligne de la base. **Cœur** est optionnel et reste éteint tant que tu
   ne le presses pas. **Pause** coupe tout, y compris Alpha ou Evoke s’ils
   étaient prêtés.

---

## Gérer la base, et le bouton Cœur

Trois actions, toutes manuelles. Aucune ne s’arme toute seule.

- **Poser** : comme avant. L’IA Java prend les unités déjà présentes (mineurs, éclaireurs, assaut). Elle ne prend jamais Alpha, Beta, Gamma, Evoke, Incite ni Emanate.
- **Gérer** : en partie locale seulement (solo ou hôte). Le mod pose les foreuses sur le bon minerai, avec un écart pour pouvoir agrandir, des convoyeurs courts vers le cœur, l’énergie s’il en faut, une défense tournée vers le point d’apparition, puis une usine. En campagne il respecte l’arbre réel : un bloc verrouillé n’est pas posé, et la recherche est payée avec les ressources du cœur de ce secteur (un coussin de cuivre et de plomb est gardé). Sur Ground Zero, le four à silicium et les usines d’unités restent verrouillés tant que Forêt gelée n’est pas capturée. C’est l’arbre du jeu, pas un oubli.
- **Cœur** : option à part, éteinte par défaut. Sur Serpulo elle prête **Alpha** seulement pour lancer la colonie (miner et poser les premiers blocs plus vite). Dès que le cuivre et le plomb arrivent au cœur et que le presse à graphite et un Duo sont posés — ou qu’une usine tourne déjà — Alpha est rendu. Le panneau l’écrit : « Alpha rendu au joueur. La base de départ est posée. » Un second clic sur **Cœur**, ou **Pause**, le rend tout de suite. Sans ce bouton, Alpha n’est jamais piloté. Beta et Gamma ne le sont jamais.
- Sur Erekir, **Cœur** prête **Evoke** de la même façon, le temps de miner et de poser les premiers blocs, puis le rend. L’économie Erekir (foreuse à plasma, évents, conduits) n’est pas construite toute seule : le minerai de départ ne se transporte pas comme le cuivre de Serpulo. Incite et Emanate ne sont pas pilotés.

**Pause** arrête le pilotage et rend le cœur pendant la pause. **Activer** reprend.

Jusqu’où ça joue seul, sur une carte Serpulo où le silicium et l’usine aérienne sont déjà disponibles : foreuses de cuivre et de plomb, flux courts jusqu’au cœur, four à silicium alimenté (charbon et sable séparés), deux générateurs à combustion et un nœud électrique, deux Duos vers les vagues, une usine aérienne réglée sur Flare qui sort une unité. Le presse à graphite est posé et alimenté en charbon ; son graphite n’est pas envoyé sur les lignes de charbon, pour ne pas les boucher et couper l’énergie. En campagne, après une capture, le mod tente le secteur Serpulo voisin le plus calme s’il est débloqué et pas encore pris. Erekir n’est pas enchaîné. Si le passage au secteur suivant échoue, le panneau le dit et la partie reste sur le secteur pris.

---

## Quelle planète ?

### Serpulo — campagne vanilla et solo

Mode recommandé pour commencer. En solo, l’IA Java pilote tes unités dès
que tu poses la colonie. Les Micro Processor et Memory Cell restent utiles
si tu veux aussi le schéma mlog (serveur distant, ou superviseur Python).

Déblocages toujours dans l’arbre Serpulo (Graphite Press → Silicon Smelter
→ Micro Processor → Switch → Message → Memory Cell). `ucontrol` / `ubind`
sont autorisés en campagne tant que `logicUnitControl` est vrai (défaut v8).

### Erekir — IA Java en solo, pas le schéma processeurs en campagne

En **partie locale**, **Poser** active l’IA Java sur Elude (éclaireurs hover),
Stell (chars) et Merui (mechs). Evoke n’est piloté que si tu armes **Cœur**,
et seulement le temps du lancement. Incite et Emanate ne le sont jamais.

Les processeurs coûtent toujours du cuivre et du plomb, absents de l’économie
Erekir et de son arbre de recherche. En campagne vanilla le chemin mlog n’est
pas une option viable. En v160.8, `hiddenBuildItems` a disparu du moteur ;
`environmentBuildable()` se base sur `shownPlanets`. Dans nos tests sur
*The Onset* (bac à sable), `processorsBuildable` est resté faux : le bouton
prend donc l’IA Java, ce qui est le comportement voulu.

Le brouillard (`fog`) et `onlyDepositCore` restent typiques de la campagne
Erekir. En solo l’IA voit le monde local (pas de client distant).

### Serveurs publics Erekir

L’IA Java **ne tourne pas** si tu es simple client sur un serveur distant.
Aucun serveur public Erekir n’a pu être **vérifié** (règles live : cuivre /
plomb / silicium disponibles + `logicUnitControl`) au 22 novembre 2026.
La liste officielle v8 (https://github.com/Anuken/MindustryServerList/blob/master/servers_v8.json)
donne seulement des noms et des adresses, pas les règles. Des réseaux comme
XCore (HexedCore, https://x-core.org/en) font du PvP type Hex sur le tech
Erekir (béryllium, Stell…), pas des processeurs Serpulo. Voir le README
pour le détail, sans rien inventer.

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
| Pas de bouton « Colonie IA » | Vérifie que le mod est bien dans Mods, `hidden` et activé, puis relance. Le jeu doit être en **build 160.8**. |
| « Il manque encore : … » | Ouvre l’arbre de recherche Serpulo et débloque les blocs listés. |
| « Pas de place près du cœur » | Dégage un rectangle d’environ 6×4 tuiles à côté du cœur (plus si cœur Bastion). |
| Schéma prêt mais rien ne se construit | Reviens dans une unité constructrice (ou l’Evoke sur Erekir) et clique. |
| La reine ne change pas de posture | Attends quelques secondes après la construction, vérifie que l’écrivain et les deux cellules sont bien posés, et que tu as au moins un Mono/Flare (Serpulo) ou Elude/Stell (Erekir). |
| Message « processeurs injouables » sur Erekir | Normal pour le chemin mlog. En solo, le bouton active l'IA Java (Elude / Stell / Merui) : c'est le mode prévu. |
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
