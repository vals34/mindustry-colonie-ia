#!/usr/bin/env python3
"""Automated real graphical Mindustry capture script with fast-forward (x4-x10).

Launches the real desktop Mindustry.jar under an isolated Xvfb display with
LIBGL_ALWAYS_SOFTWARE=1 (Mesa llvmpipe), injects an ephemeral JS fast-forward
helper mod into the temporary capture HOME (never touching supervisor/client-mod/),
and captures 4+ real PNG screenshots (start, early, mid, late) into
/workspace/mindustry/test/results/shots/.

Usage:
  python3 test/capture_gfx.py --prefix v2-gfx --map groundZero --speed 6
  python3 test/capture_gfx.py --prefix v3-gfx --map frozenForest --speed 8 --intervals 3,8,15,24
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import signal
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CLIENT = Path(os.environ.get("MINDUSTRY_CLIENT_JAR", "/home/box/cache/mindustry/Mindustry.jar"))
DEFAULT_MOD = ROOT / "dist" / "colony-bridge.jar"
DEFAULT_OUT = ROOT / "test" / "results" / "shots"
JAVA_BIN = "/opt/jdk-17/bin/java" if Path("/opt/jdk-17/bin/java").exists() else "java"


def start_xvfb(display: str, width: int, height: int) -> subprocess.Popen:
    proc = subprocess.Popen(
        ["Xvfb", display, "-screen", "0", f"{width}x{height}x24", "-ac", "+extension", "GLX", "+render", "-nolisten", "tcp"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
    )
    time.sleep(0.5)
    if proc.poll() is not None:
        err = proc.stderr.read().decode("utf-8", "replace") if proc.stderr else ""
        raise RuntimeError(f"Xvfb failed on {display}: {err}")
    return proc


def stop_proc(proc: subprocess.Popen | None) -> None:
    if proc is None:
        return
    try:
        os.killpg(proc.pid, signal.SIGTERM)
    except Exception:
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


def grab_screen(display: str, width: int, height: int, out_png: Path) -> bool:
    cmd = [
        "ffmpeg", "-y", "-loglevel", "error",
        "-f", "x11grab", "-video_size", f"{width}x{height}",
        "-i", display, "-vframes", "1", str(out_png),
    ]
    r = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    return r.returncode == 0 and out_png.is_file() and out_png.stat().st_size > 1000


def poll_api(port: int) -> dict | None:
    try:
        req = urllib.request.Request(f"http://127.0.0.1:{port}/status", headers={"Accept": "application/json"})
        with urllib.request.urlopen(req, timeout=1.5) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except Exception:
        return None


def install_fastforward_helper(mods_dir: Path, speed: int, map_name: str) -> None:
    """Install a tiny ephemeral JS helper mod in the temporary capture HOME
    for safe x4-x10 time acceleration (extra logic ticks per frame) and camera framing."""
    helper_dir = mods_dir / "gfx-fastforward"
    scripts_dir = helper_dir / "scripts"
    scripts_dir.mkdir(parents=True, exist_ok=True)
    mod_json = {
        "name": "gfx-fastforward",
        "displayName": "GFX FastForward Helper",
        "author": "bench",
        "description": "Ephemeral time acceleration for graphical verification",
        "version": "1.0",
        "minGameVersion": "146",
        "hidden": True,
    }
    (helper_dir / "mod.json").write_text(json.dumps(mod_json, indent=2), encoding="utf-8")
    extra_ticks = max(0, min(12, speed - 1))
    js = f"""
const EXTRA_TICKS = {extra_ticks};
const TARGET_MAP = "{map_name}";
let inExtra = false;
let launched = false;
let framed = false;
let tickCounter = 0;

Events.on(ClientLoadEvent, () => {{
    if (TARGET_MAP && TARGET_MAP !== "campaign" && !launched) {{
        launched = true;
        Time.run(90, () => {{
            try {{
                let found = null;
                Vars.maps.all().each(m => {{
                    if (!found && m.file && m.file.nameWithoutExtension().toLowerCase() === TARGET_MAP.toLowerCase()) {{
                        found = m;
                    }}
                }});
                if (found) {{
                    const rules = found.rules().copy();
                    rules.infiniteResources = false;
                    rules.canGameOver = false;
                    Vars.control.playMap(found, rules);
                    Log.info("[gfx-fastforward] Launched map: " + TARGET_MAP + " (speed=" + (EXTRA_TICKS + 1) + "x)");
                }} else {{
                    let preset = null;
                    Vars.content.sectors().each(sp => {{
                        if (!preset && sp && sp.name && sp.name.toLowerCase() === TARGET_MAP.toLowerCase()) {{
                            preset = sp;
                        }}
                    }});
                    if (preset && preset.sector) {{
                        Vars.control.playSector(preset.sector);
                        Log.info("[gfx-fastforward] Launched sector: " + TARGET_MAP + " (speed=" + (EXTRA_TICKS + 1) + "x)");
                    }} else {{
                        Log.warn("[gfx-fastforward] Map/sector not found: " + TARGET_MAP);
                    }}
                }}
            }} catch (e) {{
                Log.err("[gfx-fastforward] map launch error", e);
            }}
        }});
    }}
}});

Events.run(Trigger.update, () => {{
    if (inExtra || !Vars.state.isPlaying() || Vars.state.isPaused()) return;
    tickCounter++;
    // Center camera on player core and zoom out slightly so whole base is visible
    if (!framed && tickCounter > 20) {{
        const core = Team.sharded.core();
        if (core) {{
            Core.camera.position.set(core.x, core.y);
            if (Vars.renderer) Vars.renderer.setScale(2.5);
            framed = true;
        }}
    }}
    if (EXTRA_TICKS <= 0) return;
    inExtra = true;
    try {{
        for (let i = 0; i < EXTRA_TICKS; i++) {{
            if (!Vars.state.isPlaying() || Vars.state.isPaused()) break;
            Vars.logic.update();
        }}
    }} catch (e) {{
        // ignore transient errors during map transitions
    }} finally {{
        inExtra = false;
    }}
}});
"""
    (scripts_dir / "main.js").write_text(js, encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser(description="Capture real graphical Mindustry screenshots with fast-forward")
    ap.add_argument("--prefix", default="gfx", help="Filename prefix (e.g. v2-gfx)")
    ap.add_argument("--map", default="campaign", help="Map name (e.g. groundZero, frozenForest, glacier, or campaign)")
    ap.add_argument("--speed", type=int, default=6, help="Time acceleration factor (1-10, default 6x)")
    ap.add_argument("--intervals", default="4,10,18,28", help="Comma-separated seconds after game start for start,early,mid,late")
    ap.add_argument("--display", default=":98", help="Isolated Xvfb display (default :98)")
    ap.add_argument("--width", type=int, default=1280)
    ap.add_argument("--height", type=int, default=720)
    ap.add_argument("--port", type=int, default=18749)
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--client-jar", type=Path, default=DEFAULT_CLIENT)
    ap.add_argument("--mod-jar", type=Path, default=DEFAULT_MOD)
    args = ap.parse_args()

    if not args.client_jar.is_file():
        print(f"ERROR: Missing Mindustry client jar: {args.client_jar}", file=sys.stderr)
        return 1
    if not args.mod_jar.is_file():
        print(f"ERROR: Missing mod jar: {args.mod_jar}", file=sys.stderr)
        return 1

    intervals = [float(x.strip()) for x in args.intervals.split(",") if x.strip()]
    labels = ["01-start", "02-early", "03-mid", "04-late"] + [f"{i+1:02d}-step" for i in range(4, len(intervals))]

    args.out.mkdir(parents=True, exist_ok=True)
    tmp_home = Path(f"/tmp/mindustry-gfx-{args.prefix}-{os.getpid()}")
    data_dir = tmp_home / ".local" / "share" / "Mindustry"
    mods_dir = data_dir / "mods"
    mods_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(args.mod_jar, mods_dir / "colony-bridge.jar")
    install_fastforward_helper(mods_dir, max(1, min(10, args.speed)), args.map)

    logfile = args.out / f"{args.prefix}-client.log"
    xvfb = None
    client = None
    saved: list[str] = []

    try:
        xvfb = start_xvfb(args.display, args.width, args.height)
        env = os.environ.copy()
        env["HOME"] = str(tmp_home)
        env["XDG_DATA_HOME"] = str(tmp_home / ".local" / "share")
        env["DISPLAY"] = args.display
        env["COLONY_API_PORT"] = str(args.port)
        if args.map == "campaign":
            env["COLONY_AUTOPLAY"] = "campaign"
        else:
            env.pop("COLONY_AUTOPLAY", None)
        env["COLONY_GFX_SPEED"] = str(args.speed)
        env["LIBGL_ALWAYS_SOFTWARE"] = "1"
        env["GALLIUM_DRIVER"] = "llvmpipe"
        env["SDL_AUDIODRIVER"] = "dummy"
        env["ALSOFT_DRIVERS"] = "null"
        env["MESA_GL_VERSION_OVERRIDE"] = "3.3"
        env.pop("COLONY_AUTOCONNECT", None)

        log_fh = open(logfile, "w", encoding="utf-8")
        client = subprocess.Popen(
            [JAVA_BIN, "-Xmx1G", "-Djava.awt.headless=false", f"-Dcolony.speed={args.speed}", "-jar", str(args.client_jar)],
            cwd=str(tmp_home),
            env=env,
            stdout=log_fh,
            stderr=subprocess.STDOUT,
            start_new_session=True,
        )

        # Wait until client boots and enters game (max 35s)
        boot_deadline = time.time() + 35.0
        ready = False
        while time.time() < boot_deadline:
            if client.poll() is not None:
                raise RuntimeError(f"Mindustry client exited early with code {client.returncode}")
            txt = logfile.read_text(encoding="utf-8", errors="ignore") if logfile.is_file() else ""
            if "bot autonome" in txt or "Launched map:" in txt or "IA Java locale activée" in txt:
                ready = True
                break
            time.sleep(0.5)

        if not ready:
            print("[capture_gfx] Warning: timed out waiting for game-start log line; capturing anyway.", flush=True)

        t0 = time.time()
        for idx, target_s in enumerate(intervals):
            wait = target_s - (time.time() - t0)
            if wait > 0:
                time.sleep(wait)
            label = labels[idx] if idx < len(labels) else f"{idx+1:02d}-shot"
            out_png = args.out / f"{args.prefix}-{label}.png"
            ok = grab_screen(args.display, args.width, args.height, out_png)
            st = poll_api(args.port)
            st_note = ""
            if isinstance(st, dict):
                st_note = f" ticks={st.get('ticks','?')} phase={st.get('phase','?')}"
            print(f"[capture_gfx] {out_png.name}: ok={ok} size={out_png.stat().st_size if out_png.is_file() else 0}{st_note}", flush=True)
            if ok:
                saved.append(str(out_png))

        print(f"[capture_gfx] Saved {len(saved)}/{len(intervals)} screenshots (speed={args.speed}x) in {args.out}")
        return 0 if len(saved) >= 4 else 1
    finally:
        stop_proc(client)
        stop_proc(xvfb)
        shutil.rmtree(tmp_home, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())
