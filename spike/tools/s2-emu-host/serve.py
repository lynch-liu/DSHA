#!/usr/bin/env python3
"""S-2-EMU host service (t15): static file server plus one engine-side
HTTP endpoint the WebView JS bridge can hit.

    GET /api/engine-pong -> {"service":"s2emu-host","ts":...}

Static files come from --root (default: this directory's assets/), served
with Cache-Control: no-store. Intentionally tiny: no auth, no engine, loopback
only by bind address choice (default 127.0.0.1, the emulator reaches it via
10.0.2.2).
"""
import argparse
import json
import os
import time
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer


class Handler(SimpleHTTPRequestHandler):
    def log_message(self, fmt, *args):
        print("serve: " + (fmt % args), flush=True)

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def do_GET(self):
        if self.path.split("?")[0] == "/api/engine-pong":
            body = json.dumps({
                "service": "s2emu-host",
                "ts": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
                "path": self.path,
            }).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        super().do_GET()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default="assets")
    ap.add_argument("--port", type=int, default=8787)
    ap.add_argument("--bind", default="127.0.0.1")
    args = ap.parse_args()
    os.chdir(args.root)  # SimpleHTTPRequestHandler serves from the CWD
    server = ThreadingHTTPServer((args.bind, args.port), Handler)
    print(f"serve: http://{args.bind}:{args.port} root={args.root}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
