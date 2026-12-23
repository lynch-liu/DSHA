"""Minimal Chrome DevTools Protocol client over WebView debugging (stdlib only).

Usage: cdp.py "js expression" [--nav url]
Connects to the adb-forwarded devtools endpoint, evaluates JS, prints result.
"""
import json, socket, base64, hashlib, os, struct, sys, urllib.request, re

HOST = os.environ.get("CDP_HOST", "127.0.0.1")
PORT = int(os.environ.get("CDP_PORT", "9222"))
TIMEOUT = 30


def http_json(path):
    # The devtools server holds the socket open after the response; read
    # exactly Content-Length bytes instead of waiting for EOF.
    sock = socket.create_connection((HOST, PORT), timeout=TIMEOUT)
    sock.sendall(f"GET {path} HTTP/1.1\r\nHost: {HOST}:{PORT}\r\n"
                 "Connection: close\r\n\r\n".encode())
    buf = b""
    while b"\r\n\r\n" not in buf:
        chunk = sock.recv(4096)
        if not chunk:
            break
        buf += chunk
    header, _, body = buf.partition(b"\r\n\r\n")
    m = re.search(rb"Content-Length: (\d+)", header)
    if m:
        need = int(m.group(1))
        while len(body) < need:
            chunk = sock.recv(4096)
            if not chunk:
                break
            body += chunk
    sock.close()
    return json.loads(body.decode())


def ws_connect(url):
    # url like ws://127.0.0.1:9222/devtools/page/ABC
    # url like ws://127.0.0.1:9222/devtools/page/ABC
    rest = url.split("://", 1)[1]
    hostport, _, tail = rest.partition("/")
    host, port = hostport.rsplit(":", 1)
    path = "/" + tail
    sock = socket.create_connection((host, int(port)), timeout=TIMEOUT)
    key = base64.b64encode(os.urandom(16)).decode()
    req = (f"GET {path} HTTP/1.1\r\nHost: {host}:{port}\r\n"
           "Upgrade: websocket\r\nConnection: Upgrade\r\n"
           f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n")
    sock.sendall(req.encode())
    resp = b""
    while b"\r\n\r\n" not in resp:
        resp += sock.recv(4096)
    if b"101" not in resp.split(b"\r\n")[0]:
        raise RuntimeError("ws handshake failed: " + resp[:200].decode(errors="replace"))
    return sock


def ws_send(sock, payload):
    data = json.dumps(payload).encode()
    mask = os.urandom(4)
    hdr = bytearray([0x81])
    n = len(data)
    if n < 126:
        hdr.append(0x80 | n)
    elif n < 65536:
        hdr.append(0x80 | 126); hdr += struct.pack(">H", n)
    else:
        hdr.append(0x80 | 127); hdr += struct.pack(">Q", n)
    hdr += mask
    sock.sendall(bytes(hdr) + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))


def ws_recv(sock):
    def rec(n):
        buf = b""
        while len(buf) < n:
            chunk = sock.recv(n - len(buf))
            if not chunk:
                raise RuntimeError("socket closed")
            buf += chunk
        return buf
    b1, b2 = rec(2)
    ln = b2 & 0x7F
    if ln == 126:
        ln = struct.unpack(">H", rec(2))[0]
    elif ln == 127:
        ln = struct.unpack(">Q", rec(8))[0]
    mask = rec(4) if b2 & 0x80 else b""
    payload = rec(ln)
    if mask:
        payload = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
    return json.loads(payload.decode())


def shot(out_path):
    page_id = os.environ.get("CDP_PAGE_ID")
    if not page_id:
        raise RuntimeError("CDP_PAGE_ID required for --shot")
    sock = ws_connect(f"ws://{HOST}:{PORT}/devtools/page/{page_id}")
    ws_send(sock, {"id": 1, "method": "Page.captureScreenshot",
                   "params": {"format": "png"}})
    while True:
        msg = ws_recv(sock)
        if msg.get("id") == 1:
            data = msg["result"]["data"]
            import base64 as b64
            with open(out_path, "wb") as f:
                f.write(b64.b64decode(data))
            print(f"saved {out_path} ({len(b64.b64decode(data))} bytes)")
            break
    sock.close()


def main():
    if len(sys.argv) > 2 and sys.argv[1] == "--shot":
        shot(sys.argv[2])
        return
    js = sys.argv[1]
    ws_url = os.environ.get("CDP_WS_URL")
    if ws_url:
        page = {"webSocketDebuggerUrl": ws_url}
    else:
        page_id = os.environ.get("CDP_PAGE_ID")
        if page_id:
            page = {"webSocketDebuggerUrl": f"ws://{HOST}:{PORT}/devtools/page/{page_id}"}
        else:
            # The devtools HTTP endpoint is flaky on this WebView (responded once,
            # then hangs); retry a few times before giving up.
            page = None
            for _ in range(4):
                try:
                    pages = http_json("/json")
                    page = next((p for p in pages if p.get("type") == "page"), None)
                    if page:
                        break
                except Exception:
                    import time; time.sleep(2)
            if page is None:
                raise RuntimeError("no page target reachable")
    sock = ws_connect(page["webSocketDebuggerUrl"])
    ws_send(sock, {"id": 1, "method": "Runtime.evaluate",
                   "params": {"expression": js, "returnByValue": True,
                              "awaitPromise": True}})
    while True:
        msg = ws_recv(sock)
        if msg.get("id") == 1:
            print(json.dumps(msg.get("result", {}).get("result", {}), ensure_ascii=False)[:4000])
            break
    sock.close()


if __name__ == "__main__":
    main()
