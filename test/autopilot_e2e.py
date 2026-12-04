#!/usr/bin/env python3
"""Pilotage hors ligne : placement, flux, items/min, usine, Alpha rendu, sans jdk.httpserver.

Mode « coeur » : le joueur est dans l'Alpha sorti du noyau quand il arme Cœur ;
Alpha doit être prêté une seule fois puis rendu, sans réapparaître en boucle.

Carte headless type Ground Zero (pas d'unité au départ) sur le serveur officiel 160.8.
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEST = ROOT / "test"
RESULTS = TEST / "results"
SRC = TEST / "src"
BUILD = TEST / "build"
JAR = Path(os.environ.get("MINDUSTRY_SERVER_JAR", "/tmp/mindustry-160.8/server-release.jar"))
MOD = Path(os.environ.get("COLONY_MOD_JAR", str(ROOT / "dist" / "colony-bridge.jar")))


def compile_tests() -> None:
    BUILD.mkdir(parents=True, exist_ok=True)
    sources = [str(SRC / "HttpIsolation.java"), str(SRC / "AutopilotHeadless.java")]
    cmd = [
        "javac", "--release", "17", "-encoding", "UTF-8",
        "-cp", f"{JAR}{os.pathsep}{MOD}",
        "-d", str(BUILD),
        *sources,
    ]
    subprocess.check_call(cmd)


def jar_has_httpserver() -> list[str]:
    import zipfile
    hits = []
    with zipfile.ZipFile(MOD) as zf:
        for name in zf.namelist():
            if not name.endswith(".class"):
                continue
            data = zf.read(name)
            if b"com/sun/net/httpserver" in data or b"com.sun.net.httpserver" in data:
                hits.append(name)
    return hits


def run_http_isolation() -> dict:
    port = "18799"
    proc = subprocess.run(
        ["java", "--limit-modules", "java.base,jdk.unsupported", "-cp", f"{BUILD}{os.pathsep}{JAR}", "HttpIsolation", str(MOD), port],
        cwd=str(ROOT),
        text=True,
        capture_output=True,
        timeout=30,
    )
    # --limit-modules peut refuser le serveur Mindustry (java.desktop, etc.).
    # On retente alors sans limiter les modules : le classloader filtre httpserver.
    if proc.returncode != 0:
        proc = subprocess.run(
            ["java", "-cp", f"{BUILD}{os.pathsep}{JAR}", "HttpIsolation", str(MOD), port],
            cwd=str(ROOT),
            text=True,
            capture_output=True,
            timeout=30,
        )
    return {
        "ok": proc.returncode == 0 and "HttpIsolation ok" in proc.stdout,
        "code": proc.returncode,
        "stdout": proc.stdout[-2000:],
        "stderr": proc.stderr[-2000:],
    }


def run_mode(mode: str, port: str) -> dict:
    data = Path(f"/tmp/colony-autopilot-{mode}")
    result = RESULTS / f"autopilot-{mode}.json"
    if result.exists():
        result.unlink()
    env = os.environ.copy()
    env["COLONY_API_PORT"] = port
    env["COLONY_DATA"] = str(data)
    env["COLONY_RESULT"] = str(result)
    env.pop("COLONY_TEST_UNLOCK", None)
    env.pop("COLONY_TEST_SPAWN", None)
    env.pop("COLONY_AUTOPLAY", None)
    log_path = RESULTS / f"autopilot-{mode}.log"
    log = open(log_path, "w", encoding="utf-8")
    proc = subprocess.Popen(
        ["java", "-Xmx2G", "-cp", f"{JAR}{os.pathsep}{MOD}{os.pathsep}{BUILD}", "AutopilotHeadless", mode],
        cwd=str(ROOT),
        env=env,
        stdout=log,
        stderr=subprocess.STDOUT,
    )
    health = None
    t0 = time.time()
    while time.time() - t0 < 25 and health is None:
        if proc.poll() is not None:
            break
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=1.5) as resp:
                health = json.loads(resp.read().decode())
        except Exception:
            time.sleep(0.4)
    try:
        code = proc.wait(timeout=200)
    except subprocess.TimeoutExpired:
        proc.kill()
        code = -9
    log.close()
    body = {}
    if result.is_file():
        try:
            body = json.loads(result.read_text(encoding="utf-8"))
        except Exception as exc:
            body = {"ok": False, "error": str(exc)}
    tail = log_path.read_text(encoding="utf-8", errors="replace")[-2500:] if log_path.is_file() else ""
    return {"exit": code, "health": health, "result": body, "logTail": tail}


def summarize_flow(result: dict) -> dict:
    status = result.get("status") or {}
    audit = result.get("audit") or status.get("audit") or {}
    flows = audit.get("flows") or []
    buildings = audit.get("buildings") or []
    per = status.get("perMin") or {}
    good = []
    for flow in flows:
        if flow.get("reachesCore") and not flow.get("mixed"):
            good.append({
                "item": flow.get("item"),
                "from": flow.get("from"),
                "fromX": flow.get("fromX"),
                "fromY": flow.get("fromY"),
                "length": flow.get("length"),
                "toX": flow.get("toX"),
                "toY": flow.get("toY"),
            })
    factories = [b for b in buildings if "factory" in str(b.get("block"))]
    return {
        "perMin": per,
        "stocks": status.get("stocks"),
        "unitsCreated": status.get("unitsCreated"),
        "flowsToCore": good[:12],
        "factories": factories,
        "buildingCount": len(buildings),
        "phase": status.get("phase"),
        "alphaDriving": status.get("alphaDriving"),
        "alphaHandedBack": status.get("alphaHandedBack"),
    }


def main() -> int:
    RESULTS.mkdir(parents=True, exist_ok=True)
    if not JAR.is_file():
        print("jar serveur introuvable", JAR, file=sys.stderr)
        return 2
    if not MOD.is_file():
        print("mod introuvable", MOD, file=sys.stderr)
        return 2
    https = jar_has_httpserver()
    compile_tests()
    isolation = run_http_isolation()
    flow = run_mode("flow", "18742")
    alpha = run_mode("alpha", "18743")
    coeur = run_mode("coeur", "18744")
    report = {
        "ok": (
            not https
            and isolation.get("ok")
            and flow["exit"] == 0
            and (flow["result"] or {}).get("ok") is True
            and alpha["exit"] == 0
            and (alpha["result"] or {}).get("ok") is True
            and coeur["exit"] == 0
            and (coeur["result"] or {}).get("ok") is True
            and (flow.get("health") or {}).get("http") == "serversocket"
        ),
        "httpserverClasses": https,
        "isolation": {k: isolation[k] for k in ("ok", "code", "stdout", "stderr")},
        "flowExit": flow["exit"],
        "flowHealth": flow["health"],
        "flowSummary": summarize_flow(flow["result"] or {}),
        "flowFailure": (flow["result"] or {}).get("failure"),
        "alphaExit": alpha["exit"],
        "alphaHealth": alpha["health"],
        "alphaSummary": {
            "ever": ((alpha["result"] or {}).get("status") or {}).get("alphaEver"),
            "handedBack": ((alpha["result"] or {}).get("status") or {}).get("alphaHandedBack"),
            "driving": ((alpha["result"] or {}).get("status") or {}).get("alphaDriving"),
            "line": ((alpha["result"] or {}).get("status") or {}).get("alphaLine"),
            "plansQueued": ((alpha["result"] or {}).get("audit") or {}).get("plansQueued"),
            "failure": (alpha["result"] or {}).get("failure"),
        },
    }
    report["coeurExit"] = coeur["exit"]
    report["coeurSummary"] = {
        "alphaDistinct": (coeur["result"] or {}).get("alphaDistinct"),
        "playerRespawns": (coeur["result"] or {}).get("playerRespawns"),
        "handedBack": ((coeur["result"] or {}).get("status") or {}).get("alphaHandedBack"),
        "line": ((coeur["result"] or {}).get("status") or {}).get("alphaLine"),
        "failure": (coeur["result"] or {}).get("failure"),
    }
    if coeur["exit"] != 0:
        report["coeurLogTail"] = coeur["logTail"]
    if flow["exit"] != 0:
        report["flowLogTail"] = flow["logTail"]
    if alpha["exit"] != 0:
        report["alphaLogTail"] = alpha["logTail"]
    out = RESULTS / "autopilot-e2e.json"
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: report[k] for k in ("ok", "httpserverClasses", "flowExit", "alphaExit", "coeurExit", "flowFailure", "flowSummary", "alphaSummary", "coeurSummary")}, ensure_ascii=False, indent=2))
    print("écrit", out)
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
