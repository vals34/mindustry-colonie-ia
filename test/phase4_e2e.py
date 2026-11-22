#!/usr/bin/env python3
"""Phase 4 : serveur officiel v146 + client desktop officiel + mod hidden.

Exerce GET /state (inGame) et POST /orders (tileConfig → cell2 → posture reine).
Le jar client officiel n'est pas dans le dépôt : passer --client-jar ou
MINDUSTRY_CLIENT_JAR, ou /tmp/mindustry-official/Mindustry.jar.
"""

from __future__ import annotations

import json
import os
import signal
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEST = ROOT / "test"
sys.path.insert(0, str(TEST))
sys.path.insert(0, str(ROOT / "supervisor"))

from config_protocol import ColonyConfig, generate_writer_mlog  # noqa: E402
from run_tests import (  # noqa: E402
    CFG,
    JAR,
    MLOG_FLARES,
    MLOG_MINERS,
    MLOG_QUEEN,
    RESULTS,
    Server,
    base_cfg,
    strip_ansi,
    writer_mlog,
)

API = os.environ.get("COLONY_API", "http://127.0.0.1:8742")
DEFAULT_CLIENT = Path(os.environ.get("MINDUSTRY_CLIENT_JAR", "/tmp/mindustry-official/Mindustry.jar"))
CLIENT_DIR = Path(os.environ.get("COLONY_CLIENT_DIR", "/tmp/mindustry-client-phase4"))
DISPLAY = os.environ.get("DISPLAY", ":99")


def http_get(path: str, timeout: float = 3.0) -> dict:
    req = urllib.request.Request(API.rstrip("/") + path, headers={"Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def http_post(path: str, payload: dict, timeout: float = 8.0) -> dict:
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        API.rstrip("/") + path,
        data=data,
        method="POST",
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def probe(server: Server) -> dict:
    marker = f"COLONY_PROBE {time.time():.3f}"
    cmd = (
        "js var c1=Vars.world.build(44,40); var c2=Vars.world.build(45,40);"
        "var p=Groups.player.size(); var tick=Vars.state.tick;"
        "var st=(c1&&c1.memory)?c1.memory[23]:-1;"
        "var ver=(c2&&c2.memory)?c2.memory[0]:-1;"
        "var en=(c2&&c2.memory)?c2.memory[3]:-1;"
        "var force=(c2&&c2.memory)?c2.memory[14]:-1;"
        "var gen=(c2&&c2.memory)?c2.memory[15]:-1;"
        "var hb=(c2&&c2.memory)?c2.memory[1]:-1;"
        "var need=(c1&&c1.memory)?c1.memory[4]:-1;"
        f"print('COLONY_PROBE_V1 tick='+tick+' players='+p+' stance='+st+' needMiners='+need"
        f"+' c2ver='+ver+' c2en='+en+' force='+force+' gen='+gen+' hb='+hb);"
    )
    before = len(server.buf)
    server.send(cmd)
    deadline = time.time() + 3
    while time.time() < deadline:
        server._read_available(0.15)
        tail = server.buf[before:]
        for line in tail.splitlines():
            if "COLONY_PROBE_V1 tick=" in line and "print(" not in line:
                if any(ch.isdigit() for ch in line.split("tick=",1)[-1][:8]):
                    return parse_probe(line)
                # sinon c est encore l echo de la commande
    return {"raw": strip_ansi(server.buf[before:][-500:]), "ok": False}


def parse_probe(line: str) -> dict:
    out = {"ok": True, "line": line.strip()}
    for part in line.split():
        if "=" in part:
            k, v = part.split("=", 1)
            try:
                out[k] = float(v) if "." in v else int(v)
            except ValueError:
                out[k] = v
    return out


def start_xvfb(display: str) -> subprocess.Popen | None:
    # Réutiliser un écran déjà ouvert si possible.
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


def start_client(jar: Path) -> subprocess.Popen:
    CLIENT_DIR.mkdir(parents=True, exist_ok=True)
    home = CLIENT_DIR / "home"
    data = home / ".local" / "share" / "Mindustry"
    mods = data / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    src = ROOT / "dist" / "colony-bridge.jar"
    dest = mods / "colony-bridge.jar"
    dest.write_bytes(src.read_bytes())
    # Réutiliser un settings.bin déjà initialisé pour éviter l'écran de premier lancement.
    seed = Path.home() / ".local" / "share" / "Mindustry" / "settings.bin"
    if seed.is_file():
        target = data / "settings.bin"
        if not target.exists():
            target.write_bytes(seed.read_bytes())
    env = os.environ.copy()
    env["HOME"] = str(home)
    env["XDG_DATA_HOME"] = str(home / ".local" / "share")
    env["DISPLAY"] = DISPLAY
    env["COLONY_AUTOCONNECT"] = "127.0.0.1:6567"
    env["COLONY_API_PORT"] = "8742"
    env["LIBGL_ALWAYS_SOFTWARE"] = "1"
    env["GALLIUM_DRIVER"] = "llvmpipe"
    env["SDL_AUDIODRIVER"] = "dummy"
    env["ALSOFT_DRIVERS"] = "null"
    env["MESA_GL_VERSION_OVERRIDE"] = "3.3"
    log = open(RESULTS / "phase4-client.log", "w", encoding="utf-8")
    proc = subprocess.Popen(
        [
            "java",
            "-Xmx1G",
            "-Djava.awt.headless=false",
            "-Dorg.lwjgl.util.Debug=false",
            "-jar",
            str(jar),
        ],
        cwd=str(CLIENT_DIR),
        env=env,
        stdout=log,
        stderr=subprocess.STDOUT,
        start_new_session=True,
    )
    proc._log = log  # type: ignore[attr-defined]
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
        proc.wait(timeout=5)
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


def wait_api(timeout: float, pred) -> tuple[dict | None, float]:
    t0 = time.time()
    last = None
    while time.time() - t0 < timeout:
        try:
            last = http_get("/state")
            if pred(last):
                return last, time.time() - t0
        except Exception as exc:
            last = {"ok": False, "error": str(exc)}
        time.sleep(0.25)
    return last, time.time() - t0


def main() -> int:
    RESULTS.mkdir(parents=True, exist_ok=True)
    client_jar = Path(sys.argv[sys.argv.index("--client-jar") + 1]) if "--client-jar" in sys.argv else DEFAULT_CLIENT
    report: dict = {
        "name": "phase4-e2e",
        "ok": False,
        "when": time.strftime("%Y-%m-%d %H:%M:%S %z"),
        "clientJar": str(client_jar),
        "clientJarExists": client_jar.is_file(),
        "steps": [],
    }

    if not JAR.is_file():
        report["error"] = f"server-release.jar introuvable : {JAR}"
        (RESULTS / "phase4-e2e.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 1
    if not client_jar.is_file():
        report["error"] = f"Mindustry.jar client introuvable : {client_jar}"
        report["graphicalClient"] = False
        (RESULTS / "phase4-e2e.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 2

    xvfb = None
    client = None
    server = Server(RESULTS / "phase4-server.console.log")
    try:
        xvfb = start_xvfb(DISPLAY)
        report["xvfbStarted"] = xvfb is not None
        report["display"] = DISPLAY

        stub = TEST / "variants" / "config-writer-stub.mlog"
        cfg = base_cfg(
            "phase4-e2e",
            100000,
            writerPath=str(stub),
            seedItems={"copper": 1000, "lead": 1000, "silicon": 400},
            monos=0,
            flares=0,
            noUnits=True,
            hold=True,
            openServer=True,
            sampleEvery=120,
        )
        CFG.write_text(json.dumps(cfg, indent=2), encoding="utf-8")

        server.start()
        boot = server.js_load_harness()
        report["boot_tail"] = strip_ansi(boot[-2000:])
        if "TEST_STARTED" not in boot:
            report["error"] = "le harnais n'a pas démarré"
            raise SystemExit(1)
        if "SERVER_OPEN" not in boot and "SERVER_OPEN_ERROR" in boot:
            report["error"] = "openServer a échoué"
            raise SystemExit(1)
        time.sleep(0.5)
        before = probe(server)
        report["steps"].append({"name": "baseline_server", "probe": before})

        client = start_client(client_jar)
        report["clientPid"] = client.pid
        state, waited = wait_api(75, lambda s: bool(s) and s.get("inGame") is True)
        report["steps"].append({"name": "wait_inGame", "seconds": round(waited, 3), "state": state})
        if not state or not state.get("inGame"):
            # Lire le log client pour le diagnostic
            clog = ""
            try:
                clog = (RESULTS / "phase4-client.log").read_text(encoding="utf-8", errors="replace")[-4000:]
            except Exception:
                pass
            report["clientLogTail"] = clog
            report["error"] = "le client n'a pas atteint inGame=true"
            report["graphicalClient"] = True
            raise SystemExit(3)

        # Attendre qu'un joueur soit bien dans le monde côté serveur
        t_join = time.time()
        joined = None
        while time.time() - t_join < 20:
            joined = probe(server)
            if joined.get("players", 0) >= 1:
                break
            time.sleep(0.25)
        report["steps"].append({"name": "player_on_server", "seconds": round(time.time() - t_join, 3), "probe": joined})

        cfg_order = ColonyConfig(
            thr_cu=2000,
            thr_pb=2000,
            raid_cu=400,
            raid_si=200,
            raid_ratio=60,
            thr_far=40,
            thr_near=20,
            ret_pct=75,
            stance_force=1,
            generation=42,
        )
        code = generate_writer_mlog(cfg_order, heartbeat="@tick")
        writer_tile = next(
            (p for p in (state.get("processors") or []) if p.get("writer") or p.get("block") == "micro-processor"),
            None,
        )
        payload = {"code": code, "source": "phase4"}
        if writer_tile:
            payload["tileX"] = int(writer_tile["x"])
            payload["tileY"] = int(writer_tile["y"])
        t_post = time.time()
        try:
            posted = http_post("/orders", payload)
        except Exception as exc:
            posted = {"ok": False, "error": str(exc)}
        post_ms = (time.time() - t_post) * 1000
        report["steps"].append({"name": "post_orders", "http_ms": round(post_ms, 1), "response": posted})

        # cell2 puis posture
        t_c2 = t_st = None
        last = None
        deadline = time.time() + 15
        while time.time() < deadline:
            last = probe(server)
            if t_c2 is None and last.get("c2ver") == 3 and last.get("force") == 1 and last.get("gen") == 42:
                t_c2 = time.time()
            if t_c2 is not None and last.get("stance") == 1:
                t_st = time.time()
                break
            time.sleep(0.1)
        report["steps"].append({"name": "wait_effect", "probe": last})
        latencies = {
            "postHttpMs": round(post_ms, 1),
            "postToCell2Ms": None if t_c2 is None else round((t_c2 - t_post) * 1000, 1),
            "postToStanceMs": None if t_st is None else round((t_st - t_post) * 1000, 1),
            "cell2ToStanceMs": None if (t_c2 is None or t_st is None) else round((t_st - t_c2) * 1000, 1),
        }
        report["latencies"] = latencies

        # Anti-spam : 3 écritures espacées de 5 s, toutes doivent réussir.
        anti = []
        for i in range(3):
            if i:
                time.sleep(5.05)
            c = ColonyConfig(thr_cu=2000, thr_pb=2000, stance_force=1, ret_pct=75, generation=50 + i)
            body = generate_writer_mlog(c, heartbeat="@tick")
            t0 = time.time()
            pl = {"code": body, "source": "phase4-rate"}
            if writer_tile:
                pl["tileX"] = int(writer_tile["x"])
                pl["tileY"] = int(writer_tile["y"])
            try:
                r = http_post("/orders", pl)
            except Exception as exc:
                r = {"ok": False, "error": str(exc)}
            anti.append({"i": i, "ok": bool(r.get("ok")), "http_ms": round((time.time() - t0) * 1000, 1), "response": r})
        report["antiSpam"] = {
            "intervalS": 5.05,
            "writes": anti,
            "allOk": all(w["ok"] for w in anti),
            "vanillaLimit": "25 interactions / 6 s, kick à 60",
        }

        report["ok"] = bool(
            posted.get("ok")
            and t_c2 is not None
            and t_st is not None
            and report["antiSpam"]["allOk"]
        )
        if not report["ok"] and "error" not in report:
            report["error"] = "la chaîne POST → cell2 → posture n'est pas complète, ou un POST anti-spam a échoué"
        return 0 if report["ok"] else 4
    finally:
        try:
            stop_proc(client)
        except Exception:
            pass
        try:
            server.stop()
        except Exception:
            pass
        if xvfb is not None:
            try:
                xvfb.terminate()
                xvfb.wait(timeout=3)
            except Exception:
                try:
                    xvfb.kill()
                except Exception:
                    pass
        (RESULTS / "phase4-e2e.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    raise SystemExit(main())
