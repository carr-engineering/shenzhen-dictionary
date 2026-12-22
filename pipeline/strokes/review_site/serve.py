"""Loopback review server. Snapshot is read-only. Decisions are append-only."""

import argparse
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import os
import re
from contextlib import closing
import sqlite3
from threading import Lock
from urllib.parse import urlsplit, unquote

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / "out/hanzi-review"
ASSETS = {
    "index.html": "text/html",
    "explore.html": "text/html",
    "style.css": "text/css",
    "app.js": "text/javascript",
    "card.css": "text/css",
    "card.js": "text/javascript",
}
lock = Lock()


def encoded(v):
    return json.dumps(v, ensure_ascii=False, separators=(",", ":")).encode("utf8")


def choices(r):
    opts = ["Comment only", "Needs investigation", "Custom correction"]
    if r["draft"]:
        opts += ["Prefer draft", "Reject draft"]
    elif r["art"]:
        opts.append("Keep shipped drawing")
    if r["seq"]:
        opts.append("Prefer pack structure")
    if r["status"] == "conflict":
        opts.append("Prefer pack stroke map")
    if r["alternate"]:
        opts.append("Prefer AnimCJK playback order")
    opts += list(
        dict.fromkeys("Prefer " + x["source"] + " · " + x["label"] for x in r["refs"])
    )
    return opts


def snapshot(key, index=False):
    with closing(sqlite3.connect((OUT / "snapshot.db").as_uri() + "?mode=ro", uri=True)) as db:
        row = db.execute(
            "select data from info where key=?"
            if index
            else "select data from records where c=?",
            (key,),
        ).fetchone()
    if not row:
        raise KeyError(key)
    return json.loads(row[0])


class History:
    def __init__(self, path):
        self.path = path
        self.rows = (
            [json.loads(s) for s in path.read_text().splitlines() if s]
            if path.exists()
            else []
        )

    def save(self, request, r):
        note = request["note"].strip()
        if not note or len(note) > 8000 or request["choice"] not in choices(r):
            raise ValueError("Provide a short explanation and a valid decision.")
        previous = [x for x in self.rows if x["c"] == r["c"]]
        if request["fingerprint"] != r["fingerprint"] or request["revision"] != len(
            previous
        ):
            raise RuntimeError(
                "The evidence or review changed. Copy your note and reload before saving."
            )
        item = dict(
            c=r["c"],
            revision=len(previous) + 1,
            time=datetime.now(timezone.utc).isoformat(),
            fingerprint=r["fingerprint"],
            choice=request["choice"],
            note=note,
            evidence={
                k: r[k]
                for k in (
                    "status",
                    "artwork",
                    "layer",
                    "labels",
                    "owners",
                    "radIds",
                    "parts",
                    "seq",
                    "source",
                    "paths",
                    "refs",
                    "referenceOrder",
                    "flags",
                )
            },
        )
        with self.path.open("ab") as f:
            f.write(encoded(item) + b"\n")
            f.flush()
            os.fsync(f.fileno())
        self.rows.append(item)
        return item


class Handler(BaseHTTPRequestHandler):
    def send(self, data, kind="application/json", code=200):
        self.send_response(code)
        font = kind == "font/woff"
        self.send_header("Content-Type", kind if font else kind + "; charset=utf-8")
        self.send_header("Cache-Control", "private, max-age=31536000, immutable" if font else "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header(
            "Content-Security-Policy",
            "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; object-src 'none'",
        )
        self.send_header("Content-Length", str(len(data)))
        if self.path == "/export.json":
            self.send_header(
                "Content-Disposition", 'attachment; filename="hanzi-decisions.json"'
            )
        self.end_headers()
        self.wfile.write(data)

    def local(self):
        return self.headers.get("Host") in (
            "127.0.0.1:" + str(self.server.server_port),
            "localhost:" + str(self.server.server_port),
        )

    def do_GET(self):
        if not self.local():
            return self.send_error(403)
        name = unquote(urlsplit(self.path).path[1:]) or "index.html"
        try:
            if name in ("fonts/han.css", "fonts/license.txt"):
                return self.send((OUT / name).read_bytes(), "text/css" if name.endswith(".css") else "text/plain")
            if re.fullmatch(r"fonts/han-[0-9a-f]{20}\.woff", name):
                return self.send((OUT / name).read_bytes(), "font/woff")
            if name in ASSETS:
                return self.send((HERE / name).read_bytes(), ASSETS[name])
            if name in ("readings.csv", "gaps.csv", "summary.json"):
                return self.send(
                    (OUT / name).read_bytes(),
                    "text/csv" if name.endswith("csv") else "application/json",
                )
            if name == "index.json":
                with lock:
                    saved = {
                        x["c"]: x["fingerprint"][:16] for x in self.server.history.rows
                    }
                return self.send(
                    encoded(dict(rows=snapshot("index", True), saved=saved))
                )
            if name == "export.json":
                with lock:
                    body = encoded(self.server.history.rows)
                return self.send(body)
            if name.startswith("record/") and len(name) == 8:
                r = snapshot(name[-1])
                with lock:
                    r["history"] = [
                        x for x in self.server.history.rows if x["c"] == r["c"]
                    ]
                r["choices"] = choices(r)
                return self.send(encoded(r))
        except (KeyError, FileNotFoundError):
            pass
        self.send_error(404)

    def do_POST(self):
        if (
            not self.local()
            or self.path != "/decision"
            or self.headers.get("Origin") != "http://" + self.headers["Host"]
            or self.headers.get_content_type() != "application/json"
        ):
            return self.send_error(403)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size < 64000:
                raise ValueError("Size")
            request = json.loads(self.rfile.read(size))
            if not isinstance(request.get("c"), str) or len(request["c"]) != 1:
                raise ValueError("Character")
            r = snapshot(request["c"])
            with lock:
                item = self.server.history.save(request, r)
            self.send(encoded(item))
        except RuntimeError as e:
            self.send(encoded(str(e)), code=409)
        except (KeyError, ValueError, TypeError, AttributeError):
            self.send(
                encoded(
                    "Check your choice and enter a reason of up to 8,000 characters."
                ),
                code=400,
            )
        except OSError:
            self.send(
                encoded(
                    "Could not write the decision file. Your note is still in the editor."
                ),
                code=500,
            )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8433)
    parser.add_argument("--history", type=Path, default=HERE / "decisions.jsonl")
    args = parser.parse_args()
    snapshot("summary", True)
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    server.history = History(args.history)
    print("http://127.0.0.1:" + str(server.server_port), flush=True)
    server.serve_forever()
