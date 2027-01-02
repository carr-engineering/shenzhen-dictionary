// When does each sound of a recorded syllable happen? Lines every clip of the app up with our own scorer and with the
// voice itself (loudness and pitch), so that the drawn mouth moves with the recording.
// usage: node timings.mjs   -> timings.json { "zhang1": [length, open, voice, end, heardAsInitial?, heardAsTone?] }, in milliseconds
import { readFileSync as read, writeFileSync, readdirSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { Worker, isMainThread, parentPort, workerData } from "node:worker_threads";
const S = "/Users/marc/Documents/code/shenzhen-pronunciation/web/", CLIPS = new URL("../../pipeline/out/packs/audio/cmn-syl/", import.meta.url).pathname;
const { features, openNet, score, split, judge } = await import(S + "engine.js");
const names = readdirSync(CLIPS).filter(f => f.endsWith(".ogg")).map(f => f.slice(0, -4)).sort(), W = 5;
if (isMainThread) {
  const out = {};
  await Promise.all(Array.from({ length: W }, (_, i) => new Promise((ok, no) => new Worker(new URL(import.meta.url), { workerData: i }).on("error", no).on("message", m => { Object.assign(out, m); ok(); }))));
  const sorted = Object.fromEntries(names.filter(n => out[n]).map(n => [n, out[n]]));
  writeFileSync(new URL("timings.json", import.meta.url), "{\n" + Object.entries(sorted).map(([k, v]) => ` "${k}": ${JSON.stringify(v)}`).join(",\n") + "\n}\n");
  const v = Object.values(sorted); console.log(v.length, "of", names.length, "clips;", v.filter(x => x[4] !== "right").length, "initials,", v.filter(x => x[5] !== "right").length, "finals,", v.filter(x => x[6] !== "right").length, "tones not judged right");
} else {
  const M = JSON.parse(read(S + "data/models.json")), V = M.versions.at(-1), nets = V.tone.map(n => { const b = read(`${S}data/${n}.bin`); return openNet(b.buffer.slice(b.byteOffset, b.byteOffset + b.length), M.nets[n]); });
  const out = {};
  names.forEach((n, i) => {
    if (i % W !== workerData) return;
    const raw = execFileSync("ffmpeg", ["-v", "error", "-i", CLIPS + n + ".ogg", "-ac", "1", "-ar", "16000", "-f", "f32le", "-"], { maxBuffer: 1 << 26 });
    const clip = new Float32Array(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.length)), pad = 3200, x = new Float32Array(clip.length + 2 * pad); x.set(clip, pad);
    const s = split(n); if (!s) { console.log("not a syllable", n); return; }
    const f = features(x), q = score(nets, nets, f, [[n]], V.wide, new Map(), V.tables)?.[0];
    const db = Array.from({ length: Math.floor(clip.length / 80) }, (_, t) => { let e = 0; for (let k = 0; k < 160 && t * 80 + k < clip.length; k++) e += clip[t * 80 + k] ** 2; return 10 * Math.log10(e / 160 + 1e-10); });   // every 5 ms
    const top = Math.max(...db), on = db.findIndex(v => v > top - 38), off = db.length - [...db].reverse().findIndex(v => v > top - 34);
    const hz = f.pitch ?? f.hz, voiced = []; if (hz) for (let t = 0; t < hz.length; t++) if (hz[t] > 0) voiced.push(t * 10 - 200);
    const first = voiced.find((t, k) => t >= -10 && voiced[k + 2] === t + 20);
    out[n] = [Math.round(clip.length / 16), on * 5, first ?? null, off * 5, q && q.ini ? judge(q.ini, V.limits.ini).state : "right", q && q.fin ? judge(q.fin, V.limits.fin).state : "missing", q && q.tone ? judge(q.tone, V.limits.tone).state : "missing", q ? q.start * 20 - 200 : null, q?.toneSpan ? q.toneSpan[0] * 20 - 200 : null, q ? q.end * 20 - 200 : null];
  });
  parentPort.postMessage(out);
}
