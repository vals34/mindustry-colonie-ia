#!/usr/bin/env python3
"""Tests de bout en bout Mindustry official 160.8 + colony-bridge 0.3.0.

Cas :
  - Serpulo sandbox (client 160.8, Xvfb) : IA Java + schéma mlog + POST /orders
  - Erekir Onset sandbox : IA Java, unités pilotes, métriques
  - Optionnel : serveur 160.8 + client 160.8 (phase 4 /orders distant)

Variables :
  MINDUSTRY_CLIENT_JAR  (défaut /tmp/mindustry-160.8/Mindustry.jar)
  MINDUSTRY_SERVER_JAR  (défaut test/server-160.8.jar ou /tmp/mindustry-160.8/server-release.jar)
  DISPLAY               (défaut :3)
"""
from __future__ import annotations

import json
import os
import signal
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEST = ROOT / "test"
sys.path.insert(0, str(ROOT / "supervisor"))
try:
    from config_protocol import ColonyConfig, generate_writer_mlog
except Exception:  # pragma: no cover
    ColonyConfig = None  # type: ignore
    generate_writer_mlog = None  # type: ignore
RESULTS = TEST / "results"
DEFAULT_CLIENT = Path(os.environ.get("MINDUSTRY_CLIENT_JAR", "/tmp/mindustry-160.8/Mindustry.jar"))
DEFAULT_SERVER = Path(
    os.environ.get(
        "MINDUSTRY_SERVER_JAR",
        str(TEST / "server-160.8.jar") if (TEST / "server-160.8.jar").is_file() else "/tmp/mindustry-160.8/server-release.jar",
    )
)
DISPLAY = os.environ.get("DISPLAY", ":3")
API = os.environ.get("COLONY_API", "http://127.0.0.1:8742")


def http_get(path: str, timeout: float = 3.0) -> dict:
    req = urllib.request.Request(API.rstrip("/") + path, headers={"Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def http_post(path: str, payload: dict | None = None, timeout: float = 12.0) -> dict:
    data = json.dumps(payload or {}).encode("utf-8")
    req = urllib.request.Request(
        API.rstrip("/") + path,
        data=data,
        method="POST",
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def start_xvfb(display: str) -> subprocess.Popen | None:
    if subprocess.call(["xset", "-display", display, "q"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) == 0:
        return None
    proc = subprocess.Popen(
        ["Xvfb", display, "-screen", "0", "1280x720x24", "-ac", "-nolisten", "tcp"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    time.sleep(0.4)
    if proc.poll() is not None:
        err = proc.stderr.read().decode("utf-8", "replace") if proc.stderr else ""
        raise RuntimeError(f"Xvfb a quitté : {err}")
    return proc


def stop_proc(proc: subprocess.Popen | None) -> None:
    if proc is None:
        return
    try:
        os.killpg(proc.pid, signal.SIGTERM)
    except (ProcessLookupError, PermissionError, OSError):
        try:
            proc.terminate()
        except Exception:
            pass
    try:
        proc.wait(timeout=8)
    except Exception:
        try:
            os.killpg(proc.pid, signal.SIGKILL)
        except Exception:
            pass
    log = getattr(proc, "_log", None)
    if log:
        try:
            log.close()
        except Exception:
            pass


def start_client(jar: Path, home: Path, autoplay: str, logfile: Path, extra_env: dict | None = None) -> subprocess.Popen:
    data = home / ".local" / "share" / "Mindustry"
    mods = data / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    dest = mods / "colony-bridge.jar"
    dest.write_bytes((ROOT / "dist" / "colony-bridge.jar").read_bytes())
    env = os.environ.copy()
    env["HOME"] = str(home)
    env["XDG_DATA_HOME"] = str(home / ".local" / "share")
    env["DISPLAY"] = DISPLAY
    env["COLONY_API_PORT"] = "8742"
    env["COLONY_AUTOPLAY"] = autoplay
    env["COLONY_TEST_UNLOCK"] = "1"
    env["COLONY_TEST_SPAWN"] = "1"
    env["COLONY_TEST_AI"] = "1"
    env.pop("COLONY_AUTOCONNECT", None)
    env["LIBGL_ALWAYS_SOFTWARE"] = "1"
    env["GALLIUM_DRIVER"] = "llvmpipe"
    env["SDL_AUDIODRIVER"] = "dummy"
    env["ALSOFT_DRIVERS"] = "null"
    env["MESA_GL_VERSION_OVERRIDE"] = "3.3"
    if extra_env:
        env.update(extra_env)
    log = open(logfile, "w", encoding="utf-8")
    proc = subprocess.Popen(
        ["java", "-Xmx1536M", "-Djava.awt.headless=false", "-jar", str(jar)],
        cwd=str(home),
        env=env,
        stdout=log,
        stderr=subprocess.STDOUT,
        start_new_session=True,
    )
    proc._log = log  # type: ignore[attr-defined]
    return proc


def wait_api(timeout: float, pred, path: str = "/state") -> tuple[dict | None, float]:
    t0 = time.time()
    last = None
    while time.time() - t0 < timeout:
        try:
            last = http_get(path)
            if pred(last):
                return last, time.time() - t0
        except Exception as exc:
            last = {"ok": False, "error": str(exc)}
        time.sleep(0.4)
    return last, time.time() - t0


def memory_alive(state: dict | None) -> bool:
    if not state:
        return False
    cells = state.get("memoryCells") or []
    if isinstance(cells, list):
        for c in cells:
            raw = c.get("values") or c.get("raw") or []
            if raw and len(raw) >= 24 and abs(float(raw[0]) - 2) < 0.1:
                return True
    colony = state.get("colony") or {}
    return colony.get("version") == 2 or colony.get("proto") == 2


def cell2_enabled(state: dict | None) -> bool:
    if not state:
        return False
    cfg = state.get("config") or {}
    if cfg.get("enabled") in (1, 1.0, True):
        return True
    cells = state.get("memoryCells") or []
    for c in cells:
        raw = c.get("values") or []
        if raw and len(raw) > 3 and abs(float(raw[0]) - 3) < 0.1:
            if abs(float(raw[3]) - 1) < 0.1:
                return True
    return False


def pick(d: dict | None, keys: tuple[str, ...]) -> dict:
    d = d or {}
    return {k: d.get(k) for k in keys}


def run_serpulo(client_jar: Path) -> dict:
    name = "serpulo-160"
    home = Path(f"/tmp/mindustry-client-{name}")
    home.mkdir(parents=True, exist_ok=True)
    log = RESULTS / f"{name}-client.log"
    out: dict = {"name": name, "ok": False}
    client = None
    try:
        client = start_client(client_jar, home, "custom", log)
        out["clientPid"] = client.pid
        state, waited = wait_api(100, lambda s: bool(s) and s.get("inGame") is True)
        out["inGameWaitSec"] = round(waited, 3)
        out["state"] = pick(state, (
            "ok", "inGame", "campaign", "planet", "processorsBuildable",
            "map", "fog", "waves", "local", "driver", "javaActive",
            "logicUnitControl", "logicUnitBuild", "error",
        ))
        if not state or not state.get("inGame"):
            out["error"] = "inGame=false"
            out["logTail"] = tail(log)
            return out

        # Laisser le spawn + l'IA Java s'attacher.
        time.sleep(6)
        colony, _ = wait_api(30, lambda s: True, "/colony")
        out["colony"] = colony
        java = (colony or {}).get("java") or {}
        queen = java.get("queen") or {}
        out["javaAfterSpawn"] = {
            "driver": (colony or {}).get("driver") or java.get("driver"),
            "active": java.get("active") or (colony or {}).get("javaActive"),
            "local": (colony or {}).get("local"),
            "unitsControlled": queen.get("unitsControlled"),
            "unitsMoved": java.get("unitsMoved"),
            "stance": queen.get("stanceName"),
            "threat": queen.get("threat"),
        }

        # Schéma mlog (instantané grâce à COLONY_TEST_UNLOCK).
        t0 = time.time()
        try:
            deploy = http_post("/colony/deploy", {"mode": "mlog"})
        except Exception as exc:
            out["error"] = f"/colony/deploy mlog: {exc}"
            return out
        out["deployMlogSec"] = round(time.time() - t0, 3)
        out["deployMlog"] = deploy
        placed, wait_p = wait_api(40, memory_alive)
        out["placeWaitSec"] = round(wait_p, 3)
        out["memoryAlive"] = memory_alive(placed)

        t1 = time.time()
        try:
            if generate_writer_mlog is None:
                raise RuntimeError("config_protocol indisponible")
            cfg = ColonyConfig()
            cfg.stance_force = 1
            cfg.generation = 42
            code = generate_writer_mlog(cfg, heartbeat="@tick")
            orders = http_post("/orders", {"code": code, "source": "e2e-160"})
        except Exception as exc:
            orders = {"ok": False, "error": str(exc)}
        out["ordersSec"] = round(time.time() - t1, 3)
        out["orders"] = {k: orders.get(k) for k in ("ok", "error", "message", "writerX", "writerY") if k in orders or k == "ok"}
        # Attendre que cell2 reflète la consigne
        after, wait_o = wait_api(15, cell2_enabled)
        out["ordersEffectSec"] = round(wait_o, 3)
        out["configAfter"] = after.get("config") if after else None

        # Mesures IA Java après encore quelques secondes.
        time.sleep(8)
        late = http_get("/colony")
        java2 = (late or {}).get("java") or {}
        q2 = java2.get("queen") or {}
        out["javaLate"] = {
            "unitsControlled": q2.get("unitsControlled"),
            "unitsMoved": java2.get("unitsMoved"),
            "itemsDelivered": q2.get("itemsDelivered"),
            "itemsPerMin": q2.get("itemsPerMin"),
            "stance": q2.get("stanceName"),
            "threat": q2.get("threat"),
            "ticks": q2.get("ticks"),
        }

        java_ok = (q2.get("unitsControlled") or 0) >= 1 or (out["javaAfterSpawn"].get("unitsControlled") or 0) >= 1
        mlog_ok = bool(deploy.get("ok")) and (memory_alive(placed) or deploy.get("plans", 0) > 0)
        orders_ok = bool(orders.get("ok")) or cell2_enabled(after)
        out["ok"] = bool(java_ok and mlog_ok)
        out["ordersOk"] = bool(orders_ok)
        if not out["ok"]:
            out["error"] = out.get("error") or "critères Serpulo non atteints"
            out["logTail"] = tail(log)
        return out
    finally:
        stop_proc(client)
        time.sleep(1.6)


def run_erekir(client_jar: Path) -> dict:
    name = "erekir-160"
    home = Path(f"/tmp/mindustry-client-{name}")
    home.mkdir(parents=True, exist_ok=True)
    log = RESULTS / f"{name}-client.log"
    out: dict = {"name": name, "ok": False}
    client = None
    try:
        client = start_client(client_jar, home, "erekir", log)
        out["clientPid"] = client.pid
        state, waited = wait_api(110, lambda s: bool(s) and s.get("inGame") is True)
        out["inGameWaitSec"] = round(waited, 3)
        out["state"] = pick(state, (
            "ok", "inGame", "campaign", "planet", "processorsBuildable",
            "map", "fog", "onlyDepositCore", "local", "driver", "javaActive", "error",
        ))
        if not state or not state.get("inGame"):
            out["error"] = "inGame=false"
            out["logTail"] = tail(log)
            return out
        if (state.get("planet") or "") != "erekir":
            out["warning"] = f"planète détectée : {state.get('planet')} (attendu erekir)"

        # Attendre le spawn + le déplacement des unités.
        t0 = time.time()
        late = None
        while time.time() - t0 < 25:
            try:
                late = http_get("/colony")
                java = (late or {}).get("java") or {}
                q = java.get("queen") or {}
                if (q.get("unitsControlled") or 0) >= 4:
                    break
            except Exception:
                pass
            time.sleep(0.5)
        out["colonyWaitSec"] = round(time.time() - t0, 3)
        out["colony"] = late
        java = (late or {}).get("java") or {}
        q = java.get("queen") or {}
        out["metrics"] = {
            "planet": (late or {}).get("planet") or (out["state"] or {}).get("planet"),
            "local": (late or {}).get("local"),
            "driver": (late or {}).get("driver") or java.get("driver"),
            "active": java.get("active") or (late or {}).get("javaActive"),
            "unitsControlled": q.get("unitsControlled"),
            "unitsMoved": java.get("unitsMoved"),
            "itemsDelivered": q.get("itemsDelivered"),
            "stance": q.get("stanceName"),
            "threat": q.get("threat"),
            "ticks": q.get("ticks"),
            "pheromones": q.get("pheromones"),
            "samples": java.get("samples"),
        }
        # Encore 18 s pour voir des déplacements (tick rate parfois ralenti sous llvmpipe).
        time.sleep(18)
        later = http_get("/colony")
        j2 = (later or {}).get("java") or {}
        q2 = j2.get("queen") or {}
        out["metricsLate"] = {
            "unitsControlled": q2.get("unitsControlled"),
            "unitsMoved": j2.get("unitsMoved"),
            "itemsDelivered": q2.get("itemsDelivered"),
            "stance": q2.get("stanceName"),
            "threat": q2.get("threat"),
            "ticks": q2.get("ticks"),
            "samples": j2.get("samples"),
        }
        controlled = q2.get("unitsControlled") or q.get("unitsControlled") or 0
        planet = out["metrics"].get("planet") or (out["state"] or {}).get("planet")
        out["ok"] = planet == "erekir" and controlled >= 4
        if planet != "erekir":
            out["error"] = f"planète {planet} au lieu d'erekir (carte ?)"
        elif not out["ok"]:
            out["error"] = f"unités pilotes insuffisantes : {controlled}"
            out["logTail"] = tail(log)
        return out
    finally:
        stop_proc(client)
        time.sleep(1.6)


def tail(path: Path, n: int = 4000) -> str:
    try:
        return path.read_text(encoding="utf-8", errors="replace")[-n:]
    except Exception:
        return ""


def main() -> int:
    RESULTS.mkdir(parents=True, exist_ok=True)
    client_jar = Path(sys.argv[sys.argv.index("--client-jar") + 1]) if "--client-jar" in sys.argv else DEFAULT_CLIENT
    report: dict = {
        "name": "e2e-160",
        "targetVersion": "160.8",
        "ok": False,
        "when": time.strftime("%Y-%m-%d %H:%M:%S %z"),
        "clientJar": str(client_jar),
        "clientJarExists": client_jar.is_file(),
        "serverJar": str(DEFAULT_SERVER),
        "display": DISPLAY,
        "cases": [],
    }
    if not client_jar.is_file():
        report["error"] = f"client 160.8 introuvable : {client_jar}"
        (RESULTS / "e2e-160.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 2
    xvfb = None
    try:
        xvfb = start_xvfb(DISPLAY)
        report["xvfbStarted"] = xvfb is not None
        only = None
        if "--only" in sys.argv:
            only = sys.argv[sys.argv.index("--only") + 1]
        if only in (None, "serpulo"):
            report["cases"].append(run_serpulo(client_jar))
        if only in (None, "erekir"):
            report["cases"].append(run_erekir(client_jar))
        report["ok"] = bool(report["cases"]) and all(c.get("ok") for c in report["cases"])
    except Exception as exc:
        report["error"] = str(exc)
    finally:
        if xvfb is not None:
            stop_proc(xvfb)
    (RESULTS / "e2e-160.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0 if report.get("ok") else 1


if __name__ == "__main__":
    raise SystemExit(main())
