#!/usr/bin/env python3
"""Local development server for TPRT & Modpack Developer Atlas (Mode A).

Allows opening the dashboard directly and scanning any modpack path on demand
via `/api/scan` without editing config files or running CLI commands manually.
"""

from __future__ import annotations

import argparse
import json
import sys
import threading
import urllib.parse
import webbrowser
from functools import partial
from http import HTTPStatus
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

TOOL_DIR = Path(__file__).resolve().parent
if str(TOOL_DIR) not in sys.path:
    sys.path.insert(0, str(TOOL_DIR))

import scan_repo  # noqa: E402

STATE_PATH = TOOL_DIR / ".local_state.json"
DEFAULT_PORT = 18420
SCAN_LOCK = threading.Lock()


def load_local_state() -> dict[str, Any]:
    if STATE_PATH.exists():
        try:
            data = json.loads(STATE_PATH.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                return data
        except Exception:
            pass
    return {"lastModpack": "", "recentModpacks": []}


def save_local_state(state: dict[str, Any]) -> None:
    try:
        STATE_PATH.write_text(json.dumps(state, ensure_ascii=False, indent=2), encoding="utf-8")
    except Exception:
        pass


def record_modpack_history(modpack_path: str) -> None:
    state = load_local_state()
    if not modpack_path:
        state["lastModpack"] = ""
        save_local_state(state)
        return
    norm = Path(modpack_path).resolve().as_posix()
    recent = [p for p in state.get("recentModpacks", []) if isinstance(p, str) and p.lower() != norm.lower()]
    recent.insert(0, norm)
    state["lastModpack"] = norm
    state["recentModpacks"] = recent[:10]
    save_local_state(state)


class VisualizerHandler(SimpleHTTPRequestHandler):
    def end_headers(self) -> None:
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def log_message(self, fmt: str, *args: Any) -> None:
        # Keep console concise
        pass

    def send_json(self, status: int, obj: Any) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/api/status":
            meta = scan_repo.load_meta()
            cfg_modpack = str((meta.get("modpackSources", {}) or {}).get("modpackPath", "") or "")
            local_state = load_local_state()
            recent = [p for p in local_state.get("recentModpacks", []) if Path(p).exists()]
            seeds = [local_state.get("lastModpack", ""), cfg_modpack, *recent]
            discovered = scan_repo.discover_local_modpacks(seeds)
            default_modpack = local_state.get("lastModpack") or cfg_modpack
            self.send_json(
                HTTPStatus.OK,
                {
                    "mode": "server",
                    "repoRoot": scan_repo.REPO_ROOT.as_posix(),
                    "defaultModpack": default_modpack,
                    "recentModpacks": recent,
                    "discoveredModpacks": discovered,
                },
            )
            return

        if parsed.path == "/":
            self.path = "/index.html"
        super().do_GET()

    def do_POST(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path != "/api/scan":
            self.send_json(HTTPStatus.NOT_FOUND, {"error": f"Unknown endpoint: {parsed.path}"})
            return

        try:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            req = json.loads(raw.decode("utf-8"))
            if not isinstance(req, dict):
                req = {}
        except Exception as exc:
            self.send_json(HTTPStatus.BAD_REQUEST, {"error": f"Invalid JSON body: {exc}"})
            return

        modpack_path = str(req.get("modpackPath", "") or "").strip()
        extra_repos = req.get("extraRepos")
        if not isinstance(extra_repos, list):
            extra_repos = None
        write_cache = bool(req.get("writeCache", True))

        if modpack_path:
            mp = Path(modpack_path).expanduser()
            if not mp.exists() or not mp.is_dir():
                self.send_json(HTTPStatus.BAD_REQUEST, {"error": f"整合包目录不存在: {modpack_path}"})
                return
            modpack_path = str(mp.resolve())

        try:
            with SCAN_LOCK:
                payload = scan_repo.build_payload(
                    modpack_str=modpack_path,
                    extra_repo_strs=extra_repos,
                    write_data_js=write_cache,
                )
            record_modpack_history(modpack_path)
            self.send_json(HTTPStatus.OK, payload)
        except Exception as exc:
            self.send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": f"扫描失败: {exc}"})


def start_server(port: int) -> ThreadingHTTPServer:
    handler = partial(VisualizerHandler, directory=str(TOOL_DIR))
    try:
        return ThreadingHTTPServer(("127.0.0.1", port), handler)
    except OSError:
        return ThreadingHTTPServer(("127.0.0.1", 0), handler)


def main() -> None:
    parser = argparse.ArgumentParser(description="Start local TPRT Developer Atlas HTTP server")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help="Preferred localhost port")
    parser.add_argument("--modpack", type=str, default="", help="Optional initial modpack path to remember")
    parser.add_argument("--no-browser", action="store_true", help="Do not auto-open browser")
    args = parser.parse_args()

    if args.modpack and Path(args.modpack).exists():
        record_modpack_history(args.modpack)

    server = start_server(args.port)
    actual_port = server.server_address[1]
    url = f"http://127.0.0.1:{actual_port}/"
    print(f"[dev-visualizer] Local server running at {url}", flush=True)
    print("[dev-visualizer] Press Ctrl+C to stop.", flush=True)

    if not args.no_browser:
        threading.Timer(0.4, lambda: webbrowser.open(url)).start()

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[dev-visualizer] Server stopped.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
