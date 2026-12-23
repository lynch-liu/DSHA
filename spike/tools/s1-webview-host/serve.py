#!/usr/bin/env python3
"""Read-only static file server for the S-1-EMU WebView smoke.

Serves an existing dist directory unmodified and writes one line per HTTP
request (with status code, byte count and User-Agent) to a log file so the
evidence can show exactly which resources the WebView fetched and whether any
returned 404. Never writes into the served root.
"""
from __future__ import annotations

import argparse
import datetime as _dt
import functools
import http.server
import os
import sys
import threading


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", required=True, help="directory to serve (read-only)")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--bind", default="0.0.0.0")
    parser.add_argument("--log", required=True, help="request log file (UTF-8, one line per request)")
    args = parser.parse_args()

    root = os.path.abspath(args.root)
    if not os.path.isdir(root):
        print(f"serve.py: root is not a directory: {root}", file=sys.stderr)
        return 2
    log_path = os.path.abspath(args.log)
    os.makedirs(os.path.dirname(log_path), exist_ok=True)
    lock = threading.Lock()
    log_fh = open(log_path, "a", encoding="utf-8", newline="\n")

    class Handler(http.server.SimpleHTTPRequestHandler):
        server_version = "S1Static/1.0"
        # Windows' mimetypes registry lacks several web types; pin the ones the
        # dist references so the WebView receives standards-correct MIME types.
        extensions_map = {
            **http.server.SimpleHTTPRequestHandler.extensions_map,
            ".html": "text/html; charset=utf-8",
            ".js": "text/javascript; charset=utf-8",
            ".mjs": "text/javascript; charset=utf-8",
            ".css": "text/css; charset=utf-8",
            ".json": "application/json; charset=utf-8",
            ".map": "application/json; charset=utf-8",
            ".webmanifest": "application/manifest+json; charset=utf-8",
            ".svg": "image/svg+xml",
            ".png": "image/png",
            ".woff2": "font/woff2",
            ".woff": "font/woff",
            ".txt": "text/plain; charset=utf-8",
        }

        def log_message(self, fmt: str, *values) -> None:  # silence default stderr format
            pass

        def send_response(self, code, message=None):
            self._s1_status = code
            super().send_response(code, message)

        def log_request(self, code="-", size="-") -> None:
            now = _dt.datetime.now().astimezone().isoformat(timespec="milliseconds")
            ua = self.headers.get("User-Agent", "") if self.headers else ""
            ref = self.headers.get("Referer", "") if self.headers else ""
            line = (
                f"{now}\tclient={self.client_address[0]}:{self.client_address[1]}"
                f"\t{self.command}\t{self.path}\tstatus={code}\tbytes={size}"
                f"\treferer={ref}\tua={ua}\n"
            )
            with lock:
                log_fh.write(line)
                log_fh.flush()

        def send_header(self, keyword, value):
            # Evidence runs must not be served from a stale browser cache.
            if keyword.lower() == "cache-control":
                return
            super().send_header(keyword, value)

        def end_headers(self):
            self.send_header("Cache-Control", "no-store")
            super().end_headers()

    class Server(http.server.ThreadingHTTPServer):
        daemon_threads = True
        allow_reuse_address = True

    handler = functools.partial(Handler, directory=root)
    httpd = Server((args.bind, args.port), handler)
    print(f"S1 static server listening on http://{args.bind}:{args.port}/ root={root} log={log_path}", flush=True)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
        log_fh.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
