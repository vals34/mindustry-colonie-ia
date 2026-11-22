#!/usr/bin/env python3
"""Superviseur colonie : sondage de l'API locale, règles déterministes, LLM optionnel.

Ne contacte aucun fournisseur LLM tant que COLONY_LLM_API_KEY (ou OPENAI_API_KEY)
n'est pas défini. Même avec une clé, l'interface est abstraite et le transport
réseau n'est pas appelé par défaut (dry-run) : passer --apply pour POST /orders.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Protocol

sys.path.insert(0, str(Path(__file__).resolve().parent))

from config_protocol import (  # noqa: E402
    DEFAULT_MIN_WRITE_INTERVAL_S,
    ColonyConfig,
    ProtocolError,
    generate_writer_mlog,
    validate_mlog_patch,
)

DEFAULT_API = "http://127.0.0.1:8742"


class LLMClient(Protocol):
    def propose(self, state: dict[str, Any], current: ColonyConfig) -> ColonyConfig: ...


class NullLLM:
    """Pas de clé, ou appel volontairement désactivé."""

    def propose(self, state: dict[str, Any], current: ColonyConfig) -> ColonyConfig:
        return current


class EnvLLM:
    """Interface abstraite. N'effectue aucun appel réseau dans ce prototype.

    Un adaptateur réel peut remplacer `propose` plus tard. Ici on refuse
    silencieusement d'appeler un fournisseur, même si une clé est présente,
    pour éviter tout coût et toute fuite : la politique retenue reste le
    repli déterministe, éventuellement fusionné avec un JSON déjà fourni
    (variable COLONY_LLM_OVERRIDE, usage de test).
    """

    def __init__(self, api_key: str, model: str | None = None) -> None:
        self.api_key = api_key
        self.model = model or os.environ.get("COLONY_LLM_MODEL", "unspecified")

    def propose(self, state: dict[str, Any], current: ColonyConfig) -> ColonyConfig:
        override = os.environ.get("COLONY_LLM_OVERRIDE")
        if not override:
            return current
        raw = json.loads(override)
        merged = current.to_json()
        merged.update({k: v for k, v in raw.items() if k in merged or k in current.__dict__})
        return ColonyConfig.from_mapping(merged, clamp=True)


def make_llm() -> tuple[LLMClient, str]:
    key = os.environ.get("COLONY_LLM_API_KEY") or os.environ.get("OPENAI_API_KEY")
    if not key:
        return NullLLM(), "null (pas de clé, aucun appel)"
    return EnvLLM(key), "abstrait (clé présente, pas d'appel réseau par défaut)"


def fallback_rules(state: dict[str, Any], base: ColonyConfig | None = None) -> ColonyConfig:
    """Politique déterministe sûre, utilisée avec ou sans LLM."""
    cfg = ColonyConfig() if base is None else ColonyConfig.from_mapping(base.to_json(), clamp=True)
    core = state.get("core") or {}
    stocks = state.get("stocks") or {}
    colony = state.get("colony") or {}
    threats = state.get("threats") or {}

    copper = _num(stocks.get("copper", core.get("copper", 0)))
    lead = _num(stocks.get("lead", core.get("lead", 0)))
    silicon = _num(stocks.get("silicon", core.get("silicon", 0)))
    hp = _num(core.get("health", 0))
    max_hp = _num(core.get("maxHealth", 0)) or 1
    hp_frac = hp / max_hp if hp else _num(core.get("healthFrac", 1.0))
    threat = int(_num(colony.get("threat", threats.get("level", 0))))
    nearest = _num(colony.get("nearestDist", threats.get("nearestDist", 999)))
    best_ratio = _num(colony.get("bestRatio", 100))
    contacts = int(_num(colony.get("contacts", threats.get("contacts", 0))))

    # Défense prioritaire si le cœur est touché ou si un assaut est déjà signalé.
    if hp_frac < 0.85 or threat >= 2 or nearest <= cfg.thr_near:
        cfg.stance_force = 1
        cfg.ret_pct = min(cfg.ret_pct, 50)
    elif threat >= 1 or contacts > 0:
        cfg.stance_force = -1
        cfg.ret_pct = min(cfg.ret_pct, 75)
    else:
        cfg.stance_force = -1

    # Toujours miner tant que les stocks sont bas (ne pas attendre 500).
    if copper < 200:
        cfg.thr_cu = max(cfg.thr_cu, 400)
    if lead < 200:
        cfg.thr_pb = max(cfg.thr_pb, 400)

    # Raid seulement si le repli défensif n'a pas forcé la posture, stocks OK,
    # et cible déjà affaiblie (laisser les rivaux s'étriper).
    if cfg.stance_force != 1 and threat < 2 and copper >= cfg.raid_cu and silicon >= cfg.raid_si:
        if 0 < best_ratio < cfg.raid_ratio:
            cfg.stance_force = 2
        else:
            cfg.stance_force = -1

    return cfg.clamp()


def _num(v: Any) -> float:
    try:
        return float(v)
    except (TypeError, ValueError):
        return 0.0


@dataclass
class WriteGuard:
    min_interval_s: float = DEFAULT_MIN_WRITE_INTERVAL_S
    last_write: float = 0.0
    last_signature: tuple | None = None

    def allow(self, cfg: ColonyConfig, now: float | None = None) -> tuple[bool, str]:
        t = time.time() if now is None else now
        sig = (
            cfg.thr_cu,
            cfg.thr_pb,
            cfg.raid_cu,
            cfg.raid_si,
            cfg.raid_ratio,
            cfg.thr_far,
            cfg.thr_near,
            cfg.hyst,
            cfg.ret_pct,
            cfg.stance_force,
        )
        if self.last_signature == sig and (t - self.last_write) < max(self.min_interval_s, 30):
            return False, "inchangé (pas de nouvel envoi)"
        if t - self.last_write < self.min_interval_s:
            return False, f"fréquence limitée ({self.min_interval_s}s)"
        return True, "ok"

    def mark(self, cfg: ColonyConfig, now: float | None = None) -> None:
        self.last_write = time.time() if now is None else now
        self.last_signature = (
            cfg.thr_cu,
            cfg.thr_pb,
            cfg.raid_cu,
            cfg.raid_si,
            cfg.raid_ratio,
            cfg.thr_far,
            cfg.thr_near,
            cfg.hyst,
            cfg.ret_pct,
            cfg.stance_force,
        )


def http_get_json(url: str, timeout: float = 3.0) -> dict[str, Any]:
    req = urllib.request.Request(url, headers={"Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def http_post_json(url: str, payload: dict[str, Any], timeout: float = 5.0) -> dict[str, Any]:
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        method="POST",
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def decide(state: dict[str, Any], llm: LLMClient) -> tuple[ColonyConfig, str]:
    base = fallback_rules(state)
    proposed = llm.propose(state, base)
    # Le LLM ne peut pas outrepasser les bornes ; on re-clamp et on refuse
    # une posture raid si le cœur est déjà en danger.
    cfg = proposed.clamp()
    core = state.get("core") or {}
    hp = _num(core.get("health", 0))
    max_hp = _num(core.get("maxHealth", 0)) or 1
    hp_frac = hp / max_hp if hp else _num(core.get("healthFrac", 1.0))
    threat = int(_num((state.get("colony") or {}).get("threat", 0)))
    if (hp_frac < 0.85 or threat >= 2) and cfg.stance_force == 2:
        cfg.stance_force = 1
        cfg.ret_pct = min(cfg.ret_pct, 50)
        return cfg.clamp(), "garde-fou : raid interdit sous menace, défense forcée"
    return cfg, "ok"


def run_once(api: str, apply: bool, llm: LLMClient, guard: WriteGuard, generation: int) -> dict[str, Any]:
    state = http_get_json(api.rstrip("/") + "/state")
    cfg, note = decide(state, llm)
    cfg.generation = generation
    writer = generate_writer_mlog(cfg)
    n_instr = validate_mlog_patch(writer)
    allowed, why = guard.allow(cfg)
    result: dict[str, Any] = {
        "ok": True,
        "apply": apply,
        "llm": type(llm).__name__,
        "note": note,
        "write": why,
        "instructions": n_instr,
        "config": cfg.to_json(),
        "writer_preview": writer,
    }
    if not allowed:
        result["ok"] = True
        result["pushed"] = False
        return result
    if apply:
        try:
            posted = http_post_json(
                api.rstrip("/") + "/orders",
                {"code": writer, "config": cfg.to_json(), "source": "supervisor"},
            )
            result["posted"] = posted
            result["pushed"] = bool(posted.get("ok", False))
            if result["pushed"]:
                guard.mark(cfg)
        except urllib.error.URLError as exc:
            result["ok"] = False
            result["pushed"] = False
            result["error"] = str(exc)
    else:
        result["pushed"] = False
        result["dry_run"] = True
        guard.mark(cfg)
    return result


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Superviseur LLM / déterministe de la colonie")
    parser.add_argument("--api", default=os.environ.get("COLONY_API", DEFAULT_API))
    parser.add_argument("--apply", action="store_true", help="POST /orders (sinon dry-run)")
    parser.add_argument("--loop", action="store_true")
    parser.add_argument("--interval", type=float, default=DEFAULT_MIN_WRITE_INTERVAL_S)
    parser.add_argument("--state-file", type=Path, help="lire un JSON d'état au lieu de l'API (tests)")
    args = parser.parse_args(argv)

    llm, llm_desc = make_llm()
    guard = WriteGuard(min_interval_s=max(args.interval, DEFAULT_MIN_WRITE_INTERVAL_S))
    print(f"# superviseur colonie — LLM={llm_desc} — api={args.api} — apply={args.apply}", flush=True)

    gen = 1
    if args.state_file:
        state = json.loads(args.state_file.read_text())
        cfg, note = decide(state, llm)
        cfg.generation = gen
        writer = generate_writer_mlog(cfg)
        out = {
            "ok": True,
            "note": note,
            "config": cfg.to_json(),
            "instructions": validate_mlog_patch(writer),
            "writer": writer,
        }
        print(json.dumps(out, indent=2, ensure_ascii=False))
        return 0

    while True:
        try:
            result = run_once(args.api, args.apply, llm, guard, gen)
            print(json.dumps({k: v for k, v in result.items() if k != "writer_preview"}, ensure_ascii=False))
            if result.get("pushed") or result.get("dry_run"):
                gen += 1
        except Exception as exc:  # noqa: BLE001 — journaliser et continuer en boucle
            print(json.dumps({"ok": False, "error": str(exc)}), flush=True)
            if not args.loop:
                return 1
        if not args.loop:
            return 0 if result.get("ok") else 1
        time.sleep(max(args.interval, DEFAULT_MIN_WRITE_INTERVAL_S))


if __name__ == "__main__":
    raise SystemExit(main())
