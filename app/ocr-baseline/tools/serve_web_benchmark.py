"""Serve the production Kotlin/Wasm OCR benchmark and collect local JSON results.

Build :ocr-web-benchmark:wasmJsBrowserDevelopmentExecutableDistribution first.
Open http://127.0.0.1:8877/ in a browser. No dataset is uploaded to an external
service: the server binds loopback and writes only the named ignored run folder.
"""
import argparse
import hashlib
import json
import mimetypes
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote, unquote, urlparse


ROOT = Path(__file__).resolve().parents[1]
APP = ROOT.parent


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--port", type=int, default=8877)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--runtime", default="browser ONNX Runtime Web WASM SIMD (one thread)",
                    help="Recorded runtime label; override when evaluating a legacy build")
    ap.add_argument("--offline-models", action="store_true",
                    help="Reject model/manifest requests to verify an offline cache reopen")
    args = ap.parse_args()
    dist = APP / "ocr-web-benchmark/build/dist/wasmJs/developmentExecutable"
    assert (dist / "index.html").exists(), "Build the web benchmark first"
    args.out.mkdir(parents=True, exist_ok=True)
    metadata = args.out / "metadata"; metadata.mkdir(exist_ok=True)
    files = {}
    models = APP / "recognition/src/androidMain/assets/models/ocr"
    runtime = APP / "recognition/web-runtime"
    for p in [*models.glob("*.tflite"), *models.glob("*-labels.txt"), *runtime.glob("tflite_web_api_cc_simd.*")]:
        name = ("runtime/" if p.parent == runtime else "ocr/") + p.name
        files[name] = p
    for p in (APP / "recognition/src/androidMain/assets/models/ocr2").glob("*"):
        if p.suffix in ('.onnx', '.txt'):
            files['ocr2/' + p.name] = p
    for p in (APP / "recognition/web-ort-runtime").glob("*"):
        if p.is_file():
            files['ort-runtime/' + p.name] = p
    manifest = {"sets": {"ocr": sorted(files)}, "files": {n: {"size": p.stat().st_size, "sha256": hashlib.sha256(p.read_bytes()).hexdigest()} for n, p in files.items()}}
    manifest['sets']['ocr'] = sorted(n for n in files if n.startswith(('ocr/', 'runtime/')))
    manifest['sets']['ocr2'] = sorted(n for n in files if n.startswith(('ocr2/', 'ort-runtime/')))
    manifest["version"] = hashlib.sha256(json.dumps(manifest, sort_keys=True).encode()).hexdigest()[:16]
    source = list((APP / "recognition/src/commonMain").rglob("*.kt")) + list((APP / "recognition/src/wasmJsMain").rglob("*.kt")) + list((APP / "ocr-web-benchmark/src").rglob("*.kt")) + [APP / "composeApp/src/wasmJsMain/resources/recognition-worker.js"]
    hashes = {str(p.relative_to(APP)): hashlib.sha256(p.read_bytes()).hexdigest() for p in source}
    hashes.update({str(p.relative_to(APP)): hashlib.sha256(p.read_bytes()).hexdigest() for p in dist.glob("*") if p.is_file()})
    previous = metadata / "source-manifest.json"
    if previous.exists() and json.loads(previous.read_text()) != hashes:
        raise ValueError("Source/build changed; use a new output directory")
    previous.write_text(json.dumps(hashes, indent=2) + "\n")
    (metadata / "model-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    names = (ROOT / "results/rects-0-before/sample.txt").read_text().splitlines()
    cases = []
    index = {}
    for group, directory, baseline, selected in [
        ("rects", ROOT / "data/rects/img", ROOT / "results/rects-0-before", names),
        ("photos", Path("/Users/marc/Documents/code/paste"), ROOT / "results/photos-0-before", sorted(p.name for p in Path("/Users/marc/Documents/code/paste").iterdir() if p.suffix.lower() in (".png", ".jpg", ".jpeg"))),
    ]:
        if args.limit:
            selected = selected[:args.limit]
        for name in selected:
            key = f"{group}/{name}"
            index[key] = (directory / name, baseline / (name + ".json"), args.out / group / (name + ".json"))
            cases.append({"file": name, "group": group, "url": "/image/" + quote(key), "result": "/result/" + quote(key)})
    (metadata / "sample.json").write_text(json.dumps(cases, indent=2) + "\n")
    started = time.time()
    state = {"received": sum(item[2].exists() for item in index.values()), "total": len(cases), "done": False, "failed": None,
             "model_files_served": 0, "model_requests_denied": 0, "offline_models": args.offline_models}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *values):
            pass

        def send(self, body, mime="application/json", code=200):
            if not isinstance(body, bytes):
                body = json.dumps(body, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers(); self.wfile.write(body)

        def do_GET(self):
            path = unquote(urlparse(self.path).path)
            if path.startswith("/models/") and args.offline_models:
                state["model_requests_denied"] += 1
                return self.send({"error": "Models deliberately offline for cache verification"}, code=503)
            if path == "/benchmark-config.json":
                pending = [c for c in cases if not index[c["group"] + "/" + c["file"]][2].exists()]
                return self.send({"cases": pending})
            if path == "/status":
                return self.send({**state, "elapsed_seconds": time.time() - started})
            if path == "/models/manifest.json":
                return self.send(manifest)
            if path.startswith("/image/"):
                item = index.get(path[len("/image/"):]); p = item[0] if item else None
            elif path.startswith("/models/"):
                p = files.get(path[len("/models/"):])
            elif path == "/recognition-worker.js":
                p = APP / "composeApp/src/wasmJsMain/resources/recognition-worker.js"
            else:
                p = dist / (path.lstrip("/") or "index.html")
                if not p.resolve().is_relative_to(dist.resolve()):
                    p = None
            if p is None or not p.is_file():
                return self.send({"error": "not found"}, code=404)
            if path.startswith("/models/"):
                state["model_files_served"] += 1
            return self.send(p.read_bytes(), mimetypes.guess_type(p.name)[0] or "application/octet-stream")

        def do_POST(self):
            path = unquote(urlparse(self.path).path)
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size < 20_000_000:
                return self.send({"error": "invalid size"}, code=400)
            try:
                result = json.loads(self.rfile.read(size))
                if path in ("/done", "/failed"):
                    state["done"] = path == "/done"
                    state["failed"] = result.get("error")
                    (metadata / "status.json").write_text(json.dumps(state, indent=2) + "\n")
                    print(json.dumps(state), flush=True)
                    return self.send({"ok": True})
                item = index.get(path.removeprefix("/result/")) if path.startswith("/result/") else None
                if item is None:
                    raise ValueError("Unknown image")
                reference = json.loads(item[1].read_text())
                assert result["file"] == reference["file"]
                assert (result["width"], result["height"]) == (reference["width"], reference["height"]), "Browser/reference dimensions differ"
                result.update(scale=reference.get("scale", 1.0), mlkit=reference["mlkit"], runtime=args.runtime)
                item[2].parent.mkdir(exist_ok=True)
                item[2].write_text(json.dumps(result, ensure_ascii=False) + "\n")
                state["received"] += 1
                if state["received"] % 10 == 0:
                    print(f"{state['received']}/{state['total']} {result['file']}", flush=True)
                return self.send({"ok": True})
            except Exception as e:
                print(f"RESULT ERROR: {e}", flush=True)
                return self.send({"error": str(e)}, code=400)

    print(f"http://127.0.0.1:{args.port}/ — {len(cases)} cases → {args.out}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
