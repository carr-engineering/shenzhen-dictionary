"""Renders szdict.com's word pages on request (GLB-113, ARCH-146).

A word page exists for every headword and reading in each script of each mode, about 580,000 of
them. They are never written to disk: this service renders each one from the live release's datasets
with that release's templates (generate.py beside this file), in well under a millisecond.

    python3 server.py --release /var/www/szdict/current                 # behind Caddy (port 8766)
    python3 server.py --release <dist> --preview --port 8090            # the whole site, locally

Routes (everything else is Caddy's, see app/README.md, "Static pages"):
  /{zh|yue}-{hans|hant}/word/{headword}/{reading}   the word's page; 404 page when no entry matches
  /{zh|yue}-{hans|hant}/word/{headword}             301 to its word when it is one, a page listing its
                                                    words when several readings share it, else 404
  /{zh|yue}/word/{natural-key}                      301 to the word URL (links of the earlier form)
  /en/word/{headword}                               the English word's page (packs/english.db, GLB-116);
                                                    301 to the headword's own spelling for another
                                                    spelling or an inflected form; 404 otherwise
  /{zh|yue}-{hans|hant}/word/{headword}/{reading}/practice.pdf   the word's practice sheet (MED-090)
  /{mode}/grammar/{slug}-{id}                       a grammar lesson (packs/grammar.db, GLB-117);
                                                    301 to its own slug for any other; 404 otherwise
  any of them with ?app                             the app shell (index.html), for the handover
  any of them with ?hl=zh-Hans|zh-Hant              the page in that interface language (GLB-115)

It runs from the live release (current/pages/_renderer/) and follows `current`: when that link moves to
another release it restarts itself, so the new release's code and data are loaded. Caddy holds requests
while it starts (a few seconds). No requests are logged.

--preview also serves what Caddy serves on szdict.com (the distribution, the fixed pages, the app
shell for the app's own routes), so the site can be tried locally exactly as deployed.

The app opens only when the visitor asks for it (GLB-113): a route with a page is that page, and the
app shell serves it only with ?app (the "Web app" button, or the page handing over once the dictionary
is stored). /zh/search?q= is the mode's home page, which runs the search. Only routes without any page
(/settings, /voice, /yue/hsk, /zh/hsk/more, the radicals) are always the app shell; any other unknown path is the 404 page.
"""
from __future__ import annotations

import argparse
from email.utils import formatdate
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import mimetypes
import os
from pathlib import Path
import re
import sys
import threading
import time
import traceback
import unicodedata
from urllib.parse import parse_qs, quote, unquote, urlsplit

import generate
import ui

WORD = re.compile(r"^/(zh|yue)-(hans|hant)/word/([^/]+)/([^/]+)/?$")
PRACTICE = re.compile(r"^/(zh|yue)-(hans|hant)/word/([^/]+)/([^/]+)/practice[.]pdf$")
HEADWORD = re.compile(r"^/(zh|yue)-(hans|hant)/word/([^/]+)/?$")
LEGACY = re.compile(r"^/(zh|yue)/word/([0-9a-f]{16})/?$")
# Matched on the path as sent (a headword may hold an encoded "/"), then decoded.
ENGLISH = re.compile(r"^/en/word/([^/]+)/?$")
LESSON = re.compile(r"^/(zh|yue)/grammar/([^/]+)/?$")
# Fixed pages with a Chinese version under pages/_hl/{lang}/ (Caddy's @hlPage, GLB-115).
HL_PAGE = re.compile(r"^/(|zh|yue|zh/hsk|zh/hsk/[1-7]|reading|ocr|credits)/?$")
# Routes of the app without any page: always the app shell (GLB-110).
APP_ONLY = re.compile(r"^/(settings|voice|yue/hsk(/[1-7])?|(zh|yue)/hsk/more|(zh|yue)/radicals(/[0-9]{1,3})?|(zh|yue)/history)/?$")
# Routes that have a page: with ?app the app shell serves them (the handover, GLB-113).
APP_ROUTE = re.compile(r"^/(|zh|yue|zh/hsk(/[1-7])?|reading|ocr|privacy|(zh|yue)/search|en/word/[^/]+|(zh|yue)/grammar/[^/]+)/?$")
# The app's search route without ?app: the mode's home page, which runs the search itself.
SEARCH = re.compile(r"^/(zh|yue)/search/?$")
WATCH_SECONDS = 5
TYPES = {".wasm": "application/wasm", ".js": "text/javascript", ".mjs": "text/javascript", ".json": "application/json",
         ".webmanifest": "application/manifest+json", ".ogg": "audio/ogg", ".otf": "font/otf", ".svg": "image/svg+xml",
         ".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".txt": "text/plain; charset=utf-8",
         ".xml": "application/xml", ".gz": "application/gzip", ".db": "application/octet-stream"}


class Release:
    """One release's datasets and fixed pages, read once at start."""

    def __init__(self, root: Path):
        self.root = root
        self.name = root.name
        generate.Assets.compute(root / "pages" / "assets")
        self.datasets = {code: generate.Dataset(root / "data", generate.MODES[code]) for code in ("zh", "yue")}
        english = root / "data" / "packs" / "english.db"
        self.english = generate.EnglishDataset(english) if english.is_file() else None
        grammar = root / "data" / "packs" / "grammar.db"
        self.grammar = generate.GrammarDataset(grammar) if grammar.is_file() else None
        pages = root / "pages"
        self.not_found = {lang: (generate.lang_root(pages, lang) / "404.html").read_bytes()
                          for lang in ui.LANGS if (generate.lang_root(pages, lang) / "404.html").is_file()}
        self.etag = f'"{self.name}-{generate.Assets.version}"'
        # Practice sheets (MED-090) need reportlab and fontTools; without them their URLs answer 404.
        try:
            import practice_sheet
            self.sheets = practice_sheet.PracticeSheets(root, generate, self.datasets)
        except ImportError as error:
            print(f"practice sheets off: {error}", file=sys.stderr, flush=True)
            self.sheets = None

    def not_found_page(self, lang: str) -> bytes:
        return self.not_found.get(lang) or self.not_found[ui.DEFAULT]

    def word(self, mode: str, script: str, head: str, slug: str, lang: str = ui.DEFAULT) -> bytes | None:
        html = generate.render_word(self.datasets[mode], script, head, slug, lang, self.grammar)
        return html.encode("utf-8") if html is not None else None

    def english_word(self, word: str, lang: str = ui.DEFAULT) -> tuple[bytes | None, str | None]:
        """(page, None), (None, URL to redirect to) or (None, None) for /en/word/{word}."""
        if self.english is None:
            return None, None
        row, other = self.english.resolve(word)
        if row is not None:
            with ui.language(lang):
                return generate.english_page(self.english, row).encode("utf-8"), None
        return None, quote(generate.en_word_url(other), safe="/-._~%") if other else None

    def lesson(self, mode: str, segment: str, lang: str = ui.DEFAULT) -> tuple[bytes | None, str | None]:
        """(page, None), (None, URL to redirect to) or (None, None) for /{mode}/grammar/{segment}."""
        lesson = self.grammar.resolve(segment) if self.grammar else None
        if lesson is None:
            return None, None
        if lesson.url_in(mode) != f"/{mode}/grammar/{segment}":
            return None, lesson.url_in(mode)
        return generate.render_lesson(self.datasets[mode], self.grammar, lesson, lang).encode("utf-8"), None

    def legacy(self, mode: str, key: str) -> str | None:
        e = self.datasets[mode].by_key(key)
        return quote(e.url, safe="/-._~%") if e else None


class Handler(BaseHTTPRequestHandler):
    server_version = "szdict-pages"
    release: Release
    preview = False

    def do_GET(self):
        self.respond(body=True)

    def do_HEAD(self):
        self.respond(body=False)

    def log_message(self, *args):  # no request log (GLB-112)
        pass

    def respond(self, body: bool) -> None:
        try:
            parts = urlsplit(self.path)
            path = unquote(parts.path)
            query = parse_qs(parts.query, keep_blank_values=True)
            lang = ui.parse_hl((query.get("hl") or [""])[0]) or ui.DEFAULT
            self.lang = lang
            etag = f'{self.release.etag[:-1]}-{lang}"'
            practice = PRACTICE.match(path)
            if practice:
                return self.practice(*practice.groups(), query, body)
            word, legacy, headword = WORD.match(path), LEGACY.match(path), HEADWORD.match(path)
            english, lesson = ENGLISH.match(parts.path), LESSON.match(path)
            if (word or legacy or headword or english or lesson) and "app" in query:
                return self.file(self.release.root / "index.html", body, cache="no-cache")
            if word or english or lesson:
                target = None
                if word:
                    mode, script, head, slug = word.groups()
                    html = self.release.word(mode, script, unicodedata.normalize("NFC", head), slug, lang)
                elif lesson:
                    html, target = self.release.lesson(*lesson.groups(), lang)
                else:
                    html, target = self.release.english_word(unicodedata.normalize("NFC", unquote(english.group(1))), lang)
                if target:
                    return self.send(301, b"", None, False, cache="public, max-age=86400",
                                     extra={"Location": target + ("?" + parts.query if parts.query else "")})
                if html is None:
                    return self.not_found(body)
                if self.headers.get("If-None-Match") == etag:
                    return self.send(304, b"", None, False, cache="public, max-age=3600", etag=etag)
                return self.send(200, html, "text/html; charset=utf-8", body, cache="public, max-age=3600", etag=etag)
            if headword:
                mode, script, head = headword.groups()
                found = generate.render_headword(self.release.datasets[mode], script, unicodedata.normalize("NFC", head), lang)
                if found is None:
                    return self.not_found(body)
                kind, value = found
                if kind == "redirect":
                    return self.send(301, b"", None, False, cache="public, max-age=3600",
                                     extra={"Location": quote(value, safe="/-._~") + ("?" + parts.query if parts.query else "")})
                return self.send(200, value.encode("utf-8"), "text/html; charset=utf-8", body, cache="public, max-age=3600",
                                 etag=etag)
            if legacy:
                target = self.release.legacy(*legacy.groups())
                if target is None:
                    return self.not_found(body)
                return self.send(301, b"", None, False, cache="public, max-age=86400",
                                 extra={"Location": target + ("?" + parts.query if parts.query else "")})
            if self.preview:
                return self.static(path, body)
            return self.not_found(body)
        except BrokenPipeError:
            pass
        except Exception:
            traceback.print_exc()
            self.send(500, b"Internal error", "text/plain; charset=utf-8", body, cache="no-cache")

    def practice(self, mode: str, script: str, head: str, slug: str, query: dict, body: bool) -> None:
        """MED-090: the word's stroke order practice sheet, A4 unless ?paper=letter."""
        paper = "letter" if query.get("paper", [""])[0].lower() == "letter" else "a4"
        head = unicodedata.normalize("NFC", head)
        data = self.release.sheets.pdf(mode, script, head, slug, paper) if self.release.sheets else None
        if data is None:
            return self.not_found(body)
        name = quote(f"{head}-{slug}-practice.pdf")
        return self.send(200, data, "application/pdf", body, cache="public, max-age=86400", etag=self.release.etag,
                         extra={"Content-Disposition": f"inline; filename*=UTF-8''{name}"})

    def not_found(self, body: bool) -> None:
        page = self.release.not_found_page(getattr(self, "lang", ui.DEFAULT))
        return self.send(404, page, "text/html; charset=utf-8", body, cache="no-cache")

    # --preview: Caddy's part (app/README.md, "Static pages"), without compression or long caching.
    def static(self, path: str, body: bool) -> None:
        root, pages = self.release.root, self.release.root / "pages"
        if "app" in parse_qs(urlsplit(self.path).query, keep_blank_values=True) and APP_ROUTE.match(path):
            return self.file(root / "index.html", body)
        if path.startswith(("/pages/", "/_renderer", "/_hl")) or ".." in path:
            return self.not_found(body)
        if APP_ONLY.match(path):
            return self.file(root / "index.html", body)
        search = SEARCH.match(path)
        if search:
            return self.file(generate.lang_root(pages, getattr(self, "lang", ui.DEFAULT)) / f"{search.group(1)}.html", body)
        clean = path.strip("/")
        # Caddy's @hlRoot / @hlPage: a fixed page asked in Chinese is its version under pages/_hl/{lang}/.
        lang = getattr(self, "lang", ui.DEFAULT)
        if lang != ui.DEFAULT and HL_PAGE.match(path):
            variant = generate.page_file(generate.lang_root(pages, lang), "/" + clean)
            if variant.is_file():
                return self.file(variant, body)
        # Caddy: "/" → /pages/index.html; else try_files {path} /pages{path}.html /pages{path}/index.html /pages{path}.
        # The release's own files come first: /index.html is the app shell, never the home page.
        if clean == "":
            candidates = [pages / "index.html"]
        else:
            candidates = [root / clean, pages / f"{clean}.html", pages / clean / "index.html", pages / clean]
        if clean == "privacy":
            candidates.append(root / "privacy.html")
        for candidate in candidates:
            if candidate.is_file():
                return self.file(candidate, body)
        return self.not_found(body)

    def file(self, file: Path, body: bool, cache: str = "no-cache") -> None:
        kind = TYPES.get(file.suffix) or mimetypes.guess_type(file.name)[0] or "application/octet-stream"
        self.send(200, file.read_bytes(), kind, body, cache=cache)

    def send(self, status: int, data: bytes, kind: str | None, body: bool, *, cache: str,
             etag: str | None = None, extra: dict[str, str] | None = None) -> None:
        self.send_response(status)
        if kind:
            self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", cache)
        self.send_header("Date", formatdate(usegmt=True))
        if etag:
            self.send_header("ETag", etag)
        for name, value in (extra or {}).items():
            self.send_header(name, value)
        self.end_headers()
        if body and data:
            self.wfile.write(data)


def watch(link: Path, loaded: Path) -> None:
    """Restarts the process (new code, new data) once `link` names another release."""
    while True:
        time.sleep(WATCH_SECONDS)
        try:
            now = link.resolve(strict=True)
        except OSError:
            continue
        if now != loaded:
            print(f"release changed to {now.name}; restarting", file=sys.stderr, flush=True)
            os.execv(sys.executable, [sys.executable, *sys.argv])


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--release", type=Path, required=True, help="the live release (a symlink is followed)")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8766)
    parser.add_argument("--preview", action="store_true", help="also serve the static site, as Caddy does")
    args = parser.parse_args()

    started = time.monotonic()
    root = args.release.resolve(strict=True)
    Handler.release = Release(root)
    Handler.preview = args.preview
    threading.Thread(target=watch, args=(args.release, root), daemon=True).start()
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.daemon_threads = True
    print(f"serving {root.name} on {args.host}:{args.port} (ready in {time.monotonic() - started:.1f} s)",
          file=sys.stderr, flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
