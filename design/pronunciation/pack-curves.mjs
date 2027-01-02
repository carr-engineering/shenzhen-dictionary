// The native tone curves for the app: 16 levels from 1 to 5 each, evenly spaced, so point i is at x = i / 15.
// usage: node pack-curves.mjs   -> JSON on standard output
// { syllables: { qi1: line }, words: { xing1_qi1: [line, line] }, tones: { "3": line }, pairs: { "3-3": [line, line] } }
// Holes under 260 ms, where the voice creaks, are drawn through; longer ones as well, so that every line is one piece.
import { readFileSync } from "node:fs";
const C = JSON.parse(readFileSync(new URL("curves.json", import.meta.url))), r = (v, n) => Math.round(v * n) / n, N = 16;
/** 16 points, evenly spaced in time, of the part of a recording between two times in ms. */
function line(runs, a = -1e9, b = 1e9) {
  const p = runs.flatMap(q => q.slice(1).map((l, i) => [q[0] + i * 20, l])).filter(q => q[0] >= a && q[0] <= b); if (p.length < 2) return null;
  const from = p[0][0], to = p.at(-1)[0]; return Array.from({ length: N }, (_, i) => { const t = from + (to - from) * i / (N - 1), k = Math.max(1, p.findIndex(q => q[0] >= t)), [u, v] = [p[k - 1], p[k]]; return r(u[1] + (v[1] - u[1]) * (t - u[0]) / (v[0] - u[0]), 100); });
}
/** The pitch was lost on the way in some recordings: a 4th tone that does not fall, a 2nd that does not rise, a 3rd that stays high. They get no line; draw the usual one of the tone. */
const sound = (k, v) => { if (!v) return false; const t = +k.slice(-1), lo = Math.min(...v), hi = Math.max(...v); return t === 4 ? v[0] - v.at(-1) > 1.200 : t === 2 ? hi - lo > .8 && v.at(-1) > v[4] : t === 3 ? lo < 2.500 : true; };
const some = o => Object.fromEntries(Object.entries(o).filter(([, v]) => v && (!Array.isArray(v) || v.every(Boolean))));
console.log(JSON.stringify({ syllables: some(Object.fromEntries(Object.entries(C.syllables).map(([k, v]) => [k, line(v)]).filter(([k, v]) => sound(k, v)))), words: some(Object.fromEntries(Object.entries(C.words).map(([k, w]) => [k, w.at.map(([a, b]) => line(w.runs, a, b))]))),
  tones: Object.fromEntries(Object.entries(C.typical).filter(([k]) => !k.includes(" ")).map(([k, v]) => [k, v])), pairs: Object.fromEntries(Object.entries(C.typical).filter(([k]) => k.includes(" ")).map(([k, v]) => [k.replace(" ", "-"), v])) }));
