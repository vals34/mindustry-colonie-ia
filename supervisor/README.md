# Superviseur de colonie — pont client + LLM

Objectif : rejoindre un serveur **vanilla existant** comme simple joueur,
garder les scripts mlog (reine / ouvriers), et faire piloter les seuils par
un superviseur externe qui lit un état **structuré** (pas de captures d'écran).

## Composants

| Fichier | Rôle |
|---------|------|
| `PROTOCOL.md` | Carte de `cell2`, checksum, battement `@tick`, défauts sûrs |
| `config_protocol.py` | Même protocole, génération du mlog écrivain, validation < 1000 instructions |
| `supervisor.py` | Sonde `http://127.0.0.1:8742`, règles déterministes, LLM abstrait |
| `client-mod/` | Mod Java **hidden** : API locale GET `/state`, POST `/orders` |
| `tests/` | Tests unitaires du protocole et du repli |

## Lancer le superviseur

```bash
# Sans clé : aucun appel LLM, politique déterministe uniquement
python3 supervisor/supervisor.py --state-file fixtures/state-calm.json

# Avec un client Mindustry qui a chargé colony-bridge.jar (hidden:true)
python3 supervisor/supervisor.py --api http://127.0.0.1:8742
# Dry-run par défaut. Pour pousser le mlog écrivain :
# python3 .../supervisor.py --apply
```

Clé éventuelle : variable d'environnement `COLONY_LLM_API_KEY` (ou `OPENAI_API_KEY`).
Même présente, ce prototype **n'appelle pas** le réseau : l'interface `EnvLLM`
reste un point d'extension. Un JSON de test peut être injecté via
`COLONY_LLM_OVERRIDE`.

Garde-fous : bornes du protocole, raid interdit si le cœur est blessé ou si la
menace ≥ 2, au plus une écriture toutes les 5 s, patches mlog refusés au-delà
de 1000 instructions.

## Mod client

```bash
bash supervisor/client-mod/build.sh
# Copier colony-bridge.jar dans le dossier mods du *client*
# (pas du serveur). hidden:true : absent de ConnectPacket.mods.
```

Écoute uniquement `127.0.0.1:8742` (surcharge : `COLONY_API_PORT`).

## Tests

```bash
python3 -m unittest discover -s /workspace/mindustry/supervisor/tests -v
python3 test/run_tests.py --supervisor
```

Le banc `--supervisor` vérifie que la reine headless lit `cell2` (forçage de
posture, checksum invalide, battement périmé). Il ne remplace pas un essai sur
un vrai client connecté à un serveur public.

## MindustryX / MCP

MindustryX (TinyLake/MindustryX) existe : c'est un client / chargeur QoL
compatible vanilla, pas une API HTTP d'état de jeu ni un pont MCP. Aucun
pont MCP officiel Mindustry n'a été retenu. Ce dépôt implémente son propre
mod `hidden`.
