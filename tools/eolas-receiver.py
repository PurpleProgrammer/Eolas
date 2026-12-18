#!/usr/bin/env python3
"""Eolas receiver: takes book scans from the Eolas app over the local Wi-Fi.

Every book lands in its own subfolder of the base folder:
    <base>\\<Book title>\\scans\\<zip parts>
    <base>\\<Book title>\\Request.txt   (the request text for Claude)

Base folder: first argument, otherwise the parent of the folder this script is in
(script in D:\\Claude\\E-Books\\_eolas  ->  books in D:\\Claude\\E-Books).

By default the receiver closes itself after one complete book (--stay keeps it running).
On first start a 6-digit pairing code is created and shown. Enter it once in Eolas.
Only Python's standard library is used.
"""
import json, os, random, re, socket, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

TCP_PORT = 47124
UDP_PORT = 47123
HERE = os.path.dirname(os.path.abspath(__file__))
ARGS = [x for x in sys.argv[1:] if not x.startswith("--")]
EXIT_AFTER_BOOK = "--stay" not in sys.argv   # default: close itself once a book has arrived completely
BASE = os.path.abspath(ARGS[0]) if ARGS else os.path.dirname(HERE)
CONF = os.path.join(HERE, "eolas-receiver.json")


def load_conf():
    try:
        with open(CONF, encoding="utf-8") as f:
            c = json.load(f)
        if re.fullmatch(r"\d{6}", str(c.get("code", ""))):
            return c
    except Exception:
        pass
    c = {"code": "%06d" % random.SystemRandom().randint(0, 999999)}
    with open(CONF, "w", encoding="utf-8") as f:
        json.dump(c, f)
    return c


CODE = load_conf()["code"]


def safe(name, fallback):
    t = re.sub(r"[^\w .,()'&-]", "", name or "", flags=re.UNICODE).strip(" .")
    return t[:80].strip(" .") or fallback


def log(msg):
    print(time.strftime("%H:%M:%S"), msg, flush=True)


class Handler(BaseHTTPRequestHandler):
    server_version = "EolasReceiver/1"

    def log_message(self, *a):
        pass

    def reply(self, code, obj):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def authorized(self):
        if self.headers.get("X-Eolas-Code", "") == CODE:
            return True
        self.reply(401, {"error": "wrong pairing code"})
        return False

    def params(self):
        q = parse_qs(urlparse(self.path).query)
        return {k: v[0] for k, v in q.items()}

    def book_dir(self, p):
        d = os.path.join(BASE, safe(p.get("book"), "Book"))
        os.makedirs(os.path.join(d, "scans"), exist_ok=True)
        return d

    def do_GET(self):
        if urlparse(self.path).path != "/ping":
            return self.reply(404, {"error": "not found"})
        if self.authorized():
            self.reply(200, {"ok": True, "host": socket.gethostname(), "base": BASE})

    def do_PUT(self):
        if urlparse(self.path).path != "/upload":
            return self.reply(404, {"error": "not found"})
        if not self.authorized():
            return
        p = self.params()
        d = self.book_dir(p)
        scans = os.path.join(d, "scans")
        if p.get("first") == "1":
            for f in os.listdir(scans):
                if f.lower().endswith(".zip"):
                    os.remove(os.path.join(scans, f))
        name = safe(p.get("name"), "part.zip")
        if not name.lower().endswith(".zip"):
            name += ".zip"
        left = int(self.headers.get("Content-Length", "0"))
        tmp = os.path.join(scans, name + ".part")
        with open(tmp, "wb") as f:
            while left > 0:
                chunk = self.rfile.read(min(left, 1 << 20))
                if not chunk:
                    break
                f.write(chunk)
                left -= len(chunk)
        if left > 0:
            os.remove(tmp)
            return self.reply(400, {"error": "upload incomplete"})
        os.replace(tmp, os.path.join(scans, name))
        log("received %s / %s" % (os.path.basename(d), name))
        self.reply(200, {"ok": True})

    def do_POST(self):
        if urlparse(self.path).path != "/done":
            return self.reply(404, {"error": "not found"})
        if not self.authorized():
            return
        d = self.book_dir(self.params())
        n = int(self.headers.get("Content-Length", "0"))
        text = self.rfile.read(n).decode("utf-8", "replace")
        with open(os.path.join(d, "Request.txt"), "w", encoding="utf-8") as f:
            f.write(text)
        log("book complete: %s" % d)
        self.reply(200, {"ok": True, "path": d})
        if EXIT_AFTER_BOOK:
            log("closing (one book per start, use --stay to keep running)")
            threading.Thread(target=self.server.shutdown, daemon=True).start()


def udp_loop():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("", UDP_PORT))
    while True:
        data, addr = s.recvfrom(256)
        if data.strip() == b"EOLAS-DISCOVER":
            s.sendto(("EOLAS-HERE %d %s" % (TCP_PORT, socket.gethostname())).encode(), addr)


def local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("192.168.0.1", 9))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "?"


def main():
    os.makedirs(BASE, exist_ok=True)
    threading.Thread(target=udp_loop, daemon=True).start()
    srv = ThreadingHTTPServer(("0.0.0.0", TCP_PORT), Handler)
    print("Eolas receiver is running.")
    print("  Books go to : %s" % BASE)
    print("  Pairing code: %s   (enter it once in Eolas)" % CODE)
    print("  IP address  : %s   (only needed if Eolas does not find the PC)" % local_ip())
    if EXIT_AFTER_BOOK:
        print("  The receiver closes itself once a book has arrived completely.")
    else:
        print("  Leave this window open. Close it to stop.")
    srv.serve_forever()


if __name__ == "__main__":
    main()
