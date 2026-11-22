#!/usr/bin/env python3
"""Banc de test headless pour la colonie Mindustry (serveur officiel v146)."""

from __future__ import annotations

import json
import os
import pty
import re
import select
import shutil
import signal
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SUPERVISOR = ROOT / "supervisor"
TEST = ROOT / "test"
JAR = TEST / "server-release.jar"
HARNESS = TEST / "js" / "harness.js"
CFG = TEST / "js" / "current_config.json"
RESULTS = TEST / "results"
VARIANTS = TEST / "variants"
MLOG_QUEEN = ROOT / "reine-cerveau.mlog"
MLOG_MINERS = ROOT / "mineurs-mono.mlog"
MLOG_FLARES = ROOT / "essaim-flare.mlog"

ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")


def strip_ansi(s: str) -> str:
    return ANSI.sub("", s)


def load_mlog(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def write_variant(name: str, text: str) -> Path:
    VARIANTS.mkdir(parents=True, exist_ok=True)
    p = VARIANTS / f"{name}.mlog"
    p.write_text(text, encoding="utf-8")
    return p


def miners_with_return_ratio(ratio: float) -> Path:
    src = load_mlog(MLOG_MINERS)
    # Les mineurs lisent retPct depuis cell2 (défaut 100). Pour une variante
    # figée, on impose le pourcentage après lecture / bornes.
    tag = str(int(round(ratio * 100)))
    if ratio >= 0.999:
        return write_variant(f"mineurs-retour-{tag}", src)
    needle = "jump retCap lessThanEq retPct 100\nset retPct 100\nretCap:"
    if needle not in src:
        raise RuntimeError("motif retPct mineur introuvable")
    patched = src.replace(
        needle,
        needle + f"\nset retPct {int(round(ratio * 100))}",
        1,
    )
    return write_variant(f"mineurs-retour-{tag}", patched)


def miners_with_flee_threat(level: int) -> Path:
    src = load_mlog(MLOG_MINERS)
    old = "jump flee equal threat 3"
    if old not in src:
        raise RuntimeError("motif de fuite mineur introuvable")
    new = src.replace(old, f"jump flee equal threat {level}", 1)
    return write_variant(f"mineurs-fuite-{level}", new)


def queen_with_wait(seconds: float) -> Path:
    src = load_mlog(MLOG_QUEEN)
    marker = "write needHealers cell1 9\nend"
    if marker not in src:
        raise RuntimeError("fin de boucle reine introuvable")
    if seconds <= 0:
        new = src
        tag = "0"
    else:
        new = src.replace(
            marker,
            f"write needHealers cell1 9\nwait {seconds}\nend",
            1,
        )
        tag = str(seconds).replace(".", "p")
    return write_variant(f"reine-wait-{tag}", new)


def flares_with_constants(local: int, guard: int, name: str) -> Path:
    src = load_mlog(MLOG_FLARES)
    src = src.replace("jump noLocal greaterThan ld 14", f"jump noLocal greaterThan ld {local}")
    src = src.replace("jump defend lessThan home 30", f"jump defend lessThan home {guard}")
    return write_variant(name, src)



def config_seed(cfg, heartbeat: int = 0, enabled: int = 1, **overrides) -> dict:
    """Prépare un dict adresse->valeur pour cfg.seedConfig (cell2)."""
    sys.path.insert(0, str(ROOT / "supervisor"))
    from config_protocol import ColonyConfig  # type: ignore
    c = ColonyConfig.from_mapping(overrides, clamp=False)
    mem = c.to_memory(heartbeat=heartbeat, enabled=enabled)
    return {str(k): v for k, v in mem.items()}


def writer_mlog(**overrides) -> Path:
    sys.path.insert(0, str(ROOT / "supervisor"))
    from config_protocol import ColonyConfig, generate_writer_mlog  # type: ignore
    c = ColonyConfig.from_mapping(overrides, clamp=False)
    src = generate_writer_mlog(c, heartbeat="@tick")
    return write_variant("config-writer", src)


class Server:
    def __init__(self, log_path: Path):
        self.log_path = log_path
        self.master = None
        self.pid = None
        self.buf = ""
        self.raw = ""

    def start(self) -> None:
        master, slave = pty.openpty()
        pid = os.fork()
        if pid == 0:
            os.setsid()
            os.dup2(slave, 0)
            os.dup2(slave, 1)
            os.dup2(slave, 2)
            if slave != 0:
                os.close(slave)
            os.close(master)
            os.chdir(str(TEST))
            os.execvp("java", ["java", "-jar", str(JAR)])
        os.close(slave)
        self.master = master
        self.pid = pid
        self._wait_for("for help", timeout=25)

    def _read_available(self, timeout: float = 0.2) -> str:
        got = ""
        end = time.time() + timeout
        while time.time() < end:
            r, _, _ = select.select([self.master], [], [], max(0, end - time.time()))
            if not r:
                break
            try:
                chunk = os.read(self.master, 65536)
            except OSError:
                break
            if not chunk:
                break
            text = chunk.decode("utf-8", "replace")
            self.raw += text
            plain = strip_ansi(text)
            self.buf += plain
            got += plain
            end = time.time() + 0.05
        return got

    def _wait_for(self, token: str, timeout: float) -> str:
        deadline = time.time() + timeout
        while time.time() < deadline:
            self._read_available(0.3)
            if token in self.buf:
                return self.buf
        raise TimeoutError(f"attente de {token!r} expirée ({timeout}s). Queue:\n{self.buf[-2000:]}")

    def send(self, line: str) -> None:
        os.write(self.master, (line + "\n").encode("utf-8"))

    def js_load_harness(self) -> str:
        # Évalue le harnais (qui lit current_config.json et démarre le test).
        harness = str(HARNESS).replace("\\", "/")
        cmd = (
            "js Vars.mods.getScripts().runConsole("
            "new java.lang.String(java.nio.file.Files.readAllBytes("
            f"java.nio.file.Paths.get({harness!r})),"
            " java.nio.charset.StandardCharsets.UTF_8))"
        )
        before = len(self.buf)
        self.send(cmd)
        # Le harnais imprime TEST_STARTED ou une exception Rhino.
        deadline = time.time() + 30
        while time.time() < deadline:
            self._read_available(0.3)
            tail = self.buf[before:]
            if "TEST_STARTED" in tail or "TEST_DONE" in tail:
                return tail
            if "Exception" in tail and "TEST_STARTED" not in tail:
                # laisser un peu arriver
                self._read_available(0.5)
                return self.buf[before:]
        return self.buf[before:]

    def stop(self) -> None:
        try:
            if self.pid:
                self.send("exit")
                time.sleep(0.4)
        except Exception:
            pass
        if self.pid:
            try:
                os.kill(self.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            try:
                os.waitpid(self.pid, 0)
            except ChildProcessError:
                pass
        if self.master is not None:
            try:
                os.close(self.master)
            except OSError:
                pass
        self.log_path.parent.mkdir(parents=True, exist_ok=True)
        self.log_path.write_text(strip_ansi(self.raw), encoding="utf-8")


def run_one(cfg: dict, wall_timeout: float) -> dict:
    RESULTS.mkdir(parents=True, exist_ok=True)
    started = RESULTS / "current.started"
    done = RESULTS / "current.done"
    out = Path(cfg["outFile"])
    for p in (started, done, out):
        if p.exists():
            p.unlink()
    CFG.write_text(json.dumps(cfg, indent=2), encoding="utf-8")
    log_path = RESULTS / f"{cfg['name']}.console.log"
    server = Server(log_path)
    meta = {"name": cfg["name"], "ok": False, "error": None, "console_tail": ""}
    try:
        server.start()
        boot = server.js_load_harness()
        meta["boot"] = boot[-4000:]
        if "TEST_STARTED" not in boot and "TEST_DONE" not in boot:
            meta["error"] = "le harnais n'a pas démarré"
            meta["console_tail"] = strip_ansi(server.buf[-4000:])
            return meta
        deadline = time.time() + wall_timeout
        while time.time() < deadline:
            server._read_available(0.4)
            if done.exists():
                break
        else:
            meta["error"] = f"timeout {wall_timeout}s sans fichier done"
            meta["console_tail"] = strip_ansi(server.buf[-4000:])
            return meta
        if not out.exists():
            meta["error"] = "fichier résultats absent"
            meta["console_tail"] = strip_ansi(server.buf[-4000:])
            return meta
        report = json.loads(out.read_text(encoding="utf-8"))
        report["_run"] = {"ok": True, "log": str(log_path)}
        return report
    except Exception as e:
        meta["error"] = f"{type(e).__name__}: {e}"
        meta["console_tail"] = strip_ansi(server.buf[-4000:]) if server.buf else ""
        return meta
    finally:
        server.stop()


def base_cfg(name: str, max_ticks: int, **kw) -> dict:
    cfg = {
        "name": name,
        "outFile": str(RESULTS / f"{name}.json"),
        "queenPath": str(MLOG_QUEEN),
        "minersPath": str(MLOG_MINERS),
        "flaresPath": str(MLOG_FLARES),
        "maxTicks": max_ticks,
        "sampleEvery": 60,
        "monos": 8,
        "flares": 8,
    }
    cfg.update(kw)
    return cfg


def enrich(report: dict) -> dict:
    """Ajoute débits et temps de réaction à partir des séries déjà mesurées."""
    if not report.get("last"):
        return report
    last = report["last"]
    first = report.get("first") or {}
    ticks = float(report.get("ticks") or last.get("tick") or 0)
    seconds = ticks / 60.0
    minutes = seconds / 60.0 if seconds else 0
    mined = report.get("mined") or {}
    rates = {
        "seconds": round(seconds, 2),
        "copperPerMin": (mined.get("copper") or 0) / minutes if minutes else 0,
        "leadPerMin": (mined.get("lead") or 0) / minutes if minutes else 0,
        "totalPerMin": (mined.get("total") or 0) / minutes if minutes else 0,
        "monos": (first.get("units") or {}).get("mono"),
        "flares": (first.get("units") or {}).get("flare"),
    }
    # items encore portés à la fin (Mono)
    in_transit = 0
    for u in last.get("unitsSample") or []:
        if u.get("type") == "mono":
            in_transit += int(u.get("items") or 0)
    rates["monoItemsInTransit"] = in_transit

    def first_tick(pred):
        for snap in report.get("series") or []:
            if pred(snap):
                return snap.get("tick")
        return None

    t_threat = first_tick(lambda s: (s.get("memory") or {}).get("threat", 0) >= 1)
    t_stance_def = first_tick(lambda s: (s.get("memory") or {}).get("stance") == 1)
    t_contact = first_tick(lambda s: (s.get("memory") or {}).get("contacts", 0) >= 1)
    t_kill = first_tick(lambda s: (s.get("killedByUs") or 0) > 0 or (s.get("lost") or {}).get("enemy", 0) > 0)
    t_core_dmg = first_tick(lambda s: (first.get("coreHealth") or 0) - (s.get("coreHealth") or 0) >= 1)
    react = {
        "detectThreatTicks": t_threat,
        "detectThreatSec": None if t_threat is None else round(t_threat / 60.0, 3),
        "stanceDefendTicks": t_stance_def,
        "stanceDefendSec": None if t_stance_def is None else round(t_stance_def / 60.0, 3),
        "firstContactTicks": t_contact,
        "firstContactSec": None if t_contact is None else round(t_contact / 60.0, 3),
        "firstEnemyLossTicks": t_kill,
        "firstEnemyLossSec": None if t_kill is None else round(t_kill / 60.0, 3),
        "firstCoreDamageTicks": t_core_dmg,
        "firstCoreDamageSec": None if t_core_dmg is None else round(t_core_dmg / 60.0, 3),
        "sampleEvery": None,
    }
    series = report.get("series") or []
    if len(series) >= 2:
        react["sampleEvery"] = (series[1].get("tick") or 0) - (series[0].get("tick") or 0)
    report["rates"] = rates
    report["reaction"] = react
    return report


def summarize(report: dict) -> str:
    if not report.get("mined") and not report.get("compile"):
        return f"ECHEC {report.get('name')}: {report.get('error')}"
    report = enrich(report)
    mined = report.get("mined", {})
    last = report.get("last", {})
    mem = last.get("memory", {})
    rates = report.get("rates") or {}
    react = report.get("reaction") or {}
    extra = ""
    if rates.get("seconds"):
        extra += f" débit cuivre={rates['copperPerMin']:.1f}/min plomb={rates['leadPerMin']:.1f}/min"
    if react.get("detectThreatSec") is not None:
        extra += f" réaction menace={react['detectThreatSec']}s posture={react.get('stanceDefendSec')}s"
    return (
        f"{report.get('name')}: ticks={report.get('ticks')} "
        f"cuivre+={mined.get('copper')} plomb+={mined.get('lead')} "
        f"PV coeur perdu={report.get('coreHealthLost')} "
        f"unités perdues={report.get('unitsLostSharded')} ennemis perdus={report.get('enemiesLost')} "
        f"posture={mem.get('stance')} menace={mem.get('threat')} proto={mem.get('proto')} "
        f"contacts={mem.get('contacts')}{extra} compile reine={report.get('compile', {}).get('queen')}"
    )


def main() -> int:
    RESULTS.mkdir(parents=True, exist_ok=True)
    VARIANTS.mkdir(parents=True, exist_ok=True)
    quick = "--quick" in sys.argv
    supervisor_only = "--supervisor" in sys.argv
    economy_ticks = 1200 if quick else 5400  # 20s vs 90s
    combat_ticks = 900 if quick else 3600
    edge_ticks = 300 if quick else 900
    # marge murale : ticks/60 + boot + 20s
    def wall(ticks: int) -> float:
        return ticks / 60.0 + 45.0

    reports = []

    # --- Compilation + économie de référence ---
    tests = []

    tests.append((
        "econ-baseline",
        base_cfg("econ-baseline", economy_ticks),
        wall(economy_ticks),
    ))

    # Variantes de retour des mineurs
    for ratio, label in ((1.0, "econ-retour-100"), (0.75, "econ-retour-75"), (0.5, "econ-retour-50")):
        p = miners_with_return_ratio(ratio)
        tests.append((
            label,
            base_cfg(label, economy_ticks, minersPath=str(p), flares=0),
            wall(economy_ticks),
        ))

    # Fréquence de balayage de la reine (interruption des Mono)
    for wait, label in ((0.0, "econ-reine-wait-0"), (0.5, "econ-reine-wait-0p5"), (1.0, "econ-reine-wait-1")):
        p = queen_with_wait(wait)
        tests.append((
            label,
            base_cfg(label, economy_ticks, queenPath=str(p), flares=0),
            wall(economy_ticks),
        ))

    # Cas limites (courts)
    tests.append((
        "edge-compile-no-units",
        base_cfg("edge-compile-no-units", edge_ticks, noUnits=True, monos=0, flares=0),
        wall(edge_ticks),
    ))
    tests.append((
        "edge-no-turrets",
        base_cfg("edge-no-turrets", edge_ticks, noTurrets=True, monos=2, flares=4),
        wall(edge_ticks),
    ))
    tests.append((
        "edge-no-power",
        base_cfg("edge-no-power", edge_ticks, noPower=True, monos=2, flares=2),
        wall(edge_ticks),
    ))
    tests.append((
        "edge-full-inventory",
        base_cfg("edge-full-inventory", edge_ticks, fullInventoryMono=True, monos=0, flares=0),
        wall(edge_ticks),
    ))

    # Combat / FFA
    ffa_enemies = {
        "cruxDaggers": 4,
        "cruxFlares": 2,
        "cruxX": 55,
        "cruxY": 55,
        "blueFlares": 4,
        "blueX": 70,
        "blueY": 30,
        "blueHealth": 0.3,
        "greenDaggers": 3,
        "greenX": 49,
        "greenY": 40,
    }
    tests.append((
        "ffa-baseline",
        base_cfg(
            "ffa-baseline",
            combat_ticks,
            seedItems={"silicon": 300},
            enemies=ffa_enemies,
        ),
        wall(combat_ticks),
    ))

    for local, guard, label in (
        (8, 30, "ffa-essaim-local8-garde30"),
        (20, 30, "ffa-essaim-local20-garde30"),
        (14, 20, "ffa-essaim-local14-garde20"),
    ):
        p = flares_with_constants(local, guard, f"essaim-{label}")
        tests.append((
            label,
            base_cfg(
                label,
                combat_ticks,
                flaresPath=str(p),
                seedItems={"silicon": 300},
                enemies=ffa_enemies,
            ),
            wall(combat_ticks),
        ))

    # Défense rapprochée (menace critique)
    tests.append((
        "defense-proche",
        base_cfg(
            "defense-proche",
            combat_ticks,
            enemies={
                "cruxDaggers": 5,
                "cruxFlares": 0,
                "cruxX": 45,
                "cruxY": 46,
                "blueFlares": 0,
                "blueX": 80,
                "blueY": 80,
                "greenDaggers": 0,
                "greenX": 80,
                "greenY": 80,
            },
        ),
        wall(combat_ticks),
    ))

    # Lecture de la cellule de config (superviseur) — tests courts
    writer = writer_mlog(thr_cu=2000, thr_pb=2000, stance_force=1, ret_pct=75, generation=1)
    seed_ok = config_seed(None, heartbeat=0, enabled=1, thr_cu=2000, thr_pb=2000, stance_force=1, ret_pct=75, generation=2)
    tests.append((
        "config-seed-force-defend",
        base_cfg(
            "config-seed-force-defend",
            360,
            seedConfig=seed_ok,
            seedItems={"copper": 1000, "lead": 1000, "silicon": 400},
            monos=0,
            flares=0,
            noUnits=True,
        ),
        wall(360),
    ))
    tests.append((
        "config-force-defend",
        base_cfg(
            "config-force-defend",
            360,  # 6 s : assez pour plusieurs cycles reine
            writerPath=str(writer),
            seedItems={"copper": 1000, "lead": 1000, "silicon": 400},
            monos=0,
            flares=0,
            noUnits=True,
        ),
        wall(360),
    ))
    bad = config_seed(None, heartbeat=0, enabled=1, thr_cu=2000, thr_pb=2000, stance_force=1)
    # corrompre le checksum tout en laissant version=3 et enabled=1
    bad["2"] = int(bad["2"]) + 99
    tests.append((
        "config-invalid-defaults",
        base_cfg(
            "config-invalid-defaults",
            360,
            seedConfig=bad,
            seedItems={"copper": 1000, "lead": 1000, "silicon": 400},
            monos=0,
            flares=0,
            noUnits=True,
        ),
        wall(360),
    ))
    stale = config_seed(None, heartbeat=-10000, enabled=1, thr_cu=2000, stance_force=1)
    tests.append((
        "config-stale-defaults",
        base_cfg(
            "config-stale-defaults",
            360,
            seedConfig=stale,
            seedItems={"copper": 1000, "lead": 1000, "silicon": 400},
            monos=0,
            flares=0,
            noUnits=True,
        ),
        wall(360),
    ))

    if supervisor_only:
        keep = {"config-seed-force-defend", "config-seed-force-defend", "config-force-defend", "config-invalid-defaults", "config-stale-defaults"}
        tests = [t for t in tests if t[0] in keep]
    elif quick:
        # Sous-ensemble pour un tour de débogage.
        keep = {"econ-baseline", "edge-compile-no-units", "edge-no-power", "ffa-baseline",
                "config-seed-force-defend", "config-force-defend", "config-invalid-defaults", "config-stale-defaults"}
        tests = [t for t in tests if t[0] in keep]

    summary = []
    for name, cfg, timeout in tests:
        print(f"\n===== RUN {name} (timeout {timeout:.0f}s) =====", flush=True)
        report = run_one(cfg, timeout)
        if report.get("last"):
            enrich(report)
            outp = Path(cfg["outFile"])
            try:
                outp.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
            except Exception:
                pass
        reports.append(report)
        line = summarize(report)
        print(line, flush=True)
        summary.append({"name": name, "summary": line, "report_ok": "mined" in report, "error": report.get("error")})

    index = {
        "server": "Mindustry 7 official build 146 (server-release.jar)",
        "java": os.popen("java -version 2>&1").read().strip(),
        "quick": quick,
        "tests": summary,
        "files": [str(RESULTS / f"{t[0]}.json") for t in tests],
    }
    (RESULTS / "index.json").write_text(json.dumps(index, indent=2, ensure_ascii=False), encoding="utf-8")
    print("\n===== INDEX écrit dans", RESULTS / "index.json", "=====")
    return 0


if __name__ == "__main__":
    sys.exit(main())
