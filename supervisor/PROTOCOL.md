# Protocole de la cellule de configuration (`cell2`) — v3

Deuxième Memory Cell, distincte de `cell1` (état de la colonie). La reine et
les mineurs la lisent ; un processeur **écrivain** dédié (commentaire
`# colony-config-writer`) y écrit, après qu'un client a reconfiguré ce
processeur via `Call.tileConfig` (voir faisabilité dans la Page).

Capacité : 64 cases. Version magique : **3**.

| Adresse | Signal | Défaut sûr | Bornes |
|---------|--------|------------|--------|
| 0 | version / magique | 0 (absent) | doit être 3 |
| 1 | battement superviseur (`@tick` au moment de l'écriture) | 0 | périmé si `@tick - hb > 3600` (60 s) |
| 2 | checksum | 0 | `thrCu+thrPb+raidCu+raidSi+raidRatio+thrFar+thrNear+retPct` |
| 3 | actif | 0 | 1 = consignes valides |
| 4 | seuil mineurs cuivre | 500 | 0–10000 |
| 5 | seuil mineurs plomb | 500 | 0–10000 |
| 6 | cuivre min. pour un raid | 400 | 0–10000 |
| 7 | silicium min. pour un raid | 200 | 0–10000 |
| 8 | ratio de vie max d'une cible de raid (%) | 60 | 1–100 |
| 9 | distance (tuiles) entrée menace 2 | 40 | 1–200 |
| 10 | distance entrée menace 3 | 20 | 1–200, typiquement ≤ 9 |
| 11 | hystérésis (ticks) — lu, pas encore appliqué par la reine v2 | 0 | 0–3600 |
| 12 | retour mineur (% de la capacité) | 100 | 1–100 |
| 13 | pause colonie (bouton Activer/Désactiver) | 0 | 0 = marche, 1 = relâche les unités |
| 14 | forçage de posture : -1 auto, 0 exp., 1 déf., 2 raid | -1 | -1, 0, 1 ou 2 |
| 15 | génération / séquence (diagnostique) | 0 | |
| 16–63 | réservés | 0 | |

Si la version n'est pas 3, si le flag actif n'est pas 1, si le battement est
périmé, si le checksum est faux, ou si une borne est violée, la reine **ignore**
la cellule et retombe sur les défauts 500 / 400 / 200 / 60 / 40 / 20 / 100 %.

Le battement utilise `@tick` (et non `@time`, qui est en millisecondes : `state.tick / 60 * 1000`, GlobalVars.update). Une fenêtre de 3600 sur `@time` ne ferait que 3,6 s, plus courte que l'intervalle d'écriture.

Le checksum ne couvre pas le battement ni le forçage de posture, pour pouvoir
rafraîchir le tampon sans recalculer toute la politique, et pour forcer une
posture d'urgence sans toucher aux autres champs — en pratique l'écrivain
réécrit toujours l'ensemble et le checksum.

## Canal d'écriture retenu

On ne peut pas `configure` une Memory Cell (aucun handler dans `MemoryBlock`).
On reconfigure un Logic / Micro Processor déjà lié à `cell2`, avec un programme
court `set` / `write` / `end`. Le serveur exécute ce code, qui écrit `cell2`.
La reine lit `cell2` au cycle suivant.

Coût : un paquet fiable `tileConfig` (code compressé, typiquement quelques
centaines d'octets). Limite vanilla : `interactRateLimit` = 25 actions / 6 s
(`Administration.java`), expulsion à 60. Viser au plus une écriture toutes
les 5 s.


Les noms `cell1` / `cell2` sont locaux à chaque processeur, dans l'ordre des
liens vers des Memory Cells. La reine et les mineurs doivent lier d'abord la
cellule d'état (`cell1`) puis la cellule de config (`cell2`). L'écrivain doit
aussi lier les deux dans le même ordre (il n'écrit que `cell2`) : s'il n'était
lié qu'à la cellule de config, Mindustry l'appellerait `cell1` et le programme
`write v cell2 …` n'écrirait rien.
