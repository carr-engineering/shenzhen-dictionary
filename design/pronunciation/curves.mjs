// The pitch of the native recordings, on the speaker's own scale from 1 (low) to 5 (high), so that the app draws a tone as it is
// really said and not as a straight line. usage: node curves.mjs [file to keep the raw pitch in]   -> curves.json
// { syllables: { qi1: runs }, words: { xing1_qi1: { at: [[from, to], ...], runs } }, typical: { "3": levels, "2 4": [levels, levels] } }
// A run is [start in ms, level, level, ...], one level each 20 ms; typical levels are 16 steps over the voiced part of the syllable,
// spread is the band that 7 of 10 recordings stay in.
import { readFileSync as read, writeFileSync, readdirSync, existsSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { Worker, isMainThread, parentPort, workerData } from "node:worker_threads";
const S = "/Users/marc/Documents/code/shenzhen-pronunciation/web/", A = new URL("../../pipeline/out/packs/audio/", import.meta.url).pathname, W = 5;
const { features, openNet, score, split } = await import(S + "engine.js");
const have = d => new Set(readdirSync(A + d).filter(f => f.endsWith(".ogg")).map(f => f.slice(0, -4))), J = f => JSON.parse(read(new URL(f, import.meta.url)));
const syl = [...have("cmn-syl")].filter(n => split(n)).sort(), wordClips = have("cmn-word");
const TIMES = J("timings.json"), PAIRS = "jin1_tian1 zhong1_guo2 shen1_ti3 gao1_xing4 ma1_ma5 ming2_tian1 xue2_xi2 niu2_nai3 xue2_xiao4 ming2_zi5 lao3_shi1 qi3_chuang2 ni3_hao3 ma3_shang4 wo3_men5 qi4_che1 di4_tu2 dian4_ying3 zai4_jian4 ba4_ba5".split(" ");
// ALL_WORDS=1: every recorded word, for the app, into curves-all.json (not kept in git: 4 MB, made again in a few minutes).
const ALL = process.env.ALL_WORDS === "1";
const words = ALL ? [...wordClips].filter(w => w.split("_").every(s => split(s))).sort() : [...new Set([...PAIRS, ...Object.values(J("words.json")).flat().map(w => w[2].replaceAll(" ", "_"))])].filter(w => wordClips.has(w) && w.split("_").every(s => split(s))).sort();
const RAW = process.argv[2];
/** How loud each 10 ms are, in dB. */
const loudness = (x, T) => Array.from({ length: T }, (_, t) => { let e = 0; for (let i = t * 160; i < t * 160 + 160 && i < x.length; i++) e += x[i] * x[i]; return 10 * Math.log10(e / 160 + 1e-9); });
/** Where each syllable is in the pitch, in 10 ms frames; the same as `stretches` in the app's PronunciationScorer.kt. */
function areasOf(syl, f, loud) {
  const voiced = i => f.hz[i] > 0;
  const from = syl.map((s, i) => {                         // starts at the pause in the voice before it, if there is one
    const a = Math.max(0, 2 * s.start - 2);
    if (!i) { let b = a; while (b > 0 && voiced(b - 1)) b--; return b; }
    const first = 2 * syl[i - 1].end;
    for (let t = Math.min(f.T - 1, 2 * s.start + 10); t > first; t--) if (!voiced(t)) {
      let back = t; while (back < f.T && !voiced(back)) back++;                      // where the voice returns
      while (t > first && !voiced(t - 1)) t--;
      if (back <= 2 * s.end + 8 && t < 2 * s.start) return Math.max(t, 2 * s.start - 14);   // later: the pause is after this syllable, or its own voice creaks (the 3rd tone of 没有)
    }
    // The voice runs on: a syllable is heard for sure some 60 ms after it began, and where two meet it is a little quieter.
    let best = Math.min(a, 2 * s.start - 1), low = Infinity;
    for (let t = first + 2; t <= 2 * s.start + 1; t++) { const q = loud[t] + .08 * (t - 2 * s.start + 6) ** 2; if (q < low) { low = q; best = t; } }
    return best;
  });
  const top = Math.max(...loud);
  return from.map((a, i) => {                              // ends with the voice, over short breaks only
    const lim = from[i + 1] ?? f.T; let e = a, gap = 0, end = 0;
    for (let t = a; t < lim && (gap < 14 || t < 2 * syl[i].end + 6); t++) if (voiced(t)) { e = t + 1; gap = 0; } else if (e > a) gap++;
    for (let t = Math.max(e, a), quiet = 0; t < Math.min(lim, e + 45) && quiet < 6; t++) if (loud[t] > top - 24) { end = t + 1; quiet = 0; } else quiet++;   // and a voice that creaks or whispers is still heard
    return [a, Math.min(f.T, Math.max(e, end, a + 6))];
  });
}
if (!isMainThread) {
  const M = JSON.parse(read(S + "data/models.json")), V = M.versions.at(-1), nets = V.tone.map(n => { const b = read(`${S}data/${n}.bin`); return openNet(b.buffer.slice(b.byteOffset, b.byteOffset + b.length), M.nets[n]); }), out = [];
  [...syl.map(n => ["cmn-syl/", n]), ...words.map(n => ["cmn-word/", n])].forEach(([d, n], i) => {
    if (i % W !== workerData) return;
    const r = execFileSync("ffmpeg", ["-v", "error", "-i", A + d + n + ".ogg", "-ac", "1", "-ar", "16000", "-f", "f32le", "-"], { maxBuffer: 1 << 26 }), c = new Float32Array(r.buffer.slice(r.byteOffset, r.byteOffset + r.length)), x = new Float32Array(c.length + 6400); x.set(c, 3200);
    const f = features(x), at = d === "cmn-word/" ? score(nets, nets, f, n.split("_").map(s => [s]), V.wide, new Map(), V.tables)?? null : null;
    const areas = at && at.length === n.split("_").length && at.every(q => !q.missing) ? areasOf(at, f, loudness(x, f.T)).map(q => [q[0] * 10 - 200, q[1] * 10 - 200]) : null;
    out.push([d, n, Array.from(f.hz), areas]);
  });
  parentPort.postMessage(out);
} else {
  const all = RAW && existsSync(RAW) ? JSON.parse(read(RAW)) : (await Promise.all(Array.from({ length: W }, (_, i) => new Promise((ok, no) => new Worker(new URL(import.meta.url), { workerData: i }).on("error", no).on("message", ok))))).flat();
  if (RAW) writeFileSync(RAW, JSON.stringify(all));
  const st = h => 12 * Math.log2(h);
  /** Unbroken stretches of pitch, without stray bits and octave slips. */
  function runs(hz) {
    const rs = []; hz.forEach((h, i) => { if (h <= 0) return; const r = rs.at(-1); if (r && r.at(-1) === i - 1 && Math.abs(st(h) - st(hz[i - 1])) < 4) r.push(i); else rs.push([i]); });
    const long = rs.reduce((m, r) => r.length > m.length ? r : m, []), mid = r => st(hz[r[r.length >> 1]]);
    return rs.filter((r, i) => r === long || r.length > 4 && Math.abs(mid(r) - mid(long)) < 9 && (r.length > 8 || !rs[i + 1] || rs[i + 1][0] - r.at(-1) > 6 || Math.abs(st(hz[r.at(-1)]) - st(hz[rs[i + 1][0]])) < 4));
  }
  // The voice moves further in a syllable said alone than in a word, so each kind has its own scale.
  const range = d => { const v = all.filter(a => a[0] === d).flatMap(a => runs(a[2]).flat().map(i => Math.log2(a[2][i]))).sort((a, b) => a - b); return [v[Math.floor(v.length * .05)], v[Math.floor(v.length * .95)]]; }, scale = { "cmn-syl/": range("cmn-syl/"), "cmn-word/": range("cmn-word/") };
  const level = (h, [lo, hi]) => { const l = 1 + 4 * (Math.log2(h) - lo) / (hi - lo); return l > 5 ? 5 + .5 * Math.tanh((l - 5) * 1.2) : l < 1 ? 1 - .5 * Math.tanh((1 - l) * 1.2) : l; }, smooth = v => v.map((_, i) => { let s = 0, w = 0; for (let k = -4; k <= 4; k++) if (v[i + k] !== undefined) { const g = Math.exp(-k * k / 8); s += g * v[i + k]; w += g; } return s / w; });
  const pack = (hz, d) => runs(hz).map(r => { const v = smooth(r.map(i => level(hz[i], scale[d]))); return [r[0] * 10 - 200, ...v.filter((_, i) => i % 2 === 0 || i === v.length - 1 && 0).map(x => Math.round(x * 100) / 100)]; });
  const out = { syllables: {}, words: {}, typical: {}, spread: {} }, sums = {};
  /** 16 levels over the voiced part between two times. */
  const steps = (rs, a, b) => { const p = rs.flatMap(r => r.slice(1).map((l, i) => [r[0] + i * 20, l])).filter(q => q[0] >= a && q[0] <= b); if (p.length < 5) return null; const f = p[0][0], t = p.at(-1)[0]; return Array.from({ length: 16 }, (_, i) => { const x = f + (t - f) * i / 15, k = Math.max(1, p.findIndex(q => q[0] >= x)), [u, v] = [p[k - 1], p[k]]; return u[1] + (v[1] - u[1]) * (x - u[0]) / (v[0] - u[0]); }); };
  const add = (k, j, v) => { if (v) ((sums[k] ??= [])[j] ??= []).push(v); };
  for (const [d, n, hz, at] of all.sort((a, b) => a[1] < b[1] ? -1 : 1)) {
    const rs = pack(hz, d); if (!rs.length) continue;
    if (d === "cmn-syl/") { out.syllables[n] = rs; const T = TIMES[n], last = rs.at(-1), stop = last[0] + (last.length - 2) * 20; if (T && stop > T[3] - 130 && rs[0][0] < (T[2] ?? T[1]) + 60) add(n.at(-1), 0, steps(rs, -1e9, 1e9)); }
    else if (at?.every(Boolean)) { out.words[n] = { at, runs: rs }; const t = n.split("_").map(s => s.at(-1)); if (t.length === 2) at.forEach(([a, b], j) => add(t.join(" "), j, steps(rs, a, b))); }
  }
  const mean = vs => Array.from({ length: 16 }, (_, i) => { const s = vs.map(v => v[i]).sort((a, b) => a - b), c = Math.floor(s.length * .15), m = s.slice(c, s.length - c); return Math.round(m.reduce((a, b) => a + b, 0) / m.length * 100) / 100; });
  const band = vs => [.15, .85].map(q => Array.from({ length: 16 }, (_, i) => Math.round(vs.map(v => v[i]).sort((a, b) => a - b)[Math.floor((vs.length - 1) * q)] * 100) / 100));
  for (const [k, v] of Object.entries(sums)) out.spread[k] = k.includes(" ") ? v.map(band) : band(v[0]);
  for (const [k, v] of Object.entries(sums)) out.typical[k] = k.includes(" ") ? v.map(mean) : mean(v[0]);
  writeFileSync(new URL(ALL ? "curves-all.json" : "curves.json", import.meta.url), JSON.stringify(out).replace(/("[a-z0-9_]+":)/g, "\n$1") + "\n");
  console.log(Object.keys(out.syllables).length, "syllables,", Object.keys(out.words).length, "of", words.length, "words; Hz", ...Object.values(scale).flat().map(v => Math.round(2 ** v)));
  for (const k of Object.keys(out.typical).sort()) console.log(k, sums[k].find(Boolean).length, JSON.stringify(out.typical[k].flat().filter((_, i) => i % 5 === 0)));
}
